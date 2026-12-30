package io.quarkus.micrometer.deployment.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.deployment.metrics.MetricsCapabilityBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.smallrye.config.ConfigMapping;

/**
 * The path of {@link MetricsCapabilityBuildItem} must be the one that serves the metrics when they are on the
 * management interface.
 */
public class PrometheusReportedPathOnManagementInterfaceTest {
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .withConfigurationResource("test-logging.properties")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.micrometer.binder-enabled-default", "false")
            .overrideConfigKey("quarkus.micrometer.export.prometheus.enabled", "true")
            .overrideConfigKey("quarkus.micrometer.registry-enabled-default", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.management.enabled", "true")
            .overrideConfigKey("quarkus.management.root-path", "/management")
            .withApplicationRoot(jar -> jar.addClass(ReportedMetrics.class))
            .addBuildChainCustomizer(builder -> builder.addBuildStep(context -> context.produce(
                    new RunTimeConfigurationDefaultBuildItem("reported-metrics.path",
                            context.consume(MetricsCapabilityBuildItem.class).metricsEndpoint())))
                    .consumes(MetricsCapabilityBuildItem.class)
                    .produces(RunTimeConfigurationDefaultBuildItem.class)
                    .build());

    @Inject
    ReportedMetrics reportedMetrics;

    @Test
    void reportedPathServesMetrics() {
        assertThat(reportedMetrics.path()).isEqualTo("/management/metrics");

        RestAssured.given()
                .get("http://localhost:9001" + reportedMetrics.path())
                .then()
                .statusCode(200)
                .contentType(containsString("application/openmetrics-text"));
    }

    @ConfigMapping(prefix = "reported-metrics")
    public interface ReportedMetrics {
        String path();
    }
}
