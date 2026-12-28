package org.jboss.resteasy.reactive.server.core.multipart;

import static jakarta.ws.rs.core.HttpHeaders.CONTENT_TYPE;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.nio.charset.Charset;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.ws.rs.RuntimeType;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.EntityPart;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;

import org.jboss.resteasy.reactive.common.core.Serialisers;
import org.jboss.resteasy.reactive.common.jaxrs.EntityPartImpl;
import org.jboss.resteasy.reactive.common.reflection.ReflectionBeanFactoryCreator;
import org.jboss.resteasy.reactive.common.util.QuarkusMultivaluedHashMap;
import org.jboss.resteasy.reactive.multipart.FileDownload;
import org.jboss.resteasy.reactive.server.NoopCloseAndFlushOutputStream;
import org.jboss.resteasy.reactive.server.core.CurrentRequestManager;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.core.ServerSerialisers;
import org.jboss.resteasy.reactive.server.mapping.RuntimeResource;
import org.jboss.resteasy.reactive.server.multipart.MultipartFormDataOutput;
import org.jboss.resteasy.reactive.server.multipart.PartItem;
import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveResourceInfo;
import org.jboss.resteasy.reactive.server.spi.ServerMessageBodyWriter;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;
import org.jboss.resteasy.reactive.spi.BeanFactory;

@SuppressWarnings("ForLoopReplaceableByForEach")
public class MultipartMessageBodyWriter implements ServerMessageBodyWriter<Object> {

    private static final String DOUBLE_DASH = "--";
    private static final String LINE_SEPARATOR = "\r\n";
    private static final String BOUNDARY_PARAM = "boundary";

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        if (MultipartFormDataOutput.class.isAssignableFrom(type)
                || EntityPartImpl.isEntityPartList(genericType)) {
            return true;
        }
        if (isMultipartFormData(mediaType)) {
            return currentMethodProducesMultipart();
        }
        return false;
    }

    @Override
    public void writeTo(Object o, Class<?> aClass, Type type, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, Object> httpHeaders, OutputStream outputStream)
            throws IOException, WebApplicationException {
        writeMultiformData(o, mediaType, outputStream);
    }

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, ResteasyReactiveResourceInfo target,
            MediaType mediaType) {
        if (MultipartFormDataOutput.class.isAssignableFrom(type)
                || EntityPartImpl.isEntityPartList(genericType)) {
            return true;
        }
        if (isMultipartFormData(mediaType)) {
            return methodProducesMultipart(target);
        }
        return false;
    }

    private static boolean isMultipartFormData(MediaType mediaType) {
        return mediaType != null && MediaType.MULTIPART_FORM_DATA_TYPE.isCompatible(mediaType);
    }

    private static boolean methodProducesMultipart(ResteasyReactiveResourceInfo target) {
        if (target == null) {
            return false;
        }
        return target.isProducesMultipartFormData();
    }

    private static boolean currentMethodProducesMultipart() {
        ResteasyReactiveRequestContext requestContext = CurrentRequestManager.get();
        if (requestContext == null) {
            return false;
        }
        RuntimeResource target = requestContext.getTarget();
        return target != null && methodProducesMultipart(target.getLazyMethod());
    }

    @Override
    public void writeResponse(Object o, Type genericType, ServerRequestContext context)
            throws WebApplicationException, IOException {
        writeMultiformData(o, context.getResponseMediaType(), context.getOrCreateOutputStream());
    }

    private static boolean isEntityPartList(Class<?> type, Type genericType) {
        if (!List.class.isAssignableFrom(type)) {
            return false;
        }
        if (genericType instanceof java.lang.reflect.ParameterizedType pt) {
            java.lang.reflect.Type[] args = pt.getActualTypeArguments();
            return args.length == 1 && args[0] == EntityPart.class;
        }
        return false;
    }

    public static final String getGeneratedMapperClassNameFor(String className) {
        return className + "_generated_mapper";
    }

    private void writeMultiformData(Object o, MediaType mediaType, OutputStream outputStream) throws IOException {
        ResteasyReactiveRequestContext requestContext = CurrentRequestManager.get();

        String boundary = generateBoundary();
        appendBoundaryIntoMediaType(requestContext, boundary, mediaType);
        MultipartFormDataOutput formData;
        if (o instanceof MultipartFormDataOutput) {
            formData = (MultipartFormDataOutput) o;
        } else if (o instanceof List<?> list
                && (list.isEmpty() || list.get(0) instanceof EntityPart)) {
            formData = entityPartsToFormData((List<EntityPart>) list);
        } else {
            formData = toFormData(o);
        }
        write(formData, boundary, outputStream, requestContext);
    }

    private MultipartFormDataOutput entityPartsToFormData(List<EntityPart> parts) {
        MultipartFormDataOutput output = new MultipartFormDataOutput();
        for (EntityPart part : parts) {
            InputStream content = part.getContent();
            MediaType partMediaType = part.getMediaType();
            if (partMediaType == null) {
                partMediaType = MediaType.APPLICATION_OCTET_STREAM_TYPE;
            }
            String fileName = part.getFileName().orElse(null);
            MultivaluedMap<String, Object> headers = new QuarkusMultivaluedHashMap<>();
            if (part.getHeaders() != null) {
                for (Map.Entry<String, List<String>> entry : part.getHeaders().entrySet()) {
                    for (String value : entry.getValue()) {
                        headers.add(entry.getKey(), value);
                    }
                }
            }
            output.addFormData(part.getName(), content, partMediaType, fileName, headers);
        }
        return output;
    }

    private MultipartFormDataOutput toFormData(Object o) {
        String transformer = getGeneratedMapperClassNameFor(o.getClass().getName());
        BeanFactory.BeanInstance instance = new ReflectionBeanFactoryCreator().apply(transformer).createInstance();
        return ((MultipartOutputInjectionTarget) instance.getInstance()).mapFrom(o);
    }

    private void write(MultipartFormDataOutput formDataOutput, String boundary, OutputStream outputStream,
            ResteasyReactiveRequestContext requestContext)
            throws IOException {
        Charset charset = requestContext.getDeployment().getRuntimeConfiguration().body().defaultCharset();
        String boundaryLine = "--" + boundary;
        Map<String, List<PartItem>> parts = formDataOutput.getAllFormData();
        for (var entry : parts.entrySet()) {
            String partName = entry.getKey();
            List<PartItem> partItems = entry.getValue();
            if (partItems.isEmpty()) {
                continue;
            }
            for (PartItem part : partItems) {
                Object partValue = part.getEntity();
                if (partValue != null) {
                    if (isListOf(part, File.class) || isListOf(part, FileDownload.class)) {
                        List<Object> list = (List<Object>) partValue;
                        for (int i = 0; i < list.size(); i++) {
                            writePart(partName, list.get(i), part, boundaryLine, charset, outputStream, requestContext);
                        }
                    } else {
                        writePart(partName, partValue, part, boundaryLine, charset, outputStream, requestContext);
                    }
                }
            }

        }

        // write boundary: -- ... --
        write(outputStream, boundaryLine + DOUBLE_DASH, charset);
    }

    private void writePart(String partName,
            Object partValue,
            PartItem part,
            String boundaryLine,
            Charset charset,
            OutputStream outputStream,
            ResteasyReactiveRequestContext requestContext) throws IOException {

        MediaType partType = part.getMediaType();
        Object entity = partValue;
        if (partValue instanceof FileDownload) {
            FileDownload fileDownload = (FileDownload) partValue;
            entity = fileDownload.filePath().toFile();
            // overwrite properties if set
            partName = isNotEmpty(fileDownload.name()) ? fileDownload.name() : partName;
            partType = isNotEmpty(fileDownload.contentType()) ? MediaType.valueOf(fileDownload.contentType()) : partType;
            if (isNotEmpty(fileDownload.charSet()) && partType != null
                    && !partType.getParameters().containsKey(MediaType.CHARSET_PARAMETER)) {
                partType = partType.withCharset(fileDownload.charSet());
            }
        }

        // write boundary: --...
        writeLine(outputStream, boundaryLine, charset);
        // write headers
        writeHeaders(partName, partValue, partType, part, charset, outputStream);

        // extra line
        writeLine(outputStream, charset);

        // write content
        writeEntity(outputStream, entity, partType, requestContext);
        // extra line
        writeLine(outputStream, charset);
    }

    private void writeHeaders(String partName, Object partValue, MediaType partType, PartItem part, Charset charset,
            OutputStream outputStream) throws IOException {
        part.getHeaders().put(HttpHeaders.CONTENT_DISPOSITION, List.of("form-data; name=\"" + partName + "\""
                + getFileNameIfFile(partValue, part.getFilename())));
        part.getHeaders().put(CONTENT_TYPE, List.of(partType));
        for (Map.Entry<String, List<Object>> entry : part.getHeaders().entrySet()) {
            writeLine(outputStream, entry.getKey() + ": " + entry.getValue().stream().map(String::valueOf)
                    .collect(Collectors.joining("; ")), charset);
        }
    }

    private String getFileNameIfFile(Object value, String partFileName) {
        if (value instanceof File) {
            return "; filename=\"" + ((File) value).getName() + "\"";
        } else if (value instanceof FileDownload) {
            FileDownload fileDownload = (FileDownload) value;
            String fileName = isNotEmpty(fileDownload.fileName()) ? fileDownload.fileName()
                    : fileDownload.filePath().getFileName().toString();
            return "; filename=\"" + fileName + "\"";
        } else if (partFileName != null) {
            return "; filename=\"" + partFileName + "\"";
        }

        return "";
    }

    private void writeLine(OutputStream os, String text, Charset defaultCharset) throws IOException {
        write(os, text, defaultCharset);
        writeLine(os, defaultCharset);
    }

    private void write(OutputStream os, String text, Charset defaultCharset) throws IOException {
        write(os, text.getBytes(defaultCharset));
    }

    private void write(OutputStream os, byte[] bytes) throws IOException {
        os.write(bytes);
    }

    private void writeLine(OutputStream os, Charset defaultCharset) throws IOException {
        os.write(LINE_SEPARATOR.getBytes(defaultCharset));
    }

    private void writeEntity(OutputStream os, Object entity, MediaType mediaType, ResteasyReactiveRequestContext context)
            throws IOException {
        ServerSerialisers serializers = context.getDeployment().getSerialisers();
        Class<?> entityClass = entity.getClass();
        Type entityType = null;
        @SuppressWarnings("unchecked")
        MessageBodyWriter<Object>[] writers = (MessageBodyWriter<Object>[]) serializers
                .findWriters(null, entityClass, mediaType, RuntimeType.SERVER)
                .toArray(ServerSerialisers.NO_WRITER);
        boolean wrote = false;
        for (MessageBodyWriter<Object> writer : writers) {
            if (writer.isWriteable(entityClass, entityType, Serialisers.NO_ANNOTATION, mediaType)) {
                try (NoopCloseAndFlushOutputStream writerOutput = new NoopCloseAndFlushOutputStream(os)) {
                    // FIXME: spec doesn't really say what headers we should use here
                    writer.writeTo(entity, entityClass, entityType, Serialisers.NO_ANNOTATION, mediaType,
                            new QuarkusMultivaluedHashMap<>(), writerOutput);
                    wrote = true;
                }

                break;
            }
        }

        if (!wrote) {
            throw new IllegalStateException("Could not find MessageBodyWriter for " + entityClass + " as " + mediaType);
        }
    }

    private String generateBoundary() {
        return UUID.randomUUID().toString();
    }

    private void appendBoundaryIntoMediaType(ResteasyReactiveRequestContext requestContext, String boundary,
            MediaType mediaType) {
        MediaType mediaTypeWithBoundary = new MediaType(mediaType.getType(), mediaType.getSubtype(),
                Collections.singletonMap(BOUNDARY_PARAM, boundary));
        requestContext.setResponseContentType(mediaTypeWithBoundary);

        // this is a total hack, but it's needed to make RestResponse<MultipartFormDataOutput> work properly
        requestContext.serverResponse().setResponseHeader(CONTENT_TYPE, mediaTypeWithBoundary.toString());
        if (requestContext.getResponse().isCreated()) {
            requestContext.getResponse().get().getHeaders().remove(CONTENT_TYPE);
        }
    }

    private boolean isNotEmpty(String str) {
        return str != null && !str.isEmpty();
    }

    private boolean isListOf(PartItem part, Class<?> paramType) {
        if (!(part.getEntity() instanceof Collection)) {
            return false;
        }

        return paramType.getName().equals(part.getGenericType());
    }
}
