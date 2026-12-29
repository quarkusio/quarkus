package io.quarkus.vertx.http.runtime.cors;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.net.UnixDomainSocketAddress;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.runtime.ValueRegistryImpl;
import io.quarkus.value.registry.ValueRegistry;
import io.quarkus.vertx.http.HttpServer;

class ManagementOriginTest {

    private final ValueRegistry valueRegistry = ValueRegistryImpl.builder().build();
    private final ManagementOrigin managementOrigin = new ManagementOrigin();

    ManagementOriginTest() {
        valueRegistry.registerInfo(HttpServer.HTTP_SERVER, HttpServer.INFO);
    }

    @ParameterizedTest
    @CsvSource({
            "localhost, http://localhost:9000",
            "0.0.0.0, http://localhost:9000",
            "127.0.0.1, http://127.0.0.1:9000",
            "::, http://localhost:9000",
            "::1, http://[::1]:9000" })
    void originOfHost(String host, String origin) {
        assertThat(managementOrigin.get()).isEmpty();
        valueRegistry.register(HttpServer.MANAGEMENT_SOCKET, new InetSocketAddress(host, 9000));
        managementOrigin.resolve(valueRegistry.get(HttpServer.HTTP_SERVER));
        assertThat(managementOrigin.get()).contains(origin);
    }

    @Test
    void noOriginForDomainSocket() {
        valueRegistry.register(HttpServer.MANAGEMENT_DOMAIN_SOCKET, UnixDomainSocketAddress.of("/tmp/management.sock"));
        managementOrigin.resolve(valueRegistry.get(HttpServer.HTTP_SERVER));
        assertThat(managementOrigin.get()).isEmpty();
    }
}
