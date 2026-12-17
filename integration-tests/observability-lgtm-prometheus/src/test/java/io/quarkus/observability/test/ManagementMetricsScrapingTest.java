package io.quarkus.observability.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import io.quarkus.observability.test.utils.GrafanaClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;

/**
 * The metrics are on the management interface, and not on the main HTTP server.
 */
@QuarkusTest
@TestProfile(ManagementMetricsScrapingTest.Management.class)
@DisabledOnOs(OS.WINDOWS)
public class ManagementMetricsScrapingTest {

    @ConfigProperty(name = "prometheus.endpoint")
    String prometheusEndpoint;

    @Test
    void scrapesTheManagementInterface() {
        assertThat(RestAssured.get("/api/poke?f=100").statusCode()).isEqualTo(200);

        GrafanaClient client = new GrafanaClient(null, prometheusEndpoint, null, "admin", "admin");
        await().atMost(Duration.ofSeconds(61)).pollInterval(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(client.query("xvalue_X").data.result).isNotEmpty());
    }

    public static class Management implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.management.enabled", "true",
                    "quarkus.management.test-port", "0",
                    "quarkus.management.root-path", "/management",
                    "quarkus.micrometer.export.prometheus.path", "custom-metrics",
                    // the container cannot reach localhost on Linux
                    "quarkus.management.host", "0.0.0.0");
        }
    }
}
