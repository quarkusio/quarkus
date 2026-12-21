package io.quarkus.observability.testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.Test;

import io.smallrye.config.Config;
import io.smallrye.config.SmallRyeConfigBuilder;

class LgtmContainerMetricsPathTest {

    @Test
    void defaults() {
        assertEquals("/q/metrics", path(Map.of(), false));
    }

    @Test
    void httpRootPathPrefixesTheRelativeNonApplicationRoot() {
        assertEquals("/api/q/metrics", path(Map.of("quarkus.http.root-path", "/api"), false));
    }

    @Test
    void absoluteNonApplicationRootIgnoresTheHttpRootPath() {
        assertEquals("/admin/metrics", path(Map.of(
                "quarkus.http.root-path", "/api",
                "quarkus.http.non-application-root-path", "/admin"), false));
    }

    @Test
    void relativeNonApplicationRoot() {
        assertEquals("/api/internal/metrics", path(Map.of(
                "quarkus.http.root-path", "/api/",
                "quarkus.http.non-application-root-path", "internal"), false));
    }

    @Test
    void relativePrometheusPath() {
        assertEquals("/q/prom/data", path(Map.of("quarkus.micrometer.export.prometheus.path", "prom/data"), false));
    }

    @Test
    void absolutePrometheusPathIsServedFromTheServerRoot() {
        assertEquals("/metrics", path(Map.of(
                "quarkus.http.root-path", "/api",
                "quarkus.micrometer.export.prometheus.path", "/metrics"), false));
    }

    @Test
    void managementInterfaceUsesItsOwnRootPath() {
        assertEquals("/q/metrics", path(Map.of("quarkus.http.root-path", "/api"), true));
        assertEquals("/mgmt/metrics", path(Map.of("quarkus.management.root-path", "mgmt"), true));
        assertEquals("/metrics", path(Map.of("quarkus.micrometer.export.prometheus.path", "/metrics"), true));
    }

    private static String path(Map<String, String> properties, boolean management) {
        Config config = new SmallRyeConfigBuilder().withDefaultValues(properties).build();
        return LgtmContainer.metricsPath(config, management);
    }
}
