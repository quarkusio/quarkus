package io.quarkus.websockets.next.test.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.WebSocketClient;
import io.quarkus.websockets.next.WebSocketClientConnection;
import io.quarkus.websockets.next.WebSocketConnector;

public class ClientConnectionInjectionTest {

    @RegisterExtension
    public static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(root -> {
                root.addClasses(ServerEndpoint.class, ClientEndpoint.class);
            });

    @Inject
    WebSocketConnector<ClientEndpoint> connector;

    @TestHTTPResource("/")
    URI uri;

    @Test
    void testInjectedClientConnection() throws InterruptedException {
        WebSocketClientConnection connection = connector
                .baseUri(uri)
                .connectAndAwait();
        try {
            connection.sendTextAndAwait("Hi!");
            assertThat(ClientEndpoint.MESSAGE_LATCH.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(ClientEndpoint.CONNECTION_IDS).containsExactly(connection.id());
        } finally {
            connection.closeAndAwait();
        }
    }

    @WebSocket(path = "/echo")
    public static class ServerEndpoint {

        @OnTextMessage
        String echo(String message) {
            return message;
        }

    }

    @WebSocketClient(path = "/echo")
    public static class ClientEndpoint {

        static final CountDownLatch MESSAGE_LATCH = new CountDownLatch(1);

        static final List<String> CONNECTION_IDS = new CopyOnWriteArrayList<>();

        @Inject
        WebSocketClientConnection connection;

        @OnTextMessage
        void onMessage(String message) {
            CONNECTION_IDS.add(connection.id());
            MESSAGE_LATCH.countDown();
        }

    }

}
