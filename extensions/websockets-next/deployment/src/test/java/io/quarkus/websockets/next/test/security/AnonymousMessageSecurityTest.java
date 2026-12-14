package io.quarkus.websockets.next.test.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.UnauthorizedException;
import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.websockets.next.OnError;
import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.test.utils.WSClient;
import io.vertx.core.Vertx;

/**
 * The HTTP upgrade is not secured, only the message callback is. An anonymous client can open the connection,
 * but its messages must not be processed.
 */
public class AnonymousMessageSecurityTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Endpoint.class, WSClient.class, TestIdentityProvider.class, TestIdentityController.class));

    @Inject
    Vertx vertx;

    @TestHTTPResource("end")
    URI endUri;

    @Test
    public void testAnonymousMessageIsDenied() {
        try (WSClient client = new WSClient(vertx)) {
            client.connect(endUri);
            client.waitForMessages(1);
            assertThat(client.getMessages().get(0).toString()).isEqualTo("ready");
            client.sendAndAwait("hello");
            client.waitForMessages(2);
            assertThat(client.getMessages().get(1).toString()).isEqualTo("unauthorized");
        }
    }

    @WebSocket(path = "/end")
    public static class Endpoint {

        @OnOpen
        String open() {
            return "ready";
        }

        @RolesAllowed("admin")
        @OnTextMessage
        String echo(String message) {
            return message;
        }

        @OnError
        String error(UnauthorizedException t) {
            return "unauthorized";
        }

    }

}
