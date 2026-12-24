package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.awaitility.Awaitility;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.Vertx;
import io.vertx.core.http.WebSocket;
import io.vertx.core.http.WebSocketClient;
import io.vertx.core.http.WebSocketConnectOptions;
import io.vertx.ext.web.Router;

public class WebSocketConnectionLimitsTest {

    private static final String APP_PROPS = """
            quarkus.http.limits.max-connections=2
            """;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addAsResource(new StringAsset(APP_PROPS), "application.properties")
                    .addClasses(Routes.class));

    @TestHTTPResource
    URL uri;

    @Inject
    Vertx vertx;

    @Test
    public void testWebSocketUpgradeReleasesConnectionLimitSlot() throws Exception {
        WebSocketClient client = vertx.createWebSocketClient();
        try {
            // Open and close more WebSockets than max-connections (2) to ensure upgrades release their slot.
            for (int i = 0; i < 4; i++) {
                WebSocket ws = awaitConnectAndEcho(client, "ping-" + i, "WebSocket connection " + (i + 1));
                close(ws);
            }

            // Fill both slots with concurrent WebSockets and verify a third connection is still rejected.
            WebSocket[] sockets = new WebSocket[2];
            try {
                for (int i = 0; i < sockets.length; i++) {
                    sockets[i] = awaitConnectAndEcho(client, "hold-" + i, "held WebSocket connection " + (i + 1));
                }

                byte[] data = new byte[1024];
                int res;
                try (Socket extra = new Socket(uri.getHost(), uri.getPort())) {
                    extra.setSoTimeout(5000);
                    extra.getOutputStream().write("GET /hello HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    res = extra.getInputStream().read(data);
                } catch (IOException expected) {
                    res = -1;
                }
                assertThat(res).as("third connection while max-connections=2 WebSockets are open").isNotPositive();
            } finally {
                for (WebSocket ws : sockets) {
                    if (ws != null) {
                        close(ws);
                    }
                }
            }

            Awaitility.await("HTTP request after closing WebSockets")
                    .atMost(5, TimeUnit.SECONDS)
                    .pollInterval(50, TimeUnit.MILLISECONDS)
                    .ignoreExceptionsInstanceOf(IOException.class)
                    .untilAsserted(() -> {
                        try (Socket socket = new Socket(uri.getHost(), uri.getPort())) {
                            socket.setSoTimeout(5000);
                            socket.getOutputStream().write("GET /hello HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                                    .getBytes(StandardCharsets.US_ASCII));
                            String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
                            assertThat(response).endsWith("hello");
                        }
                    });
        } finally {
            client.close().toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
        }
    }

    private WebSocket awaitConnectAndEcho(WebSocketClient client, String payload, String alias) {
        AtomicReference<WebSocket> holder = new AtomicReference<>();
        Awaitility.await(alias)
                .atMost(5, TimeUnit.SECONDS)
                .pollInterval(50, TimeUnit.MILLISECONDS)
                .ignoreExceptionsInstanceOf(ExecutionException.class)
                .untilAsserted(() -> holder.set(connectAndEcho(client, payload)));
        return holder.get();
    }

    private WebSocket connectAndEcho(WebSocketClient client, String payload) throws Exception {
        WebSocketConnectOptions options = new WebSocketConnectOptions()
                .setHost(uri.getHost())
                .setPort(uri.getPort())
                .setURI("/ws");
        WebSocket ws = client.connect(options).toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
        try {
            CompletableFuture<String> echo = new CompletableFuture<>();
            ws.textMessageHandler(echo::complete);
            ws.exceptionHandler(echo::completeExceptionally);
            ws.writeTextMessage(payload).toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertThat(echo.get(5, TimeUnit.SECONDS)).isEqualTo(payload);
            return ws;
        } catch (Exception e) {
            close(ws);
            throw e;
        }
    }

    private static void close(WebSocket ws) throws Exception {
        ws.close().toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    @ApplicationScoped
    static class Routes {
        public void register(@Observes Router router) {
            router.route("/hello").handler(rc -> rc.response().end("hello"));
            router.route("/ws").handler(rc -> rc.request().toWebSocket()
                    .onSuccess(ws -> ws.textMessageHandler(ws::writeTextMessage))
                    .onFailure(rc::fail));
        }
    }
}
