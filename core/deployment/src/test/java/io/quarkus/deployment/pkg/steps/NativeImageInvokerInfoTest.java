package io.quarkus.deployment.pkg.steps;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.quarkus.deployment.builditem.NativeImageFeatureBuildItem;
import io.quarkus.deployment.pkg.NativeConfig;
import io.quarkus.runtime.LocalesBuildTimeConfig;
import io.quarkus.runtime.graal.GraalVM.Distribution;
import io.smallrye.config.ConfigInstanceBuilder;

/**
 * Tests the {@code native-image} arguments that {@link NativeImageBuildStep.NativeImageInvokerInfo.Builder} produces
 * for a given GraalVM version.
 */
public class NativeImageInvokerInfoTest {

    private static final String SPAWN_ISOLATES = "-H:-SpawnIsolates";

    @Test
    public void testSpawnIsolatesPassedBeforeGraalVM25_2() {
        assertThat(nativeImageArgs(new GraalVM.Version("Mandrel 25.0.5.1", "25.0.5.1", "25", Distribution.MANDREL)))
                .contains(SPAWN_ISOLATES);
        assertThat(nativeImageArgs(new GraalVM.Version("GraalVM 25.1.0", "25.1.0", "25", Distribution.GRAALVM)))
                .contains(SPAWN_ISOLATES);
    }

    @Test
    public void testSpawnIsolatesSkippedSinceGraalVM25_2() {
        assertThat(nativeImageArgs(new GraalVM.Version("GraalVM 25.2.0", "25.2.0", "25", Distribution.GRAALVM)))
                .doesNotContain(SPAWN_ISOLATES);
        assertThat(nativeImageArgs(new GraalVM.Version("GraalVM 25.2.4", "25.2.4", "25", Distribution.GRAALVM)))
                .doesNotContain(SPAWN_ISOLATES);
        assertThat(nativeImageArgs(new GraalVM.Version("GraalVM 26.0.0", "26.0.0", "26", Distribution.GRAALVM)))
                .doesNotContain(SPAWN_ISOLATES);
    }

    @SuppressWarnings("deprecation")
    private static List<String> nativeImageArgs(GraalVM.Version graalVMVersion) {
        NativeConfig nativeConfig = ConfigInstanceBuilder.forInterface(NativeConfig.class)
                .with(NativeConfig::enabled, true)
                .with(NativeConfig::enableIsolates, false)
                .with(NativeConfig::builderImage, ConfigInstanceBuilder.forInterface(NativeConfig.BuilderImageConfig.class)
                        .with(NativeConfig.BuilderImageConfig::image, "mandrel")
                        .build())
                .build();
        LocalesBuildTimeConfig localesConfig = ConfigInstanceBuilder.forInterface(LocalesBuildTimeConfig.class)
                .with(LocalesBuildTimeConfig::locales, Set.of(Locale.ENGLISH))
                .build();
        return new NativeImageBuildStep.NativeImageInvokerInfo.Builder()
                .setNativeConfig(nativeConfig)
                .setLocalesBuildTimeConfig(localesConfig)
                .setNativeImageProperties(List.of())
                .setExcludeConfigs(List.of())
                .setNativeImageFeatures(List.of(new NativeImageFeatureBuildItem("io.quarkus.test.Feature")))
                .setGraalVMVersion(graalVMVersion)
                .setNativeImageName("app-runner")
                .setRunnerJarName("app-runner.jar")
                .build()
                .getArgs();
    }
}
