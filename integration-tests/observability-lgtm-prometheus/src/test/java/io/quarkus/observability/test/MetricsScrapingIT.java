package io.quarkus.observability.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import io.quarkus.observability.test.utils.GrafanaClient;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.RestAssured;

/**
 * The application runs in its own process, so it cannot tell the Dev Service where its metrics endpoint is,
 * which is scraped at the default test port instead.
 */
@QuarkusIntegrationTest
@DisabledOnOs(OS.WINDOWS)
public class MetricsScrapingIT {

    DevServicesContext context;

    @Test
    void scrapesTheApplication() {
        assertThat(RestAssured.get("/api/poke?f=100").statusCode()).isEqualTo(200);

        String prometheusEndpoint = context.devServicesProperties().get("prometheus.endpoint");
        GrafanaClient client = new GrafanaClient(null, prometheusEndpoint, null, "admin", "admin");
        await().atMost(Duration.ofSeconds(61)).pollInterval(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(client.query("xvalue_X").data.result).isNotEmpty());
    }
}
