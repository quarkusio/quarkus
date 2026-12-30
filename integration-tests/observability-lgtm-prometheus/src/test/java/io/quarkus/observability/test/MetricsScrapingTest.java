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
 * The port is only known once the application starts, after the Dev Service.
 */
@QuarkusTest
@TestProfile(MetricsScrapingTest.RandomPort.class)
@DisabledOnOs(OS.WINDOWS)
public class MetricsScrapingTest {

    @ConfigProperty(name = "prometheus.endpoint")
    String prometheusEndpoint;

    @Test
    void scrapesTheApplication() {
        assertThat(RestAssured.get("/api/poke?f=100").statusCode()).isEqualTo(200);

        GrafanaClient client = new GrafanaClient(null, prometheusEndpoint, null, "admin", "admin");
        await().atMost(Duration.ofSeconds(61)).pollInterval(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(client.query("xvalue_X").data.result).isNotEmpty());
    }

    public static class RandomPort implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.http.test-port", "0",
                    // the container cannot reach localhost on Linux
                    "quarkus.http.host", "0.0.0.0");
        }
    }
}
