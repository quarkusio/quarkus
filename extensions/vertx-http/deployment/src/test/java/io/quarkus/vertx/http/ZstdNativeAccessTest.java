package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.ModuleEnableNativeAccessBuildItem;
import io.quarkus.test.QuarkusExtensionTest;

class ZstdNativeAccessTest {

    @SuppressWarnings("Convert2Lambda")
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .addBuildChainCustomizer(new Consumer<>() {
                @Override
                public void accept(BuildChainBuilder builder) {
                    builder.addBuildStep(new BuildStep() {
                        @Override
                        public void execute(BuildContext context) {
                            assertThat(QuarkusClassLoader.isClassPresentAtRuntime("com.github.luben.zstd.Zstd")).isTrue();
                            assertThat(context.consumeMulti(ModuleEnableNativeAccessBuildItem.class))
                                    .extracting(ModuleEnableNativeAccessBuildItem::moduleName)
                                    .contains("com.github.luben.zstd_jni");
                            context.produce(new FeatureBuildItem("zstd-native-access-test"));
                        }
                    }).consumes(ModuleEnableNativeAccessBuildItem.class).produces(FeatureBuildItem.class).build();
                }
            });

    @Test
    void registersZstdJniNativeAccess() {
        // The assertion runs during augmentation, where the native-access build items are available.
    }
}
