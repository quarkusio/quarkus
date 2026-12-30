package io.quarkus.observability.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import io.quarkus.observability.test.utils.GrafanaClient;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;

/**
 * As {@link MetricsScrapingIT}, with the application listening on a random port.
 */
@QuarkusIntegrationTest
@TestProfile(RandomPortMetricsScrapingIT.RandomPort.class)
@DisabledOnOs(OS.WINDOWS)
public class RandomPortMetricsScrapingIT {

    DevServicesContext context;

    @Test
    void scrapesTheApplication() {
        assertThat(RestAssured.get("/api/poke?f=100").statusCode()).isEqualTo(200);

        String prometheusEndpoint = context.devServicesProperties().get("prometheus.endpoint");
        GrafanaClient client = new GrafanaClient(null, prometheusEndpoint, null, "admin", "admin");
        await().atMost(Duration.ofSeconds(61)).pollInterval(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(client.query("xvalue_X").data.result).isNotEmpty());
    }

    public static class RandomPort implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.http.test-port", "0");
        }
    }
}
