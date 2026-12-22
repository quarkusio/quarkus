package io.quarkus.vertx.http.deployment;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.pkg.NativeConfig;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.vertx.http.runtime.VertxHttpBuildTimeConfig;

class ZstdProcessor {

    @BuildStep
    @Produce(ServiceStartBuildItem.class)
    void validateZstd(VertxHttpBuildTimeConfig httpBuildTimeConfig, NativeConfig nativeConfig) {
        if (httpBuildTimeConfig.compressors().isEmpty()
                || httpBuildTimeConfig.compressors().get().stream().noneMatch("zstd"::equalsIgnoreCase)) {
            return;
        }
        if (nativeConfig.enabled()) {
            throw new ConfigurationException(
                    "quarkus.http.compressors contains 'zstd' but Zstandard compression is not supported in native mode.");
        }
        if (!QuarkusClassLoader.isClassPresentAtRuntime("com.github.luben.zstd.Zstd")) {
            throw new ConfigurationException(
                    "quarkus.http.compressors contains 'zstd' but zstd-jni is not available. Add the"
                            + " com.github.luben:zstd-jni dependency to your project.");
        }
    }
}
