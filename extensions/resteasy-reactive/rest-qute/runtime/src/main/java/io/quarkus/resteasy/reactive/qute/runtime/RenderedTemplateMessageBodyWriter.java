package io.quarkus.resteasy.reactive.qute.runtime;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;

import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveResourceInfo;
import org.jboss.resteasy.reactive.server.spi.ServerMessageBodyWriter;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;
import org.jboss.resteasy.reactive.server.vertx.VertxResteasyReactiveRequestContext;

import io.netty.buffer.ByteBuf;
import io.quarkus.vertx.utils.NoBoundChecksBuffer;
import io.vertx.core.impl.buffer.VertxByteBufAllocator;

public class RenderedTemplateMessageBodyWriter implements ServerMessageBodyWriter<RenderedTemplate> {

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, ResteasyReactiveResourceInfo target, MediaType mediaType) {
        return type == RenderedTemplate.class;
    }

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return type == RenderedTemplate.class;
    }

    @Override
    public void writeResponse(RenderedTemplate rendered, Type genericType, ServerRequestContext context)
            throws WebApplicationException {
        if (context.serverResponse() instanceof VertxResteasyReactiveRequestContext vertxContext) {
            vertxContext.end(new NoBoundChecksBuffer(toDirectByteBuf(rendered)));
        } else {
            context.serverResponse().end(rendered.toByteArray());
        }
    }

    @Override
    public void writeTo(RenderedTemplate rendered, Class<?> type, Type genericType, Annotation[] annotations,
            MediaType mediaType, MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream) throws IOException {
        rendered.writeTo(entityStream);
    }

    private static ByteBuf toDirectByteBuf(RenderedTemplate rendered) {
        int length = rendered.byteLength();
        ByteBuf buf = VertxByteBufAllocator.POOLED_ALLOCATOR.directBuffer(length, length);
        try {
            rendered.writeTo(buf);
        } catch (Throwable t) {
            buf.release();
            throw t;
        }
        return buf;
    }
}
