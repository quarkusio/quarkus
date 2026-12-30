package io.quarkus.resteasy.reactive.jackson.deployment.processor;

import static io.quarkus.resteasy.reactive.common.deployment.QuarkusResteasyReactiveDotNames.JSON_IGNORE;
import static io.quarkus.security.spi.RolesAllowedConfigExpResolverBuildItem.isSecurityConfigExpressionCandidate;
import static org.jboss.resteasy.reactive.common.util.RestMediaType.APPLICATION_NDJSON;
import static org.jboss.resteasy.reactive.common.util.RestMediaType.APPLICATION_STREAM_JSON;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import jakarta.inject.Singleton;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.RuntimeType;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.MediaType;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.FieldInfo;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.common.model.ResourceMethod;
import org.jboss.resteasy.reactive.common.processor.ResteasyReactiveDotNames;
import org.jboss.resteasy.reactive.server.util.MethodId;

import com.fasterxml.jackson.annotation.JsonView;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.processor.DotNames;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.Feature;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.GeneratedClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.resteasy.reactive.common.deployment.JaxRsResourceIndexBuildItem;
import io.quarkus.resteasy.reactive.common.deployment.QuarkusResteasyReactiveDotNames;
import io.quarkus.resteasy.reactive.common.deployment.ResourceScanningResultBuildItem;
import io.quarkus.resteasy.reactive.common.deployment.ServerDefaultProducesHandlerBuildItem;
import io.quarkus.resteasy.reactive.jackson.CustomDeserialization;
import io.quarkus.resteasy.reactive.jackson.CustomSerialization;
import io.quarkus.resteasy.reactive.jackson.DisableSecureSerialization;
import io.quarkus.resteasy.reactive.jackson.EnableSecureSerialization;
import io.quarkus.resteasy.reactive.jackson.SecureField;
import io.quarkus.resteasy.reactive.jackson.common.deployment.processor.ResteasyReactiveJacksonProviderDefinedBuildItem;
import io.quarkus.resteasy.reactive.jackson.runtime.ResteasyReactiveServerJacksonRecorder;
import io.quarkus.resteasy.reactive.jackson.runtime.mappers.NativeInvalidDefinitionExceptionMapper;
import io.quarkus.resteasy.reactive.jackson.runtime.security.RolesAllowedConfigExpStorage;
import io.quarkus.resteasy.reactive.jackson.runtime.security.SecurityCustomSerialization;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.BasicServerJacksonMessageBodyWriter;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.FullyFeaturedServerJacksonMessageBodyReader;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.FullyFeaturedServerJacksonMessageBodyWriter;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.GeneratedSerializersRegister;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.ServerJacksonMessageBodyReader;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.vertx.VertxJsonArrayMessageBodyReader;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.vertx.VertxJsonArrayMessageBodyWriter;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.vertx.VertxJsonObjectMessageBodyReader;
import io.quarkus.resteasy.reactive.jackson.runtime.serialisers.vertx.VertxJsonObjectMessageBodyWriter;
import io.quarkus.resteasy.reactive.server.deployment.ContextResolversBuildItem;
import io.quarkus.resteasy.reactive.server.deployment.ResteasyReactiveResourceMethodEntriesBuildItem;
import io.quarkus.resteasy.reactive.server.spi.ResponseTypeUnwrapperBuildItem;
import io.quarkus.resteasy.reactive.spi.CustomExceptionMapperBuildItem;
import io.quarkus.resteasy.reactive.spi.ExceptionMapperBuildItem;
import io.quarkus.resteasy.reactive.spi.MessageBodyReaderBuildItem;
import io.quarkus.resteasy.reactive.spi.MessageBodyWriterBuildItem;
import io.quarkus.security.spi.RolesAllowedConfigExpResolverBuildItem;
import io.quarkus.security.spi.runtime.RolesAllowedConfigExpressions;
import io.quarkus.vertx.deployment.ReinitializeVertxJsonBuildItem;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.MismatchedInputException;

public class ResteasyReactiveJacksonProcessor {

    private static final Logger log = Logger.getLogger(ResteasyReactiveJacksonProcessor.class);

    private static final DotName JSON_VIEW = DotName.createSimple(JsonView.class.getName());
    private static final DotName CUSTOM_SERIALIZATION = DotName.createSimple(CustomSerialization.class.getName());
    private static final DotName CUSTOM_DESERIALIZATION = DotName.createSimple(CustomDeserialization.class.getName());
    private static final DotName SECURE_FIELD = DotName.createSimple(SecureField.class.getName());
    private static final DotName DISABLE_SECURE_SERIALIZATION = DotName
            .createSimple(DisableSecureSerialization.class.getName());
    private static final DotName ENABLE_SECURE_SERIALIZATION = DotName
            .createSimple(EnableSecureSerialization.class.getName());

    private static final String[] EMPTY_STRING_ARRAY = new String[0];
    private static final List<String> HANDLED_MEDIA_TYPES = List.of(MediaType.APPLICATION_JSON, APPLICATION_NDJSON,
            APPLICATION_STREAM_JSON);
    public static final String DEFAULT_MISMATCHED_INPUT_EXCEPTION = "io.quarkus.resteasy.reactive.jackson.runtime.mappers.BuiltinMismatchedInputExceptionMapper";

    @BuildStep
    void feature(BuildProducer<FeatureBuildItem> feature) {
        feature.produce(new FeatureBuildItem(Feature.REST_JACKSON));
    }

    @BuildStep
    ServerDefaultProducesHandlerBuildItem jsonDefault() {
        return ServerDefaultProducesHandlerBuildItem.json();
    }

    @BuildStep
    ResteasyReactiveJacksonProviderDefinedBuildItem jacksonRegistered() {
        return new ResteasyReactiveJacksonProviderDefinedBuildItem();
    }

    @BuildStep
    ReinitializeVertxJsonBuildItem vertxJson() {
        return new ReinitializeVertxJsonBuildItem();
    }

    @BuildStep
    void exceptionMappers(BuildProducer<ExceptionMapperBuildItem> producer) {
        try {
            Thread.currentThread().getContextClassLoader().loadClass(DEFAULT_MISMATCHED_INPUT_EXCEPTION);
        } catch (NoClassDefFoundError | ClassNotFoundException e) {
            // the class is not available, likely due to quarkus.class-loading.removed-resources."io.quarkus\:quarkus-rest-jackson"=io/quarkus/resteasy/reactive/jackson/runtime/mappers/DefaultMismatchedInputException.class
            return;
        }

        producer.produce(new ExceptionMapperBuildItem(DEFAULT_MISMATCHED_INPUT_EXCEPTION,
                MismatchedInputException.class.getName(), Priorities.USER + 100, false));
    }

    @BuildStep
    CustomExceptionMapperBuildItem customExceptionMappers() {
        return new CustomExceptionMapperBuildItem(NativeInvalidDefinitionExceptionMapper.class.getName());
    }

    @BuildStep
    AdditionalBeanBuildItem beans() {
        // make these beans to they can get instantiated with the Quarkus CDI configured ObjectMapper object
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(ServerJacksonMessageBodyReader.class.getName())
                .addBeanClass(FullyFeaturedServerJacksonMessageBodyReader.class)
                .addBeanClass(BasicServerJacksonMessageBodyWriter.class)
                // This will not be needed in most cases, but it will not be involved in serialization
                // just because it's a bean.
                // Whether it is used in RESTEasy Reactive is determined elsewhere
                .addBeanClass(FullyFeaturedServerJacksonMessageBodyWriter.class)
                .setDefaultScope(DotNames.APPLICATION_SCOPED)
                .setUnremovable()
                .build();
    }

    @BuildStep
    void additionalProviders(ContextResolversBuildItem contextResolversBuildItem,
            List<JacksonFeatureBuildItem> jacksonFeatureBuildItems,
            BuildProducer<MessageBodyReaderBuildItem> additionalReaders,
            BuildProducer<MessageBodyWriterBuildItem> additionalWriters) {
        boolean specialJacksonFeaturesUsed = !jacksonFeatureBuildItems.isEmpty();
        boolean hasObjectMapperContextResolver = contextResolversBuildItem.getContextResolvers().getResolvers()
                .containsKey(ObjectMapper.class);

        additionalReaders
                .produce(
                        new MessageBodyReaderBuildItem.Builder(
                                getJacksonMessageBodyReader(
                                        hasObjectMapperContextResolver || specialJacksonFeaturesUsed),
                                Object.class.getName())
                                .setMediaTypeStrings(HANDLED_MEDIA_TYPES)
                                .setBuiltin(true).setRuntimeType(RuntimeType.SERVER).build());
        additionalReaders
                .produce(
                        new MessageBodyReaderBuildItem.Builder(VertxJsonArrayMessageBodyReader.class.getName(),
                                JsonArray.class.getName())
                                .setMediaTypeStrings(HANDLED_MEDIA_TYPES)
                                .setBuiltin(true)
                                .setRuntimeType(RuntimeType.SERVER)
                                .build());
        additionalReaders
                .produce(
                        new MessageBodyReaderBuildItem.Builder(VertxJsonObjectMessageBodyReader.class.getName(),
                                JsonObject.class.getName())
                                .setMediaTypeStrings(HANDLED_MEDIA_TYPES)
                                .setBuiltin(true)
                                .setRuntimeType(RuntimeType.SERVER)
                                .build());
        additionalWriters
                .produce(
                        new MessageBodyWriterBuildItem.Builder(
                                getJacksonMessageBodyWriter(
                                        hasObjectMapperContextResolver || specialJacksonFeaturesUsed),
                                Object.class.getName())
                                .setMediaTypeStrings(HANDLED_MEDIA_TYPES)
                                .setBuiltin(true)
                                .setRuntimeType(RuntimeType.SERVER)
                                .build());
        additionalWriters
                .produce(
                        new MessageBodyWriterBuildItem.Builder(VertxJsonArrayMessageBodyWriter.class.getName(),
                                JsonArray.class.getName())
                                .setMediaTypeStrings(HANDLED_MEDIA_TYPES)
                                .setBuiltin(true)
                                .setRuntimeType(RuntimeType.SERVER)
                                .build());
        additionalWriters
                .produce(
                        new MessageBodyWriterBuildItem.Builder(VertxJsonObjectMessageBodyWriter.class.getName(),
                                JsonObject.class.getName())
                                .setMediaTypeStrings(HANDLED_MEDIA_TYPES)
                                .setBuiltin(true)
                                .setRuntimeType(RuntimeType.SERVER)
                                .build());
    }

    private String getJacksonMessageBodyWriter(boolean needsFullFeatureSet) {
        return needsFullFeatureSet ? FullyFeaturedServerJacksonMessageBodyWriter.class.getName()
                : BasicServerJacksonMessageBodyWriter.class.getName();
    }

    private String getJacksonMessageBodyReader(boolean needsFullFeatureSet) {
        return needsFullFeatureSet ? FullyFeaturedServerJacksonMessageBodyReader.class.getName()
                : ServerJacksonMessageBodyReader.class.getName();
    }

    @BuildStep
    void reflection(BuildProducer<ReflectiveClassBuildItem> producer) {
        producer.produce(ReflectiveClassBuildItem.builder(Cookie.class).reason(getClass().getName()).methods().build());
    }

    @BuildStep
    void handleJsonAnnotations(Optional<ResourceScanningResultBuildItem> resourceScanningResultBuildItem,
            CombinedIndexBuildItem index,
            List<ResourceMethodCustomSerializationBuildItem> resourceMethodCustomSerializationBuildItems,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClassProducer,
            BuildProducer<JacksonFeatureBuildItem> jacksonFeaturesProducer,
            ServiceRegistrar serviceRegistrar) {
        if (resourceScanningResultBuildItem.isEmpty()) {
            return;
        }
        Collection<ClassInfo> resourceClasses = resourceScanningResultBuildItem.get().getResult().getScannedResources()
                .values();

        List<ClassInfo> allResourceClasses = new ArrayList<>(resourceClasses);
        allResourceClasses.addAll(resourceScanningResultBuildItem.get().getResult().getPossibleSubResources().values());

        Set<JacksonFeatureBuildItem.Feature> jacksonFeatures = new HashSet<>();
        Map<String, String> jsonViews = new HashMap<>();
        Map<String, String> customSerializations = new HashMap<>();
        Map<String, String> customDeserializations = new HashMap<>();
        for (ClassInfo resourceClass : allResourceClasses) {
            // the annotations of the resource class, then the ones of the methods it inherits from its superclasses:
            // at runtime, the method is looked up with the name of the resource class
            ClassInfo annotatedClass = resourceClass;
            while (annotatedClass != null) {
                boolean inherited = annotatedClass != resourceClass;
                if (annotatedClass.annotationsMap().containsKey(JSON_VIEW)) {
                    if (!inherited) {
                        jacksonFeatures.add(JacksonFeatureBuildItem.Feature.JSON_VIEW);
                    }
                    for (AnnotationInstance instance : annotatedClass.annotationsMap().get(JSON_VIEW)) {
                        AnnotationValue annotationValue = instance.value();
                        if (annotationValue == null) {
                            continue;
                        }
                        Type[] jsonViewTypes = annotationValue.asClassArray();
                        if ((jsonViewTypes == null) || (jsonViewTypes.length == 0)) {
                            continue;
                        }
                        String targetId = getTargetId(instance, resourceClass, inherited, index.getIndex());
                        if (targetId != null && (!inherited || !jsonViews.containsKey(targetId))) {
                            jacksonFeatures.add(JacksonFeatureBuildItem.Feature.JSON_VIEW);
                            jsonViews.put(targetId, jsonViewTypes[0].name().toString());
                        }
                    }
                }
                if (annotatedClass.annotationsMap().containsKey(CUSTOM_SERIALIZATION)) {
                    if (collectCustomSerializationTargets(annotatedClass, resourceClass, inherited, CUSTOM_SERIALIZATION,
                            index, reflectiveClassProducer, customSerializations) || !inherited) {
                        jacksonFeatures.add(JacksonFeatureBuildItem.Feature.CUSTOM_SERIALIZATION);
                    }
                }
                if (annotatedClass.annotationsMap().containsKey(CUSTOM_DESERIALIZATION)) {
                    if (collectCustomSerializationTargets(annotatedClass, resourceClass, inherited, CUSTOM_DESERIALIZATION,
                            index, reflectiveClassProducer, customDeserializations) || !inherited) {
                        jacksonFeatures.add(JacksonFeatureBuildItem.Feature.CUSTOM_DESERIALIZATION);
                    }
                }
                DotName superName = annotatedClass.superName();
                annotatedClass = superName == null || DotName.OBJECT_NAME.equals(superName) ? null
                        : index.getIndex().getClassByName(superName);
            }
        }

        for (ResourceMethodCustomSerializationBuildItem bi : resourceMethodCustomSerializationBuildItems) {
            jacksonFeatures.add(JacksonFeatureBuildItem.Feature.CUSTOM_SERIALIZATION);
            String className = bi.getCustomSerializationProvider().getName();
            reflectiveClassProducer.produce(
                    ReflectiveClassBuildItem.builder(className)
                            .reason(getClass().getName())
                            .build());
            customSerializations.put(getMethodId(bi.getMethodInfo(), bi.getDeclaringClassInfo()), className);
        }

        if (!jacksonFeatures.isEmpty()) {
            for (JacksonFeatureBuildItem.Feature jacksonFeature : jacksonFeatures) {
                jacksonFeaturesProducer.produce(new JacksonFeatureBuildItem(jacksonFeature));
            }
            Map<String, String> capturedJsonViews = Map.copyOf(jsonViews);
            Map<String, String> capturedCustomSerializations = Map.copyOf(customSerializations);
            Map<String, String> capturedCustomDeserializations = Map.copyOf(customDeserializations);
            serviceRegistrar.forService("io.quarkus.resteasy.reactive.jackson.json-annotations")
                    .atPhase(Phase.STATIC_INIT)
                    .onStart(ctx -> {
                        ResteasyReactiveServerJacksonRecorder.registerJsonAnnotations(capturedJsonViews,
                                capturedCustomSerializations, capturedCustomDeserializations);
                        ctx.onStop(ResteasyReactiveServerJacksonRecorder::clearJsonAnnotations);
                    });
        }
    }

    private boolean collectCustomSerializationTargets(ClassInfo annotatedClass, ClassInfo resourceClass, boolean inherited,
            DotName annotationName, CombinedIndexBuildItem index,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClassProducer, Map<String, String> targetIdToClassName) {
        boolean collected = false;
        for (AnnotationInstance instance : annotatedClass.annotationsMap().get(annotationName)) {
            AnnotationValue annotationValue = instance.value();
            if (annotationValue == null) {
                continue;
            }
            Type biFunctionType = annotationValue.asClass();
            if (biFunctionType == null) {
                continue;
            }
            ClassInfo biFunctionClassInfo = index.getIndex().getClassByName(biFunctionType.name());
            if (biFunctionClassInfo == null) {
                // be lenient
            } else {
                if (!biFunctionClassInfo.hasNoArgsConstructor()) {
                    throw new IllegalArgumentException(
                            "Class '" + biFunctionClassInfo.name() + "' must contain a no-args constructor");
                }
            }
            String targetId = getTargetId(instance, resourceClass, inherited, index.getIndex());
            if (targetId == null || (inherited && targetIdToClassName.containsKey(targetId))) {
                continue;
            }
            reflectiveClassProducer.produce(
                    ReflectiveClassBuildItem.builder(biFunctionType.name().toString())
                            .reason(getClass().getName())
                            .build());
            targetIdToClassName.put(targetId, biFunctionType.name().toString());
            collected = true;
        }
        return collected;
    }

    @BuildStep
    public void resolveRolesAllowedConfigExpressions(BuildProducer<RolesAllowedConfigExpResolverBuildItem> resolverProducer,
            Capabilities capabilities, CombinedIndexBuildItem indexBuildItem,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeanProducer,
            ServiceRegistrar serviceRegistrar) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            boolean configExpressionDetected = false;
            for (AnnotationInstance instance : indexBuildItem.getIndex().getAnnotations(SECURE_FIELD)) {
                for (String role : instance.value("rolesAllowed").asStringArray()) {
                    if (isSecurityConfigExpressionCandidate(role)) {
                        configExpressionDetected = true;
                        resolverProducer.produce(new RolesAllowedConfigExpResolverBuildItem(role));
                    }
                }
            }
            if (configExpressionDetected) {
                serviceRegistrar.forService(RolesAllowedConfigExpStorage.class)
                        .atPhase(Phase.STATIC_INIT)
                        .require(RolesAllowedConfigExpressions.class)
                        .onStart((ctx, configExpressions) -> new RolesAllowedConfigExpStorage(
                                configExpressions.rolesSuppliers()));
                // resolve the expressions once the runtime configuration is ready, so that failures happen
                // when the application starts rather than when the first response is serialized
                serviceRegistrar.forService("io.quarkus.resteasy.reactive.jackson.resolve-roles-allowed-config-expressions")
                        .atPhase(Phase.INIT)
                        .require(RolesAllowedConfigExpStorage.class)
                        .onStart((ctx, storage) -> storage.resolveRolesAllowedConfigExp());
                syntheticBeanProducer.produce(SyntheticBeanBuildItem
                        .configure(RolesAllowedConfigExpStorage.class)
                        .scope(Singleton.class)
                        .unremovable()
                        .serviceValue(RolesAllowedConfigExpStorage.class)
                        .done());
            }
        }
    }

    @BuildStep(onlyIf = JacksonOptimizationConfig.IsReflectionFreeSerializersEnabled.class)
    public void handleEndpointParams(ResteasyReactiveResourceMethodEntriesBuildItem resourceMethodEntries,
            JaxRsResourceIndexBuildItem jaxRsIndex, CombinedIndexBuildItem index,
            List<ResponseTypeUnwrapperBuildItem> responseTypeUnwrappers,
            ServiceRegistrar serviceRegistrar,
            BuildProducer<GeneratedClassBuildItem> generatedClassBuildItemBuildProducer) {

        IndexView indexView = jaxRsIndex.getIndexView();
        Set<DotName> additionalUnwrapTypes = new HashSet<>();
        for (ResponseTypeUnwrapperBuildItem item : responseTypeUnwrappers) {
            additionalUnwrapTypes.add(item.getWrapperType());
        }

        Map<String, Type> serializedTypes = new HashMap<>();
        Map<String, Type> deserializedTypes = new HashMap<>();

        for (ResteasyReactiveResourceMethodEntriesBuildItem.Entry entry : resourceMethodEntries.getEntries()) {
            MethodInfo methodInfo = entry.getMethodInfo();
            Type effectiveReturnType = getEffectiveType(methodInfo.returnType(), additionalUnwrapTypes);
            if (effectiveReturnType != null) {
                ClassInfo classInfo = indexView.getClassByName(effectiveReturnType.name());
                if (classInfo != null && !classInfo.isEnum()) {
                    serializedTypes.put(classInfo.name().toString(), effectiveReturnType);
                }
            }

            if (methodInfo.hasAnnotation(POST.class) || methodInfo.hasAnnotation(PUT.class)
                    || methodInfo.hasAnnotation(PATCH.class)) {
                for (Type paramType : methodInfo.parameterTypes()) {
                    Type effectiveParamType = getEffectiveType(paramType, additionalUnwrapTypes);
                    if (effectiveParamType != null) {
                        ClassInfo classInfo = indexView.getClassByName(effectiveParamType.name());
                        if (classInfo != null) {
                            deserializedTypes.put(classInfo.name().toString(), effectiveParamType);
                        }
                    }
                }
            }
        }

        List<String> generatedSerializers = serializedTypes.isEmpty() ? List.of()
                : List.copyOf(new JacksonSerializerFactory(generatedClassBuildItemBuildProducer, index.getComputingIndex())
                        .createFromTypes(serializedTypes.values()));
        List<String> generatedDeserializers = deserializedTypes.isEmpty() ? List.of()
                : List.copyOf(new JacksonDeserializerFactory(generatedClassBuildItemBuildProducer, index.getComputingIndex())
                        .createFromTypes(deserializedTypes.values()));

        if (!generatedSerializers.isEmpty() || !generatedDeserializers.isEmpty()) {
            serviceRegistrar.forService("io.quarkus.resteasy.reactive.jackson.generated-serializers")
                    .atPhase(Phase.STATIC_INIT)
                    .onStart(ctx -> ResteasyReactiveServerJacksonRecorder.registerGeneratedSerializers(generatedSerializers,
                            generatedDeserializers));
        }
    }

    @BuildStep(onlyIf = JacksonOptimizationConfig.IsReflectionFreeSerializersEnabled.class)
    void unremovable(BuildProducer<AdditionalBeanBuildItem> additionalProducer) {
        additionalProducer.produce(AdditionalBeanBuildItem.unremovableOf(GeneratedSerializersRegister.class));
    }

    @BuildStep
    public void handleFieldSecurity(ResteasyReactiveResourceMethodEntriesBuildItem resourceMethodEntries,
            JaxRsResourceIndexBuildItem index,
            BuildProducer<ResourceMethodCustomSerializationBuildItem> producer) {
        IndexView indexView = index.getIndexView();
        boolean noSecureFieldDetected = indexView.getAnnotations(SECURE_FIELD).isEmpty();
        if (noSecureFieldDetected) {
            return;
        }

        Map<String, Boolean> typeToHasSecureField = new HashMap<>(getTypesWithSecureField());
        List<ResourceMethodCustomSerializationBuildItem> result = new ArrayList<>();
        for (ResteasyReactiveResourceMethodEntriesBuildItem.Entry entry : resourceMethodEntries.getEntries()) {
            MethodInfo methodInfo = entry.getMethodInfo();
            if (methodInfo.hasAnnotation(DISABLE_SECURE_SERIALIZATION)) {
                continue;
            }
            if (entry.getActualClassInfo().declaredAnnotation(DISABLE_SECURE_SERIALIZATION) != null) {
                if (!methodInfo.hasAnnotation(ENABLE_SECURE_SERIALIZATION)) {
                    continue;
                }
            }
            boolean secureSerializationExplicitlyEnabled = methodInfo.hasAnnotation(ENABLE_SECURE_SERIALIZATION)
                    || entry.getActualClassInfo().hasDeclaredAnnotation(ENABLE_SECURE_SERIALIZATION);

            ResourceMethod resourceInfo = entry.getResourceMethod();
            boolean isJsonResponse = false;
            if (resourceInfo.getProduces() != null) {
                for (String produces : resourceInfo.getProduces()) {
                    if (produces.toLowerCase(Locale.ROOT).contains(MediaType.APPLICATION_JSON)) {
                        isJsonResponse = true;
                        break;
                    }
                }
            }
            // when the secure serialization is explicitly enabled, it must be applied whatever we know about the response
            // at build time: the media type may only be known at runtime (e.g. when the method returns a Response),
            // and the same goes for the type of the entity
            if (!isJsonResponse && !secureSerializationExplicitlyEnabled) {
                continue;
            }

            var methodReturnType = methodInfo.returnType();
            ClassInfo effectiveReturnClassInfo = getEffectiveClassInfo(methodReturnType, indexView);
            if (effectiveReturnClassInfo == null && !secureSerializationExplicitlyEnabled) {
                continue;
            }

            final Map<String, Type> typeParamIdentifierToParameterizedType;
            if (effectiveReturnClassInfo != null && methodReturnType.kind() == Type.Kind.PARAMETERIZED_TYPE) {
                typeParamIdentifierToParameterizedType = new HashMap<>();
                var parametrizedReturnType = methodReturnType.asParameterizedType();
                for (int i = 0; i < parametrizedReturnType.arguments().size(); i++) {
                    if (i < effectiveReturnClassInfo.typeParameters().size()) {
                        var identifier = effectiveReturnClassInfo.typeParameters().get(i).identifier();
                        var parametrizedTypeArg = parametrizedReturnType.arguments().get(i);
                        typeParamIdentifierToParameterizedType.put(identifier, parametrizedTypeArg);
                    }
                }
            } else {
                typeParamIdentifierToParameterizedType = null;
            }

            AtomicBoolean needToDeleteCache = new AtomicBoolean(false);
            if (secureSerializationExplicitlyEnabled
                    || hasSecureFields(indexView, effectiveReturnClassInfo, typeToHasSecureField, needToDeleteCache,
                            typeParamIdentifierToParameterizedType)) {
                AnnotationInstance customSerializationAtClassAnnotation = methodInfo.declaringClass()
                        .declaredAnnotation(CUSTOM_SERIALIZATION);
                AnnotationInstance customSerializationAtMethodAnnotation = methodInfo.annotation(CUSTOM_SERIALIZATION);
                if (customSerializationAtMethodAnnotation != null || customSerializationAtClassAnnotation != null) {
                    log.warn("Secure serialization will not be applied to method: '" + methodInfo.declaringClass().name() + "#"
                            + methodInfo.name() + "' because the method or class are annotated with @CustomSerialization.");
                } else {
                    result.add(new ResourceMethodCustomSerializationBuildItem(methodInfo, entry.getActualClassInfo(),
                            SecurityCustomSerialization.class));
                }
            }
            if (needToDeleteCache.get()) {
                typeToHasSecureField.clear();
                typeToHasSecureField.putAll(getTypesWithSecureField());
            }
        }
        if (!result.isEmpty()) {
            for (ResourceMethodCustomSerializationBuildItem bi : result) {
                producer.produce(bi);
            }
        }
    }

    private static ClassInfo getEffectiveClassInfo(Type type, IndexView indexView) {
        return getEffectiveClassInfo(type, indexView, Set.of());
    }

    private static ClassInfo getEffectiveClassInfo(Type type, IndexView indexView, Set<DotName> additionalUnwrapTypes) {
        Type effectiveReturnType = getEffectiveType(type, additionalUnwrapTypes);
        return effectiveReturnType == null ? null : indexView.getClassByName(effectiveReturnType.name());
    }

    private static Type getEffectiveType(Type type, Set<DotName> additionalUnwrapTypes) {
        if (type.kind() == Type.Kind.VOID) {
            return null;
        }

        Type effectiveReturnType = type;
        if (effectiveReturnType.name().equals(ResteasyReactiveDotNames.REST_RESPONSE) ||
                effectiveReturnType.name().equals(ResteasyReactiveDotNames.UNI) ||
                effectiveReturnType.name().equals(ResteasyReactiveDotNames.COMPLETABLE_FUTURE) ||
                effectiveReturnType.name().equals(ResteasyReactiveDotNames.COMPLETION_STAGE) ||
                effectiveReturnType.name().equals(ResteasyReactiveDotNames.REST_MULTI) ||
                effectiveReturnType.name().equals(ResteasyReactiveDotNames.MULTI) ||
                additionalUnwrapTypes.contains(effectiveReturnType.name())) {
            if (effectiveReturnType.kind() != Type.Kind.PARAMETERIZED_TYPE) {
                return null;
            }

            effectiveReturnType = type.asParameterizedType().arguments().getFirst();
        }
        if (effectiveReturnType.name().equals(ResteasyReactiveDotNames.SET) ||
                effectiveReturnType.name().equals(ResteasyReactiveDotNames.COLLECTION) ||
                effectiveReturnType.name().equals(ResteasyReactiveDotNames.LIST)) {
            if (effectiveReturnType.kind() != Type.Kind.PARAMETERIZED_TYPE) {
                return null;
            }
            effectiveReturnType = effectiveReturnType.asParameterizedType().arguments().getFirst();
        } else if (effectiveReturnType.name().equals(ResteasyReactiveDotNames.MAP)) {
            if (effectiveReturnType.kind() != Type.Kind.PARAMETERIZED_TYPE) {
                return null;
            }
            effectiveReturnType = effectiveReturnType.asParameterizedType().arguments().get(1);
        }
        return effectiveReturnType;
    }

    private static Map<String, Boolean> getTypesWithSecureField() {
        // if any of following types is detected as an endpoint return type or a field of endpoint return type,
        // we always need to apply security serialization as any type can be represented with them
        return Map.of(ResteasyReactiveDotNames.OBJECT.toString(), Boolean.TRUE, ResteasyReactiveDotNames.RESPONSE.toString(),
                Boolean.TRUE);
    }

    private static boolean hasSecureFields(IndexView indexView, ClassInfo currentClassInfo,
            Map<String, Boolean> typeToHasSecureField, AtomicBoolean needToDeleteCache,
            Map<String, Type> typeParamIdentifierToParameterizedType) {
        // use cached result if there is any
        final String className = currentClassInfo.name().toString();
        if (typeToHasSecureField.containsKey(className)) {
            Boolean hasSecureFields = typeToHasSecureField.get(className);
            if (hasSecureFields == null) {
                // this is to avoid false negative for scenario like:
                // when 'a' declares field of type 'b' which declares field of type 'a' and both 'a' and 'b'
                // are returned from an endpoint and 'b' is detected based on 'a' and processed after 'a'
                needToDeleteCache.set(true);
                return false;
            }
            return hasSecureFields;
        }

        // prevent cyclic check of the same type
        // for example when a field has a same type as the current class has
        typeToHasSecureField.put(className, null);

        final boolean hasSecureFields;
        if (currentClassInfo.isInterface()) {
            if (isExcludedFromSecureFieldLookup(currentClassInfo.name())) {
                hasSecureFields = false;
            } else {
                // check interface implementors as anyone of them can be returned
                hasSecureFields = indexView.getAllKnownImplementations(currentClassInfo.name()).stream()
                        .anyMatch(ci -> hasSecureFields(indexView, ci, typeToHasSecureField, needToDeleteCache, null));
            }
        } else {
            // figure if any field or parent / subclass field is secured
            if (hasSecureFields(currentClassInfo)) {
                hasSecureFields = true;
            } else {
                if (isExcludedFromSecureFieldLookup(currentClassInfo.name())) {
                    hasSecureFields = false;
                } else {
                    hasSecureFields = anyFieldHasSecureFields(indexView, currentClassInfo, typeToHasSecureField,
                            needToDeleteCache, typeParamIdentifierToParameterizedType)
                            || anySubclassHasSecureFields(indexView, currentClassInfo, typeToHasSecureField, needToDeleteCache)
                            || anyParentClassHasSecureFields(indexView, currentClassInfo, typeToHasSecureField,
                                    needToDeleteCache);
                }
            }
        }
        typeToHasSecureField.put(className, hasSecureFields);
        return hasSecureFields;
    }

    private static boolean isExcludedFromSecureFieldLookup(DotName name) {
        return ((Predicate<DotName>) QuarkusResteasyReactiveDotNames.IGNORE_TYPE_FOR_REFLECTION_PREDICATE).test(name);
    }

    private static boolean hasSecureFields(ClassInfo classInfo) {
        return classInfo.annotationsMap().containsKey(SECURE_FIELD);
    }

    private static boolean anyParentClassHasSecureFields(IndexView indexView, ClassInfo currentClassInfo,
            Map<String, Boolean> typeToHasSecureField, AtomicBoolean needToDeleteCache) {
        if (!currentClassInfo.superName().equals(ResteasyReactiveDotNames.OBJECT)) {
            final ClassInfo parentClassInfo = indexView.getClassByName(currentClassInfo.superName());
            return parentClassInfo != null
                    && hasSecureFields(indexView, parentClassInfo, typeToHasSecureField, needToDeleteCache, null);
        }
        return false;
    }

    private static boolean anySubclassHasSecureFields(IndexView indexView, ClassInfo currentClassInfo,
            Map<String, Boolean> typeToHasSecureField, AtomicBoolean needToDeleteCache) {
        return indexView.getAllKnownSubclasses(currentClassInfo.name()).stream()
                .anyMatch(subclass -> hasSecureFields(indexView, subclass, typeToHasSecureField, needToDeleteCache, null));
    }

    private static boolean anyFieldHasSecureFields(IndexView indexView, ClassInfo currentClassInfo,
            Map<String, Boolean> typeToHasSecureField, AtomicBoolean needToDeleteCache,
            Map<String, Type> typeParamIdentifierToParameterizedType) {
        return currentClassInfo
                .fields()
                .stream()
                .filter(fieldInfo -> !fieldInfo.hasAnnotation(JSON_IGNORE))
                .map(FieldInfo::type)
                .map(fieldType -> {
                    if (typeParamIdentifierToParameterizedType != null && fieldType.kind() == Type.Kind.TYPE_VARIABLE) {
                        var typeVariable = typeParamIdentifierToParameterizedType.get(fieldType.asTypeVariable().identifier());
                        if (typeVariable != null) {
                            return typeVariable;
                        }
                    }
                    return fieldType;
                })
                .anyMatch(fieldType -> fieldTypeHasSecureFields(fieldType, indexView, typeToHasSecureField, needToDeleteCache));
    }

    private static boolean fieldTypeHasSecureFields(Type fieldType, IndexView indexView,
            Map<String, Boolean> typeToHasSecureField, AtomicBoolean needToDeleteCache) {
        // this is the best effort and does not cover every possibility (e.g. type variables, wildcards)
        if (fieldType.kind() == Type.Kind.CLASS) {
            if (isExcludedFromSecureFieldLookup(fieldType.name())) {
                return false;
            }
            final ClassInfo fieldClass = indexView.getClassByName(fieldType.name());
            return fieldClass != null && hasSecureFields(indexView, fieldClass, typeToHasSecureField, needToDeleteCache, null);
        }
        if (fieldType.kind() == Type.Kind.ARRAY) {
            return fieldTypeHasSecureFields(fieldType.asArrayType().constituent(), indexView, typeToHasSecureField,
                    needToDeleteCache);
        }
        if (fieldType.kind() == Type.Kind.PARAMETERIZED_TYPE) {
            return fieldType
                    .asParameterizedType()
                    .arguments()
                    .stream()
                    .anyMatch(t -> fieldTypeHasSecureFields(t, indexView, typeToHasSecureField, needToDeleteCache));
        }
        return false;
    }

    /**
     * @return the id of the target of the annotation for the given resource class, or {@code null} if the annotation is
     *         declared by a superclass of the resource class and does not apply to a method that the resource class
     *         inherits
     */
    private String getTargetId(AnnotationInstance instance, ClassInfo resourceClass, boolean inherited, IndexView index) {
        AnnotationTarget target = instance.target();
        if (inherited && target.kind() != AnnotationTarget.Kind.METHOD
                && target.kind() != AnnotationTarget.Kind.METHOD_PARAMETER) {
            // an annotation of a superclass only applies to the resource class through an inherited method
            return null;
        }
        if (target.kind() == AnnotationTarget.Kind.CLASS) {
            return getClassId(target.asClass());
        } else if (target.kind() == AnnotationTarget.Kind.METHOD) {
            MethodInfo method = target.asMethod();
            return inherited && !isInheritedMethod(method, resourceClass, index) ? null : getMethodId(method, resourceClass);
        } else if (target.kind() == AnnotationTarget.Kind.METHOD_PARAMETER) {
            MethodInfo method = target.asMethodParameter().method();
            return inherited && !isInheritedMethod(method, resourceClass, index) ? null
                    : "request-body;" + getMethodId(method, resourceClass);
        }

        throw new UnsupportedOperationException(String.format("The `%s` annotation can only "
                + "be used in methods or classes.", instance.name()));
    }

    /**
     * Whether the resource class inherits the method as it is: it is neither static nor private, and no class between
     * its declaring class and the resource class declares it again.
     */
    private static boolean isInheritedMethod(MethodInfo method, ClassInfo resourceClass, IndexView index) {
        if (Modifier.isStatic(method.flags()) || Modifier.isPrivate(method.flags())) {
            return false;
        }
        ClassInfo current = resourceClass;
        while (current != null && !current.name().equals(method.declaringClass().name())) {
            if (current.method(method.name(), method.parameterTypes()) != null) {
                return false;
            }
            DotName superName = current.superName();
            current = superName == null ? null : index.getClassByName(superName);
        }
        return current != null;
    }

    private String getClassId(ClassInfo classInfo) {
        return classInfo.name().toString();
    }

    private String getMethodId(MethodInfo methodInfo, ClassInfo declaringClassInfo) {
        List<String> parameterClassNames = new ArrayList<>(methodInfo.parametersCount());
        for (Type parameter : methodInfo.parameterTypes()) {
            parameterClassNames.add(parameter.name().toString());
        }
        return MethodId.get(methodInfo.name(), declaringClassInfo.name().toString(),
                parameterClassNames.toArray(EMPTY_STRING_ARRAY));
    }
}
