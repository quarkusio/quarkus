package io.quarkus.observability.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.observability.example.SimpleEndpoint;
import io.quarkus.test.QuarkusDevModeTest;
import io.restassured.RestAssured;

/**
 * The Dev Service is reused when the application restarts, and must follow the metrics endpoint.
 */
@Tag("devmode")
@DisabledOnOs(OS.WINDOWS)
public class MetricsScrapingDevModeTest {
    private static final String PROMETHEUS = "http://localhost:39091";

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(SimpleEndpoint.class)
                    .addAsResource(new StringAsset("""
                            quarkus.http.host=0.0.0.0
                            quarkus.otel.metrics.enabled=false
                            quarkus.observability.lgtm.timeout=PT3M
                            quarkus.observability.lgtm.scraping-interval=2
                            quarkus.observability.lgtm.prometheus-port=39091
                            quarkus.micrometer.export.prometheus.path=metrics
                            """), "application.properties"));

    @Test
    void followsTheMetricsEndpointAcrossRestarts() {
        awaitHealthyTarget("/q/metrics");
        String startTime = prometheusStartTime();

        test.modifyResourceFile("application.properties", s -> s.replace("path=metrics", "path=moved"));
        RestAssured.get("/api/poke?f=1").then().statusCode(200);

        awaitHealthyTarget("/q/moved");
        assertThat(prometheusStartTime()).as("the container is reused").isEqualTo(startTime);
    }

    private static void awaitHealthyTarget(String path) {
        await().atMost(Duration.ofSeconds(61)).pollInterval(Duration.ofSeconds(1)).ignoreExceptions()
                .untilAsserted(() -> {
                    var targets = RestAssured.get(PROMETHEUS + "/api/v1/targets?state=active").jsonPath();
                    assertThat(targets.getList("data.activeTargets.scrapeUrl", String.class))
                            .singleElement().asString().endsWith(":8080" + path);
                    assertThat(targets.getList("data.activeTargets.health", String.class)).containsExactly("up");
                });
    }

    private static String prometheusStartTime() {
        return RestAssured.get(PROMETHEUS + "/api/v1/status/runtimeinfo").jsonPath().getString("data.startTime");
    }
}
