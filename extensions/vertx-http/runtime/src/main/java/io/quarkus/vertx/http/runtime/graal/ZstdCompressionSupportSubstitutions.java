package io.quarkus.vertx.http.runtime.graal;

import java.util.OptionalInt;

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

import io.vertx.core.http.CompressionConfig;

public class ZstdCompressionSupportSubstitutions {
}

@TargetClass(className = "io.quarkus.vertx.http.runtime.options.ZstdCompressionSupport")
final class Target_io_quarkus_vertx_http_runtime_options_ZstdCompressionSupport {

    // Native builds reject Zstandard response compression during augmentation. Cut the links to the JVM-only compression calls.
    @Substitute
    static void addZstd(CompressionConfig compression, OptionalInt compressionLevel) {
        throw new IllegalStateException("Zstandard compression is not supported in native mode");
    }
}
