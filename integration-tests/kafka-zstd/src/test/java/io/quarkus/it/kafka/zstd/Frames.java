package io.quarkus.it.kafka.zstd;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

import com.github.luben.zstd.ZstdOutputStream;

/**
 * Zstandard frames compressed by the tests, for the application to decompress.
 */
final class Frames {

    static final byte[] PAYLOAD = Payloads.bytes(60_000, 42);

    private Frames() {
    }

    /**
     * @return {@link #PAYLOAD} compressed as a stream: the frame does not declare the size of its content, has several
     *         blocks as the stream is flushed halfway, and ends with a checksum
     */
    static byte[] streamed() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZstdOutputStream out = new ZstdOutputStream(bytes, 5)) {
            out.setChecksum(true);
            out.write(PAYLOAD, 0, PAYLOAD.length / 2);
            out.flush();
            out.write(PAYLOAD, PAYLOAD.length / 2, PAYLOAD.length - PAYLOAD.length / 2);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    static byte[] twice(byte[] bytes) {
        byte[] twice = new byte[bytes.length * 2];
        System.arraycopy(bytes, 0, twice, 0, bytes.length);
        System.arraycopy(bytes, 0, twice, bytes.length, bytes.length);
        return twice;
    }
}
