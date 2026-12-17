package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.AddressResolver;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * A reference to a server that is not bound fails with a message that names the reference.
 */
class AddressResolverNotBoundTest {
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest().withEmptyApplication();

    @Test
    void serverIsNotBound() {
        // TLS and the management interface are not enabled
        for (String name : new String[] { HttpServer.VERTX_HTTPS, HttpServer.VERTX_MANAGEMENT }) {
            assertThatThrownBy(() -> AddressResolver.resolve("quarkus://" + name + "/hello"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("No address is available as '" + name + "'");
        }
    }

    @Test
    void serverIsBound() {
        assertThat(AddressResolver.resolve("quarkus://vertx-http/hello")).hasScheme("http").hasPath("/hello");
    }
}
