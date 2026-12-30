package io.quarkus.vertx.http.runtime.options;

import java.util.OptionalInt;

import io.netty.handler.codec.compression.Zstd;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.vertx.core.http.CompressionConfig;

/**
 * Isolates the JVM-only Zstandard compression calls so they can be excluded from a native executable.
 * See {@code ZstdCompressionSupportSubstitutions}.
 */
final class ZstdCompressionSupport {

    private ZstdCompressionSupport() {
    }

    static void addZstd(CompressionConfig compression, OptionalInt compressionLevel) {
        if (!Zstd.isAvailable()) {
            throw new ConfigurationException(
                    "quarkus.http.compressors contains 'zstd' but the Zstandard native library could not be loaded."
                            + " Make sure the com.github.luben:zstd-jni dependency supports the current platform.",
                    Zstd.cause());
        }
        if (compressionLevel.isPresent()) {
            compression.addZstd(compressionLevel.getAsInt());
        } else {
            compression.addZstd();
        }
    }
}
