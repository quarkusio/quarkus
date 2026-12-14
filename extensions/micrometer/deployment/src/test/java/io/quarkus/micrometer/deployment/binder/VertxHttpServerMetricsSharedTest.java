package io.quarkus.micrometer.deployment.binder;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.restassured.RestAssured;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerConfig;
import io.vertx.core.internal.VertxInternal;
import io.vertx.core.spi.metrics.HttpServerMetrics;
import io.vertx.core.spi.metrics.VertxMetrics;
import io.vertx.mutiny.ext.web.Router;

/**
 * Verify that the event loops an HTTP server is deployed on share the same HTTP server metrics.
 * Vert.x asks for the metrics of an HTTP server once per event loop: creating them each time registered the same
 * gauges again and again, and Micrometer warned that the gauge was already registered.
 */
public class VertxHttpServerMetricsSharedTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withConfigurationResource("test-logging.properties")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.enabled", "true")
            .overrideConfigKey("quarkus.http.io-threads", "4")
            .withApplicationRoot(jar -> jar.addClasses(App.class));

    @Inject
    MeterRegistry registry;

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

    @Test
    void testSameMetricsForSamePortAndScheme() {
        VertxMetrics metrics = ((VertxInternal) vertx).metrics();

        HttpServerMetrics<?, ?> first = metrics.createHttpServerMetrics(serverConfig(url.getPort()), null, null);
        HttpServerMetrics<?, ?> second = metrics.createHttpServerMetrics(serverConfig(url.getPort()), null, null);
        HttpServerMetrics<?, ?> otherPort = metrics.createHttpServerMetrics(serverConfig(url.getPort() + 1), null, null);

        assertThat(first).isNotNull().isSameAs(second);
        assertThat(otherPort).isNotNull().isNotSameAs(first);
    }

    @Test
    void testActiveRequestsGauge() {
        assertThat(RestAssured.get("/hello").statusCode()).isEqualTo(200);

        Gauge gauge = registry.find("http.server.active.requests")
                .tag("server.port", String.valueOf(url.getPort())).gauge();
        assertThat(gauge).isNotNull();
        assertThat(gauge.value()).isZero();
    }

    private static HttpServerConfig serverConfig(int port) {
        HttpServerConfig serverConfig = new HttpServerConfig();
        serverConfig.setPort(port);
        return serverConfig;
    }

    @ApplicationScoped
    public static class App {

        public void start(@Observes StartupEvent ev, Router router) {
            router.get("/hello").handler(rc -> rc.endAndForget("ok"));
        }

    }

}
