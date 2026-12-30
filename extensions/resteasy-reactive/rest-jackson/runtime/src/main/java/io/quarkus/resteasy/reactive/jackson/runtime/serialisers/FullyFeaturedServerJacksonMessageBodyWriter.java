package io.quarkus.resteasy.reactive.jackson.runtime.serialisers;

import static org.jboss.resteasy.reactive.server.jackson.JacksonMessageBodyWriterUtil.createDefaultWriter;
import static org.jboss.resteasy.reactive.server.jackson.JacksonMessageBodyWriterUtil.doLegacyWrite;
import static org.jboss.resteasy.reactive.server.jackson.JacksonMessageBodyWriterUtil.setNecessaryWriteConfig;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.ContextResolver;
import jakarta.ws.rs.ext.Providers;

import org.jboss.resteasy.reactive.server.core.CurrentRequestManager;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveResourceInfo;
import org.jboss.resteasy.reactive.server.spi.ServerMessageBodyWriter;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;

import io.quarkus.arc.impl.LazyValue;
import io.quarkus.resteasy.reactive.jackson.runtime.ResteasyReactiveServerJacksonRecorder;
import io.quarkus.resteasy.reactive.jackson.runtime.mappers.JacksonMapperUtil;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;

public class FullyFeaturedServerJacksonMessageBodyWriter extends ServerMessageBodyWriter.AllWriteableMessageBodyWriter {

    // when a resource method uses a wildcard @Produces, the response media type is whatever the client sent in Accept,
    // so we need to bound the size of the cache in order to avoid a client filling it with unbounded values
    private static final int MAX_CONTEXT_RESOLVER_CACHE_SIZE = 128;

    private final Instance<ObjectMapper> originalMapper;
    private final Providers providers;
    private final LazyValue<ObjectWriter> defaultWriter;
    private final ConcurrentMap<String, ObjectWriter> perMethodWriter = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ObjectWriter> perTypeWriter = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ObjectMapper> contextResolverMap = new ConcurrentHashMap<>();
    private final ConcurrentMap<ObjectMapper, ObjectWriter> objectWriterMap = new ConcurrentHashMap<>();

    // used by Arc
    public FullyFeaturedServerJacksonMessageBodyWriter() {
        originalMapper = null;
        providers = null;
        defaultWriter = null;
    }

    @Inject
    public FullyFeaturedServerJacksonMessageBodyWriter(Instance<ObjectMapper> mapper, Providers providers) {
        this.originalMapper = mapper;
        this.providers = providers;
        this.defaultWriter = new LazyValue<>(new Supplier<>() {
            @Override
            public ObjectWriter get() {
                return createDefaultWriter(mapper.get());
            }
        });
    }

    @Override
    public void writeResponse(Object o, Type genericType, ServerRequestContext context)
            throws WebApplicationException, IOException {
        OutputStream stream = context.getOrCreateOutputStream();
        if (o instanceof String) { // YUK: done in order to avoid adding extra quotes...
            stream.write(((String) o).getBytes(StandardCharsets.UTF_8));
        } else {
            ObjectWriter effectiveWriter = getEffectiveWriter(o, genericType, context);
            effectiveWriter.writeValue(stream, o);
        }
        // we don't use try-with-resources because that results in writing to the http output without the exception mapping coming into play
        stream.close();
    }

    /**
     * Determines the {@link ObjectWriter} to use for the response of the current resource method,
     * taking into account the {@code ContextResolver}, {@code @CustomSerialization} (which {@code @SecureField} relies on)
     * and {@code @JsonView}.
     */
    private ObjectWriter getEffectiveWriter(Object o, Type genericType, ServerRequestContext context) {
        ObjectMapper effectiveMapper = getEffectiveMapper(o, context);
        ObjectWriter effectiveWriter = getEffectiveWriter(effectiveMapper);
        ResteasyReactiveResourceInfo resourceInfo = context.getResteasyReactiveResourceInfo();
        if (resourceInfo != null) {
            ObjectWriter writerFromAnnotation = getObjectWriterFromAnnotations(resourceInfo, genericType, effectiveMapper);
            if (writerFromAnnotation != null) {
                effectiveWriter = writerFromAnnotation;
            }

            Class<?> jsonViewValue = ResteasyReactiveServerJacksonRecorder.jsonViewForMethod(resourceInfo.getMethodId());
            if (jsonViewValue != null) {
                effectiveWriter = effectiveWriter.withView(jsonViewValue);
            } else {
                jsonViewValue = ResteasyReactiveServerJacksonRecorder
                        .jsonViewForClass(resourceInfo.getResourceClass());
                if (jsonViewValue != null) {
                    effectiveWriter = effectiveWriter.withView(jsonViewValue);
                }

            }
        }
        // make sure we properly handle polymorphism in generic collections
        if (genericType != null && o != null) {
            JavaType rootType = JacksonMapperUtil.getGenericRootType(genericType, effectiveWriter);
            // Check that the determined root type is really assignable from the given entity.
            // A mismatch can happen, if a ServerResponseFilter replaces the response entity with another object
            // that does not match the original signature of the method (see HalServerResponseFilter for an example)
            if (rootType != null && rootType.isTypeOrSuperTypeOf(o.getClass())) {
                effectiveWriter = effectiveWriter.forType(rootType);
            }
        }
        return effectiveWriter;
    }

    private ObjectWriter getObjectWriterFromAnnotations(ResteasyReactiveResourceInfo resourceInfo, Type type,
            ObjectMapper mapper) {
        // Check `@CustomSerialization` annotated in methods
        String methodId = resourceInfo.getMethodId();
        var customSerializationValue = ResteasyReactiveServerJacksonRecorder.customSerializationForMethod(methodId);
        if (customSerializationValue != null) {
            return perMethodWriter.computeIfAbsent(methodId,
                    new MethodObjectWriterFunction(customSerializationValue, type, mapper));
        }

        // Otherwise, check `@CustomSerialization` annotated in class. In this case, we use the resource class along with the
        // effective type for caching up the object.
        // The resource class needs to be part of the key because different resource classes can return the same type
        // while using different `@CustomSerialization` values
        Class<?> resourceClass = resourceInfo.getResourceClass();
        customSerializationValue = ResteasyReactiveServerJacksonRecorder.customSerializationForClass(resourceClass);
        if (customSerializationValue != null) {
            Type effectiveType = type;
            if (type instanceof ParameterizedType) {
                effectiveType = ((ParameterizedType) type).getActualTypeArguments()[0];
            }

            return perTypeWriter.computeIfAbsent(resourceClass.getName() + "-" + effectiveType.getTypeName(),
                    new MethodObjectWriterFunction(customSerializationValue, type, mapper));
        }

        return null;
    }

    private ObjectWriter getEffectiveWriter(ObjectMapper effectiveMapper) {
        if (effectiveMapper == originalMapper.get()) {
            return defaultWriter.get();
        }
        return objectWriterMap.computeIfAbsent(effectiveMapper, new Function<>() {
            @Override
            public ObjectWriter apply(ObjectMapper objectMapper) {
                return createDefaultWriter(effectiveMapper);
            }
        });
    }

    /**
     * Obtains the user configured {@link ObjectMapper} if there is a {@link ContextResolver} configured.
     * Otherwise, returns the default {@link ObjectMapper}.
     */
    private ObjectMapper getEffectiveMapper(Object o, ServerRequestContext context) {
        ObjectMapper effectiveMapper = originalMapper.get();
        MediaType responseMediaType = context.getResponseMediaType();
        ContextResolver<ObjectMapper> contextResolver = providers.getContextResolver(ObjectMapper.class,
                responseMediaType);
        if (contextResolver == null) {
            // TODO: not sure if this is correct, but Jackson does this as well...
            contextResolver = providers.getContextResolver(ObjectMapper.class, null);
        }
        if (contextResolver != null) {
            var cr = contextResolver;
            StringBuilder key = new StringBuilder(o.getClass().getName());
            if (responseMediaType != null) {
                key.append("-").append(responseMediaType.getType()).append("/").append(responseMediaType.getSubtype());
            }
            if (contextResolverMap.size() >= MAX_CONTEXT_RESOLVER_CACHE_SIZE) {
                // avoid an ever-growing cache size
                contextResolverMap.clear();
            }
            ObjectMapper mapperFromContextResolver = contextResolverMap
                    .computeIfAbsent(key.toString(), new Function<>() {
                        @Override
                        public ObjectMapper apply(String key) {
                            return cr.getContext(o.getClass());
                        }
                    });
            if (mapperFromContextResolver != null) {
                effectiveMapper = mapperFromContextResolver;
            }
        }
        return effectiveMapper;
    }

    @Override
    public void writeTo(Object o, Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream) throws IOException, WebApplicationException {
        // this method is used instead of writeResponse when a WriterInterceptor applies: the serialization must not
        // differ, or @SecureField, @CustomSerialization and @JsonView would be ignored
        ResteasyReactiveRequestContext context = CurrentRequestManager.get();
        ObjectWriter effectiveWriter = (context == null || o == null || o instanceof String) ? defaultWriter.get()
                : getEffectiveWriter(o, genericType, context);
        doLegacyWrite(o, annotations, httpHeaders, entityStream, effectiveWriter);
    }

    private static class MethodObjectWriterFunction implements Function<String, ObjectWriter> {
        private final Class<? extends BiFunction<ObjectMapper, Type, ObjectWriter>> clazz;
        private final Type genericType;
        private final ObjectMapper originalMapper;

        public MethodObjectWriterFunction(Class<? extends BiFunction<ObjectMapper, Type, ObjectWriter>> clazz, Type genericType,
                ObjectMapper originalMapper) {
            this.clazz = clazz;
            this.genericType = genericType;
            this.originalMapper = originalMapper;
        }

        @Override
        public ObjectWriter apply(String methodId) {
            try {
                BiFunction<ObjectMapper, Type, ObjectWriter> biFunctionInstance = clazz.getDeclaredConstructor().newInstance();
                ObjectWriter objectWriter = biFunctionInstance.apply(originalMapper, genericType);
                return setNecessaryWriteConfig(objectWriter);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }
}
