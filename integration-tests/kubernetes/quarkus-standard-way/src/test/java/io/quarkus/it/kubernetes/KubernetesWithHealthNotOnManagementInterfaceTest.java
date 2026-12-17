package io.quarkus.it.kubernetes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.fabric8.kubernetes.api.model.Container;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Probe;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.ProdBuildResults;
import io.quarkus.test.ProdModeTestResults;
import io.quarkus.test.QuarkusProdModeTest;

/**
 * The probes must use the main HTTP server, if the health endpoints are excluded from the management interface.
 */
public class KubernetesWithHealthNotOnManagementInterfaceTest {

    private static final String NAME = "kubernetes-with-health-not-on-management";

    @RegisterExtension
    static final QuarkusProdModeTest config = new QuarkusProdModeTest()
            .withApplicationRoot((jar) -> jar.addClasses(GreetingResource.class))
            .setApplicationName(NAME)
            .setApplicationVersion("0.1-SNAPSHOT")
            .withConfigurationResource(NAME + ".properties")
            .setForcedDependencies(List.of(
                    Dependency.of("io.quarkus", "quarkus-smallrye-health", Version.getVersion())));

    @ProdBuildResults
    private ProdModeTestResults prodModeTestResults;

    @Test
    public void probesUseMainServer() throws IOException {
        List<HasMetadata> kubernetesList = DeserializationUtil
                .deserializeAsList(prodModeTestResults.getBuildDir().resolve(Path.of("kubernetes", "kubernetes.yml")));
        Deployment deployment = (Deployment) kubernetesList.get(0);
        Container container = deployment.getSpec().getTemplate().getSpec().getContainers().get(0);

        assertProbe(container.getLivenessProbe(), "/app/q/health/live");
        assertProbe(container.getReadinessProbe(), "/app/q/health/ready");
        assertProbe(container.getStartupProbe(), "/app/q/health/started");
    }

    private static void assertProbe(Probe probe, String path) {
        assertThat(probe.getHttpGet().getPath()).isEqualTo(path);
        assertThat(probe.getHttpGet().getPort().getIntVal()).isEqualTo(9090);
    }
}
