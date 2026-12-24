package io.quarkus.observability.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnixDomainSocketAddress;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.runtime.Address;

class MetricsEndpointResolverTest {
    private static final String MAIN = "quarkus://vertx-http/q/metrics";
    private static final String MANAGEMENT = "quarkus://vertx-management/metrics";

    private static final Address HTTP = Address.of("http", socket(8081));
    private static final Address HTTPS = Address.of("https", socket(8444));

    @Test
    void mainServer() {
        assertEndpoint(Map.of("vertx-http", HTTP, "vertx-https", HTTPS), MAIN, "http", 8081, "/q/metrics");
    }

    @Test
    void mainServerWithoutInsecurePort() {
        assertThat(MetricsEndpointResolver.resolve(Map.of("vertx-https", HTTPS), MAIN)).isEmpty();
    }

    @Test
    void managementInterface() {
        Address management = Address.of("https", socket(9001));
        assertEndpoint(Map.of("vertx-http", HTTP, "vertx-management", management), MANAGEMENT, "https", 9001, "/metrics");
    }

    @Test
    void notListeningOnAPort() {
        Address domainSocket = Address.of("http", UnixDomainSocketAddress.of("/tmp/quarkus.sock"));
        assertThat(MetricsEndpointResolver.resolve(Map.of("vertx-http", domainSocket), MAIN)).isEmpty();
        assertThat(MetricsEndpointResolver.resolve(Map.of(), MAIN)).isEmpty();
        assertThat(MetricsEndpointResolver.resolve(Map.of("vertx-http", HTTP), MANAGEMENT)).isEmpty();
    }

    private static void assertEndpoint(Map<String, Address> addresses, String reference, String scheme, int port,
            String path) {
        URI endpoint = URI.create(MetricsEndpointResolver.resolve(addresses, reference));
        assertThat(endpoint.getScheme()).isEqualTo(scheme);
        assertThat(endpoint.getPort()).isEqualTo(port);
        assertThat(endpoint.getPath()).isEqualTo(path);
    }

    private static InetSocketAddress socket(int port) {
        return new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
    }
}
