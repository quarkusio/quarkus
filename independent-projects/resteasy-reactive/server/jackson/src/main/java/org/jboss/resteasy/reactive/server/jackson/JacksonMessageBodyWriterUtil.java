package org.jboss.resteasy.reactive.server.jackson;

import static org.jboss.resteasy.reactive.common.providers.serialisers.JsonMessageBodyWriterUtil.setContentTypeIfNecessary;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;

import jakarta.ws.rs.core.MultivaluedMap;

import org.jboss.resteasy.reactive.server.StreamingOutputStream;

import com.fasterxml.jackson.annotation.JsonView;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.ObjectWriter;

public final class JacksonMessageBodyWriterUtil {

    private JacksonMessageBodyWriterUtil() {
    }

    public static ObjectWriter createDefaultWriter(ObjectMapper mapper) {
        // we don't want the ObjectWriter to close the stream automatically, as we want to handle closing manually at the proper points
        return setNecessaryWriteConfig(mapper.writer());
    }

    public static ObjectWriter setNecessaryWriteConfig(ObjectWriter writer) {
        return writer
                .without(StreamWriteFeature.AUTO_CLOSE_TARGET)
                .without(StreamWriteFeature.FLUSH_PASSED_TO_STREAM);
    }

    public static ObjectReader setNecessaryReadConfig(ObjectReader reader) {
        return reader.without(StreamReadFeature.AUTO_CLOSE_SOURCE);
    }

    /**
     * Writes the value to the stream and rethrows an {@link IOException} of the stream as is.
     * <p>
     * Jackson wraps such an exception in an unchecked {@link JacksonException}, which hides that the client has likely
     * closed the connection. An {@link IOException} that comes from the value itself, for example from a getter, is an
     * application error, so it stays wrapped.
     */
    public static void writeValue(ObjectWriter writer, OutputStream stream, Object value) throws IOException {
        FailureTrackingOutputStream trackingStream = new FailureTrackingOutputStream(stream);
        try {
            writer.writeValue(trackingStream, value);
        } catch (JacksonException e) {
            if (e.getCause() instanceof IOException cause && cause == trackingStream.failure) {
                throw cause;
            }
            throw e;
        }
    }

    public static void doLegacyWrite(Object o, Annotation[] annotations, MultivaluedMap<String, Object> httpHeaders,
            OutputStream entityStream, ObjectWriter defaultWriter) throws IOException {
        setContentTypeIfNecessary(httpHeaders);
        if ((o instanceof String) && (!(entityStream instanceof StreamingOutputStream))) {
            // YUK: done in order to avoid adding extra quotes... when we are not streaming a result
            entityStream.write(((String) o).getBytes(StandardCharsets.UTF_8));
        } else {
            if (annotations != null) {
                for (Annotation annotation : annotations) {
                    if (JsonView.class.equals(annotation.annotationType())) {
                        if (handleJsonView(((JsonView) annotation), o, entityStream, defaultWriter)) {
                            return;
                        }
                    }
                }
            }
            entityStream.write(defaultWriter.writeValueAsString(o).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static boolean handleJsonView(JsonView jsonView, Object o, OutputStream stream, ObjectWriter defaultWriter)
            throws IOException {
        if ((jsonView != null) && (jsonView.value().length > 0)) {
            writeValue(defaultWriter.withView(jsonView.value()[0]), stream, o);
            return true;
        }
        return false;
    }

    private static final class FailureTrackingOutputStream extends FilterOutputStream {

        private IOException failure;

        private FailureTrackingOutputStream(OutputStream delegate) {
            super(delegate);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            try {
                out.write(b, off, len);
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                }
                throw e;
            }
        }
    }
}
