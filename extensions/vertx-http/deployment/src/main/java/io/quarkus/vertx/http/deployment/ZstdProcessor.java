package io.quarkus.vertx.http.deployment;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.ModuleEnableNativeAccessBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.pkg.NativeConfig;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.vertx.http.runtime.VertxHttpBuildTimeConfig;

class ZstdProcessor {

    @BuildStep
    @Produce(ServiceStartBuildItem.class)
    void validateZstd(VertxHttpBuildTimeConfig httpBuildTimeConfig, NativeConfig nativeConfig) {
        if (!httpBuildTimeConfig.enableCompression() || httpBuildTimeConfig.compressors().isEmpty()
                || httpBuildTimeConfig.compressors().get().stream().noneMatch("zstd"::equalsIgnoreCase)) {
            return;
        }
        if (nativeConfig.enabled()) {
            throw new ConfigurationException(
                    "quarkus.http.compressors contains 'zstd' but Zstandard compression is not supported in native mode.");
        }
        if (!isZstdJniPresent()) {
            throw new ConfigurationException(
                    "quarkus.http.compressors contains 'zstd' but zstd-jni is not available. Add the"
                            + " com.github.luben:zstd-jni dependency to your project.");
        }
    }

    @BuildStep
    ModuleEnableNativeAccessBuildItem zstdJniEnableNativeAccess() {
        // Netty also uses zstd-jni for request decompression when it is present.
        if (isZstdJniPresent()) {
            return new ModuleEnableNativeAccessBuildItem("com.github.luben.zstd_jni");
        }
        return null;
    }

    private static boolean isZstdJniPresent() {
        return QuarkusClassLoader.isClassPresentAtRuntime("com.github.luben.zstd.Zstd");
    }
}
