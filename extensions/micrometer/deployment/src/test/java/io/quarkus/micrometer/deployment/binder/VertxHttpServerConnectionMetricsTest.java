package io.quarkus.micrometer.deployment.binder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URL;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.LongTaskTimer;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.restassured.RestAssured;
import io.vertx.core.Vertx;
import io.vertx.mutiny.ext.web.Router;

/**
 * Verify that the HTTP server connection meters follow the connections of the HTTP server.
 * With Vert.x 5 the connection events are no longer sent to the HTTP server metrics, but to the TCP server metrics
 * created for the {@code http} protocol, so these meters stayed at 0.
 */
public class VertxHttpServerConnectionMetricsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withConfigurationResource("test-logging.properties")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.enabled", "true")
            // Close the connection after 1s of inactivity, otherwise it stays open for 30min
            .overrideConfigKey("quarkus.http.idle-timeout", "1s")
            .withApplicationRoot(jar -> jar.addClasses(App.class));

    @Inject
    MeterRegistry registry;

    @TestHTTPResource
    URL url;

    @Test
    void testConnectionMetrics() throws Exception {
        CompletableFuture<Integer> response = CompletableFuture
                .supplyAsync(() -> RestAssured.given().body("hello").post("/slow").statusCode());

        // The request is in flight: its connection is open
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(connections().activeTasks()).isEqualTo(1);
            assertThat(activeConnections().value()).isEqualTo(1);
        });

        assertThat(response.get(10, TimeUnit.SECONDS)).isEqualTo(200);

        // The connection is closed after the idle timeout; Vert.x counts the bytes of the request and response bodies
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(connections().activeTasks()).isZero();
            assertThat(activeConnections().value()).isZero();
        });
        assertThat(bytesRead().totalAmount()).isPositive();
        assertThat(bytesWritten().totalAmount()).isPositive();
    }

    private String port() {
        return String.valueOf(url.getPort());
    }

    private Gauge activeConnections() {
        Gauge gauge = registry.find("http.server.active.connections").tag("server.port", port()).gauge();
        assertThat(gauge).isNotNull();
        return gauge;
    }

    private LongTaskTimer connections() {
        LongTaskTimer timer = registry.find("http.server.connections").tag("server.port", port()).longTaskTimer();
        assertThat(timer).isNotNull();
        return timer;
    }

    private DistributionSummary bytesRead() {
        DistributionSummary summary = registry.find("http.server.bytes.read").tag("server.port", port()).summary();
        assertThat(summary).isNotNull();
        return summary;
    }

    private DistributionSummary bytesWritten() {
        DistributionSummary summary = registry.find("http.server.bytes.written").tag("server.port", port()).summary();
        assertThat(summary).isNotNull();
        return summary;
    }

    @ApplicationScoped
    public static class App {

        public void start(@Observes StartupEvent ev, Router router, Vertx vertx) {
            router.post("/slow").handler(rc -> {
                // Keep the request in flight for a while
                vertx.setTimer(1000, l -> rc.endAndForget("ok"));
            });
        }

    }

}
