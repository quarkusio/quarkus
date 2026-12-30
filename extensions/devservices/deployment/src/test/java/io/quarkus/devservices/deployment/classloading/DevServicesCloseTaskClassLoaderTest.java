package io.quarkus.devservices.deployment.classloading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.exporter.ExplodedExporter;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.bootstrap.app.CuratedApplication;
import io.quarkus.bootstrap.app.QuarkusBootstrap;
import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.test.common.PathTestHelper;

class DevServicesCloseTaskClassLoaderTest {

    private static final String CLASS_LOADERS = "class-loaders";
    private static final int RUNS = 4;

    @TempDir
    Path applicationDir;

    /**
     * Continuous testing creates an initial runtime application for every test run, from an application that is only closed
     * when dev mode ends. The first and the last run are left out, because some static fields keep a single class loader or
     * configuration.
     */
    @Test
    void deploymentClassLoadersOfPreviousTestRunsAreCollected() throws Exception {
        Path applicationRoot = ShrinkWrap.create(JavaArchive.class)
                .addClass(Greeting.class)
                .as(ExplodedExporter.class)
                .exportExplodedInto(applicationDir.toFile()).toPath();
        Path testClasses = PathTestHelper.getTestClassesLocation(DevServicesCloseTaskClassLoaderTest.class);
        List<WeakReference<ClassLoader>> deploymentClassLoaders = new ArrayList<>();

        try (CuratedApplication application = QuarkusBootstrap.builder()
                .setApplicationRoot(applicationRoot)
                .setProjectRoot(Path.of("").toAbsolutePath())
                .setTargetDirectory(Files.createDirectories(applicationDir.resolve("target")))
                .setMode(QuarkusBootstrap.Mode.CONTINUOUS_TEST)
                .setTest(true)
                .setIsolateDeployment(true)
                .addAdditionalDeploymentArchive(testClasses)
                .addExcludedPath(testClasses)
                .build().bootstrap()) {
            for (int run = 0; run < RUNS; run++) {
                application
                        .createAugmentor(ClassLoaderRecorder.class.getName(), Map.of(CLASS_LOADERS, deploymentClassLoaders))
                        .createInitialRuntimeApplication()
                        .getClassLoader().close();
            }

            assertThat(deploymentClassLoaders).hasSize(RUNS);
            await().untilAsserted(() -> {
                System.gc();
                assertThat(deploymentClassLoaders.subList(1, RUNS - 1)).extracting(WeakReference::get).containsOnlyNulls();
            });
        }
    }

    /**
     * Build steps run with the deployment class loader as the context class loader.
     */
    public static class ClassLoaderRecorder implements Function<Map<String, Object>, List<Consumer<BuildChainBuilder>>> {

        @Override
        @SuppressWarnings("unchecked")
        public List<Consumer<BuildChainBuilder>> apply(Map<String, Object> properties) {
            List<WeakReference<ClassLoader>> classLoaders = (List<WeakReference<ClassLoader>>) properties.get(CLASS_LOADERS);
            return List.of(buildChain -> buildChain.addBuildStep(context -> {
                classLoaders.add(new WeakReference<>(Thread.currentThread().getContextClassLoader()));
                context.produce(new FeatureBuildItem("class-loader-recorder"));
            }).produces(FeatureBuildItem.class).build());
        }
    }

    public static class Greeting {
    }
}
