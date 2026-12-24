package io.quarkus.deployment.runnerjar;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import java.util.jar.JarFile;

import io.quarkus.bootstrap.app.AugmentResult;
import io.quarkus.bootstrap.app.QuarkusBootstrap;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsJar;

/**
 * Verifies that {@code quarkus.package.jar.user-configured-ignored-entries} also applies to the dependency entries that are
 * merged in an uber-jar, such as the service files.
 */
public class UberJarIgnoredServiceTest extends BootstrapFromOriginalJarTestBase {

    private static final String IGNORED_SERVICE = "META-INF/services/org.acme.IgnoredService";
    private static final String MERGED_SERVICE = "META-INF/services/org.acme.MergedService";

    @Override
    protected TsArtifact composeApplication() {
        final TsArtifact dep = TsArtifact.jar("services-dep")
                .setContent(new TsJar()
                        .addEntry("org.acme.IgnoredServiceImpl", IGNORED_SERVICE)
                        .addEntry("org.acme.MergedServiceImpl", MERGED_SERVICE));

        return TsArtifact.jar("app")
                .addManagedDependency(platformDescriptor())
                .addManagedDependency(platformProperties())
                .addDependency(dep);
    }

    @Override
    protected void testBootstrap(QuarkusBootstrap creator) throws Exception {
        final AugmentResult app = creator.bootstrap().createAugmentor().createProductionApplication();

        try (JarFile jar = new JarFile(app.getJar().getPath().toFile())) {
            assertThat(jar.getEntry(MERGED_SERVICE)).isNotNull();
            assertThat(jar.getEntry(IGNORED_SERVICE)).isNull();
        }
    }

    @Override
    protected Properties buildSystemProperties() {
        var props = new Properties();
        props.setProperty("quarkus.package.jar.type", "uber-jar");
        props.setProperty("quarkus.package.jar.user-configured-ignored-entries", IGNORED_SERVICE);
        return props;
    }
}
