package io.quarkus.it.kafka.zstd;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import com.github.luben.zstd.RecyclingBufferPool;
import com.github.luben.zstd.Zstd;
import com.github.luben.zstd.ZstdDecompressCtx;
import com.github.luben.zstd.ZstdDirectBufferCompressingStream;
import com.github.luben.zstd.ZstdInputStreamNoFinalizer;
import com.github.luben.zstd.ZstdOutputStreamNoFinalizer;

/**
 * Calls zstd-jni from inside the application, the same way the libraries Quarkus ships call it.
 * <p>
 * Each {@code api} mirrors the calls of one of them, so an incompatible zstd-jni upgrade shows up here
 * even when the library itself is not part of the test.
 */
@Path("/zstd")
@Consumes(MediaType.APPLICATION_OCTET_STREAM)
@Produces(MediaType.APPLICATION_OCTET_STREAM)
public class ZstdJniResource {

    /**
     * zstd-jni is a multi-release jar: from Java 22 it binds the native library with the foreign function API,
     * through a class that only exists in that variant, and with JNI before.
     */
    @GET
    @Path("/binding")
    @Produces(MediaType.TEXT_PLAIN)
    public String binding() {
        try {
            Class.forName("com.github.luben.zstd.ZstdBinding", false, Zstd.class.getClassLoader());
            return "ffm";
        } catch (ClassNotFoundException e) {
            return "jni";
        }
    }

    @POST
    @Path("/compress/{api}")
    public byte[] compress(@PathParam("api") String api, @QueryParam("level") @DefaultValue("3") int level, byte[] body)
            throws IOException {
        byte[] src = body == null ? new byte[0] : body;
        switch (api) {
            case "kafka":
                // org.apache.kafka.common.compress.ZstdCompression#wrapForOutput
                ByteArrayOutputStream kafkaOut = new ByteArrayOutputStream();
                try (OutputStream out = new ZstdOutputStreamNoFinalizer(kafkaOut, RecyclingBufferPool.INSTANCE, level)) {
                    out.write(src);
                }
                return kafkaOut.toByteArray();
            case "netty":
                // io.netty.handler.codec.compression.ZstdEncoder
                ByteBuffer nettySrc = direct(src);
                ByteBuffer nettyDst = ByteBuffer.allocateDirect((int) Zstd.compressBound(src.length));
                Zstd.compress(nettyDst, nettySrc, level);
                nettyDst.flip();
                return bytes(nettyDst);
            case "mongodb":
                // com.mongodb.internal.connection.ZstdCompressor#compress
                byte[] mongoDst = new byte[(int) Zstd.compressBound(src.length)];
                long mongoSize = Zstd.compress(mongoDst, src, level);
                if (Zstd.isError(mongoSize)) {
                    throw new IOException(Zstd.getErrorName(mongoSize));
                }
                return Arrays.copyOf(mongoDst, (int) mongoSize);
            case "httpclient5":
                // org.apache.hc.client5.http.async.methods.DeflatingZstdEntityProducer
                ByteArrayOutputStream hcOut = new ByteArrayOutputStream();
                ByteBuffer hcDst = ByteBuffer.allocateDirect(ZstdDirectBufferCompressingStream.recommendedOutputBufferSize());
                try (ZstdDirectBufferCompressingStream stream = new ZstdDirectBufferCompressingStream(hcDst, level) {
                    @Override
                    protected ByteBuffer flushBuffer(ByteBuffer toFlush) {
                        toFlush.flip();
                        hcOut.writeBytes(bytes(toFlush));
                        toFlush.clear();
                        return toFlush;
                    }
                }) {
                    stream.compress(direct(src));
                }
                return hcOut.toByteArray();
            default:
                throw new BadRequestException("Unknown api: " + api);
        }
    }

    @POST
    @Path("/decompress/{api}")
    public byte[] decompress(@PathParam("api") String api, byte[] src) throws IOException {
        switch (api) {
            case "kafka":
                // org.apache.kafka.common.compress.ZstdCompression#wrapForInput
                try (InputStream in = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(src),
                        RecyclingBufferPool.INSTANCE)) {
                    return in.readAllBytes();
                }
            case "netty":
                // io.netty.handler.codec.compression.ZstdDecoder
                try (ZstdInputStreamNoFinalizer in = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(src))) {
                    in.setContinuous(true);
                    return in.readAllBytes();
                }
            case "mongodb":
                // com.mongodb.internal.connection.ZstdCompressor#getInputStream, the size comes from the wire protocol
                long size = Zstd.getFrameContentSize(src, 0, src.length);
                if (size < 0) {
                    throw new BadRequestException("The frame does not declare its content size");
                }
                byte[] dst = new byte[(int) size];
                try (InputStream in = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(src))) {
                    int read = in.readNBytes(dst, 0, dst.length);
                    if (read != dst.length) {
                        throw new IOException("Expected " + dst.length + " bytes, got " + read);
                    }
                }
                return dst;
            case "httpclient5":
                // org.apache.hc.client5.http.async.methods.InflatingZstdDataConsumer
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ByteBuffer hcSrc = direct(src);
                ByteBuffer hcDst = ByteBuffer.allocateDirect((int) Zstd.blockSizeMax());
                try (ZstdDecompressCtx ctx = new ZstdDecompressCtx()) {
                    while (hcSrc.hasRemaining()) {
                        ctx.decompressDirectByteBufferStream(hcDst, hcSrc);
                        hcDst.flip();
                        out.writeBytes(bytes(hcDst));
                        hcDst.clear();
                    }
                }
                return out.toByteArray();
            default:
                throw new BadRequestException("Unknown api: " + api);
        }
    }

    private static ByteBuffer direct(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(bytes.length);
        buffer.put(bytes);
        buffer.flip();
        return buffer;
    }

    private static byte[] bytes(ByteBuffer buffer) {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }
}
