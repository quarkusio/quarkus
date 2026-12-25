package io.quarkus.websockets.next.test.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.test.utils.WSClient;
import io.vertx.core.Vertx;
import io.vertx.core.http.WebSocketConnectOptions;

/**
 * The traffic log applies the limit of the text payload and does not contain the credentials of the handshake request.
 */
public class ServerTrafficLoggerLimitsTest {

    private static final String CREDENTIALS = "c2VjcmV0LXVzZXI6c2VjcmV0LXBhc3N3b3Jk";
    private static final String SESSION = "session-of-the-user";
    private static final String PAYLOAD_START = "0123456789";
    private static final String PAYLOAD_END = "-end-of-the-payload";

    @RegisterExtension
    public static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addClasses(Echo.class, WSClient.class))
            .overrideRuntimeConfigKey("quarkus.websockets-next.server.traffic-logging.enabled", "true")
            .overrideRuntimeConfigKey("quarkus.websockets-next.server.traffic-logging.text-payload-limit", "10")
            .overrideRuntimeConfigKey("quarkus.log.category.\"io.quarkus.websockets.next.traffic\".level", "DEBUG")
            .setLogRecordPredicate(r -> r.getLoggerName().equals("io.quarkus.websockets.next.traffic"))
            .assertLogRecords(ServerTrafficLoggerLimitsTest::assertLogRecords);

    @Inject
    Vertx vertx;

    @TestHTTPResource("echo")
    URI echoUri;

    @Test
    public void testTrafficLogger() {
        try (WSClient client = new WSClient(vertx)) {
            client.connect(new WebSocketConnectOptions()
                    .addHeader("Authorization", "Basic " + CREDENTIALS)
                    .addHeader("Cookie", "session=" + SESSION)
                    .addHeader("X-Trace", "trace-value"), echoUri);
            client.sendAndAwait(PAYLOAD_START + "x".repeat(500) + PAYLOAD_END);
            client.waitForMessages(1);
            assertThat(client.getMessages().get(0).toString()).endsWith(PAYLOAD_END);
        }
    }

    private static void assertLogRecords(List<LogRecord> records) {
        List<String> received = parameters(records, "received text message");
        assertThat(received).hasSize(1);
        assertThat(received.get(0)).contains(PAYLOAD_START + "...").doesNotContain(PAYLOAD_END);
        List<String> sent = parameters(records, "sent text message");
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0)).contains(PAYLOAD_START + "...").doesNotContain(PAYLOAD_END);

        List<String> opened = parameters(records, "connection opened");
        assertThat(opened).hasSize(1);
        assertThat(opened.get(0))
                .contains("x-trace=trace-value")
                .contains("authorization=<hidden>")
                .contains("cookie=<hidden>")
                .doesNotContain(CREDENTIALS)
                .doesNotContain(SESSION);
    }

    private static List<String> parameters(List<LogRecord> records, String message) {
        return records.stream()
                .filter(r -> r.getMessage().contains(message))
                .map(r -> Arrays.toString(r.getParameters()))
                .toList();
    }

    @WebSocket(path = "/echo")
    public static class Echo {

        @OnTextMessage
        public String echo(String message) {
            return message;
        }
    }
}
