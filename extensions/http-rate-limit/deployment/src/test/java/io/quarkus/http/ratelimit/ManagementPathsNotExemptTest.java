package io.quarkus.http.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.util.List;
import java.util.Map;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.Vertx;
import io.vertx.core.http.PoolOptions;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.client.WebClientOptions;

/**
 * The health probes and the metrics endpoint are served by the management interface, so the application endpoints with the
 * same paths in the main HTTP server must be rate limited.
 */
public class ManagementPathsNotExemptTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = TestHttp.ipRule(new QuarkusExtensionTest(), "all", "/*", 1, "1m")
            .withApplicationRoot(jar -> jar.addClasses(TestHttp.class, TestHttp.Resource.class,
                    TestRateLimitClock.class, RouterInit.class))
            .overrideConfigKey("quarkus.management.enabled", "true")
            .overrideConfigKey("quarkus.management.root-path", "/")
            .setForcedDependencies(List.of(
                    Dependency.of("io.quarkus", "quarkus-smallrye-health-deployment", Version.getVersion()),
                    Dependency.of("io.quarkus", "quarkus-micrometer-registry-prometheus-deployment",
                            Version.getVersion())));

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

    @ParameterizedTest
    @ValueSource(strings = { "/metrics", "/health/live", "/health/ready", "/health/started" })
    void applicationEndpointIsLimited(String path) {
        WebClient client = WebClient.create(vertx, new WebClientOptions(), new PoolOptions().setHttp1MaxSize(1));
        try {
            // Uses the only permit
            TestHttp.get(vertx, client, url, "/answer", Map.of());
            assertThat(TestHttp.get(vertx, client, url, path, Map.of()).statusCode()).isEqualTo(429);
        } finally {
            client.close();
        }
    }

    @Singleton
    public static class RouterInit {
        public void init(@Observes Router router) {
            router.route("/metrics").handler(ctx -> ctx.response().end());
            router.route("/health/*").handler(ctx -> ctx.response().end());
        }
    }
}
