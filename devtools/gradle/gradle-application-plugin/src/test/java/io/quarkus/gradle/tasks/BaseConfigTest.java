package io.quarkus.gradle.tasks;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class BaseConfigTest {
    /**
     * Mimics the map produced by {@link QuarkusConfigValueSource}, which always includes the values required to expand
     * the {@code PackageConfig} and {@code NativeConfig} defaults.
     */
    private static BaseConfig baseConfig(Map<String, String> values) {
        Map<String, String> configValues = new HashMap<>(values);
        configValues.put("java.home", System.getProperty("java.home"));
        configValues.put("user.home", System.getProperty("user.home"));
        configValues.put("platform.quarkus.native.builder-image", "mandrel");
        return new BaseConfig(configValues);
    }

    @Test
    void jarEnabledByDefault() {
        BaseConfig baseConfig = baseConfig(Map.of());

        assertThat(baseConfig.nativeConfig().enabled()).isFalse();
        assertThat(baseConfig.packageConfig().jar().enabled()).isTrue();
    }

    @Test
    void jarDisabledByDefaultWhenNativeEnabled() {
        BaseConfig baseConfig = baseConfig(Map.of("quarkus.native.enabled", "true"));

        assertThat(baseConfig.nativeConfig().enabled()).isTrue();
        assertThat(baseConfig.packageConfig().jar().enabled()).isFalse();
    }

    @Test
    void jarDisabledByDefaultWhenNativeSourcesOnly() {
        BaseConfig baseConfig = baseConfig(Map.of(
                "quarkus.native.enabled", "true",
                "quarkus.native.sources-only", "true"));

        assertThat(baseConfig.nativeConfig().sourcesOnly()).isTrue();
        assertThat(baseConfig.packageConfig().jar().enabled()).isFalse();
    }

    @Test
    void jarExplicitlyEnabledWhenNativeEnabled() {
        BaseConfig baseConfig = baseConfig(Map.of(
                "quarkus.native.enabled", "true",
                "quarkus.package.jar.enabled", "true"));

        assertThat(baseConfig.nativeConfig().enabled()).isTrue();
        assertThat(baseConfig.packageConfig().jar().enabled()).isTrue();
    }

    @Test
    void jarExplicitlyDisabledWithoutNative() {
        BaseConfig baseConfig = baseConfig(Map.of("quarkus.package.jar.enabled", "false"));

        assertThat(baseConfig.nativeConfig().enabled()).isFalse();
        assertThat(baseConfig.packageConfig().jar().enabled()).isFalse();
    }
}
