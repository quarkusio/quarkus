package io.quarkus.resteasy.reactive.qute.runtime;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;
import io.quarkus.qute.ChunkWriter;

/**
 * A rendered template as UTF-8 chunks. {@link #toString()} decodes it once, e.g. for response filters.
 */
public final class RenderedTemplate implements ChunkWriter, CharSequence {

    private final List<byte[]> chunks = new ArrayList<>();
    private int byteLength;
    private String string;
    // bytes decoded into string: more may be written after toString()
    private int stringByteLength;

    RenderedTemplate() {
    }

    @Override
    public void write(String chunk) {
        byte[] encoded = chunk.getBytes(StandardCharsets.UTF_8);
        chunks.add(encoded);
        byteLength += encoded.length;
    }

    @Override
    public void write(byte[] chunk) {
        chunks.add(chunk);
        byteLength += chunk.length;
    }

    int byteLength() {
        return byteLength;
    }

    void writeTo(ByteBuf buf) {
        for (byte[] chunk : chunks) {
            buf.writeBytes(chunk);
        }
    }

    void writeTo(OutputStream out) throws IOException {
        for (byte[] chunk : chunks) {
            out.write(chunk);
        }
    }

    byte[] toByteArray() {
        byte[] out = new byte[byteLength];
        int offset = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, out, offset, chunk.length);
            offset += chunk.length;
        }
        return out;
    }

    @Override
    public String toString() {
        String s = string;
        if (s == null || stringByteLength != byteLength) {
            s = string = new String(chunks.size() == 1 ? chunks.get(0) : toByteArray(), StandardCharsets.UTF_8);
            stringByteLength = byteLength;
        }
        return s;
    }

    @Override
    public int length() {
        return toString().length();
    }

    @Override
    public char charAt(int index) {
        return toString().charAt(index);
    }

    @Override
    public CharSequence subSequence(int start, int end) {
        return toString().subSequence(start, end);
    }
}
