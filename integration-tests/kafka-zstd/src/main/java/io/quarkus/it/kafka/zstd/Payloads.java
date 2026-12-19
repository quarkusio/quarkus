package io.quarkus.it.kafka.zstd;

import java.nio.charset.StandardCharsets;

/**
 * Deterministic, compressible payloads: the application and the tests must agree on the content without exchanging it.
 */
public final class Payloads {

    private Payloads() {
    }

    public static byte[] bytes(int size, int seed) {
        StringBuilder sb = new StringBuilder(size + 64);
        for (int i = seed; sb.length() < size; i++) {
            sb.append("{\"id\":").append(i)
                    .append(",\"name\":\"quarkus-").append(i * 31 % 1000)
                    .append("\",\"topic\":\"zstd\"}\n");
        }
        sb.setLength(size);
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }
}
