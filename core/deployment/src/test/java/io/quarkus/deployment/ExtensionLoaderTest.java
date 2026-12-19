package io.quarkus.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.builder.BuildChain;
import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.dev.spi.DevModeType;
import io.quarkus.runtime.LaunchMode;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.smallrye.config.SmallRyeConfigProviderResolver;

class ExtensionLoaderTest {

    static final AtomicBoolean STATIC_INIT_RAN = new AtomicBoolean(false);

    private SmallRyeConfig config;

    @BeforeEach
    void registerConfig() {
        config = new SmallRyeConfigBuilder().build();
        SmallRyeConfigProviderResolver.instance().registerConfig(config, Thread.currentThread().getContextClassLoader());
    }

    @AfterEach
    void releaseConfig() {
        if (config != null) {
            SmallRyeConfigProviderResolver.instance().releaseConfig(config);
        }
    }

    public static final class MissingBuildItem extends SimpleBuildItem {
    }

    public static final class PresentBuildItem extends SimpleBuildItem {
    }

    @BuildSteps(onlyIf = IsDevelopment.class)
    public static class DevOnlyProcessorWithMissingSignatureType {

        static {
            STATIC_INIT_RAN.set(true);
        }

        @BuildStep
        MissingBuildItem produceMissing() {
            return new MissingBuildItem();
        }
    }

    @BuildSteps(onlyIfNot = IsProduction.class)
    public static class NonProductionProcessor {

        @BuildStep
        PresentBuildItem producePresent() {
            return new PresentBuildItem();
        }
    }

    @Test
    void disabledBuildStepsClassIsNotInitializedOrReflected() throws Exception {
        STATIC_INIT_RAN.set(false);
        ClassLoader hidingClassLoader = new HidingClassLoader(
                ExtensionLoaderTest.class.getClassLoader(),
                DevOnlyProcessorWithMissingSignatureType.class.getName(),
                MissingBuildItem.class.getName());

        Class<?> processorClass = Class.forName(
                DevOnlyProcessorWithMissingSignatureType.class.getName(),
                false,
                hidingClassLoader);

        BooleanSupplierFactoryBuildItem normalBsf = new BooleanSupplierFactoryBuildItem(LaunchMode.NORMAL, null);
        Consumer<BuildChainBuilder> chainConfig = ExtensionLoader.loadStepsFromClass(processorClass, normalBsf);

        assertThat(chainConfig).isNotNull();
        assertThat(STATIC_INIT_RAN).isFalse();
    }

    @Test
    void enabledBuildStepsClassReflectsMethodsAndFailsOnMissingSignatureType() throws Exception {
        ClassLoader hidingClassLoader = new HidingClassLoader(
                ExtensionLoaderTest.class.getClassLoader(),
                DevOnlyProcessorWithMissingSignatureType.class.getName(),
                MissingBuildItem.class.getName());

        Class<?> processorClass = Class.forName(
                DevOnlyProcessorWithMissingSignatureType.class.getName(),
                false,
                hidingClassLoader);

        BooleanSupplierFactoryBuildItem devBsf = new BooleanSupplierFactoryBuildItem(LaunchMode.DEVELOPMENT, DevModeType.LOCAL);
        assertThatThrownBy(() -> ExtensionLoader.loadStepsFromClass(processorClass, devBsf))
                .isInstanceOf(NoClassDefFoundError.class);
    }

    @Test
    void onlyIfNotClassConditionSkipsInNormalAndLoadsInDev() throws Exception {
        BooleanSupplierFactoryBuildItem normalBsf = new BooleanSupplierFactoryBuildItem(LaunchMode.NORMAL, null);
        BuildChainBuilder normalChain = BuildChain.builder();
        normalChain.addFinal(PresentBuildItem.class);
        ExtensionLoader.loadStepsFromClass(NonProductionProcessor.class, normalBsf).accept(normalChain);
        assertThat(normalChain.build().createExecutionBuilder("test").execute().consumeOptional(PresentBuildItem.class))
                .isNull();

        BooleanSupplierFactoryBuildItem devBsf = new BooleanSupplierFactoryBuildItem(LaunchMode.DEVELOPMENT, DevModeType.LOCAL);
        BuildChainBuilder devChain = BuildChain.builder();
        devChain.addFinal(PresentBuildItem.class);
        ExtensionLoader.loadStepsFromClass(NonProductionProcessor.class, devBsf).accept(devChain);
        assertThat(devChain.build().createExecutionBuilder("test").execute().consumeOptional(PresentBuildItem.class))
                .isNotNull();
    }

    /**
     * Loads {@code selfLoadedClassName} directly so its constant pool / signatures are resolved
     * through this classloader, while hiding {@code hiddenClassName}.
     */
    private static final class HidingClassLoader extends ClassLoader {
        private final String selfLoadedClassName;
        private final String hiddenClassName;

        HidingClassLoader(ClassLoader parent, String selfLoadedClassName, String hiddenClassName) {
            super(parent);
            this.selfLoadedClassName = selfLoadedClassName;
            this.hiddenClassName = hiddenClassName;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.equals(hiddenClassName)) {
                throw new ClassNotFoundException(name);
            }
            if (name.equals(selfLoadedClassName)) {
                Class<?> existing = findLoadedClass(name);
                if (existing != null) {
                    return existing;
                }
                String resource = name.replace('.', '/') + ".class";
                try (InputStream is = getParent().getResourceAsStream(resource)) {
                    if (is == null) {
                        throw new ClassNotFoundException(name);
                    }
                    byte[] bytes = is.readAllBytes();
                    Class<?> defined = defineClass(name, bytes, 0, bytes.length);
                    if (resolve) {
                        resolveClass(defined);
                    }
                    return defined;
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
            return super.loadClass(name, resolve);
        }
    }
}
