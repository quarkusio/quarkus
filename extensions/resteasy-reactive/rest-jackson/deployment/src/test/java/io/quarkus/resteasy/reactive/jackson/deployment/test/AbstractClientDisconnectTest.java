package io.quarkus.resteasy.reactive.jackson.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;

import org.jboss.logmanager.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.test.InMemoryLogHandler;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.vertx.http.runtime.QuarkusErrorHandler;
import io.restassured.RestAssured;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.net.NetClient;
import io.vertx.core.net.NetSocket;

/**
 * A client that closes the connection while the response is written must only be logged at DEBUG.
 */
public abstract class AbstractClientDisconnectTest {

    private static final Logger ERROR_HANDLER_LOGGER = Logger.getLogger(QuarkusErrorHandler.class.getName());

    private static volatile CountDownLatch writeStarted;

    private InMemoryLogHandler logHandler;

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

    @BeforeEach
    void setUp() {
        writeStarted = new CountDownLatch(1);
        logHandler = new InMemoryLogHandler(record -> true);
        ERROR_HANDLER_LOGGER.addHandler(logHandler);
    }

    @AfterEach
    void tearDown() {
        ERROR_HANDLER_LOGGER.removeHandler(logHandler);
    }

    @Test
    void smallResponse() throws Exception {
        disconnectWhileWriting("/disconnect/small");
        assertDisconnectLoggedAtDebug();
    }

    // does not fit into the buffer of Jackson, so the write fails while the value is still being serialized
    @Test
    void largeResponse() throws Exception {
        disconnectWhileWriting("/disconnect/large");
        assertDisconnectLoggedAtDebug();
    }

    @Test
    void ioExceptionFromGetter() {
        RestAssured.get("/disconnect/failing-getter")
                .then()
                .statusCode(500);

        LogRecord record = awaitLogRecord();
        assertThat(record.getLevel()).isEqualTo(Level.ERROR);
        assertThat(record.getThrown()).hasRootCauseMessage("Thrown by the getter");
    }

    protected void disconnectWhileWriting(String path) throws Exception {
        NetClient client = vertx.createNetClient();
        try {
            NetSocket socket = get(client.connect(url.getPort(), url.getHost()));
            get(socket.write("GET " + path + " HTTP/1.1\r\nHost: " + url.getHost() + ":" + url.getPort() + "\r\n\r\n"));
            assertThat(writeStarted.await(10, TimeUnit.SECONDS)).isTrue();
            get(socket.close());
        } finally {
            get(client.close());
        }
    }

    protected void assertDisconnectLoggedAtDebug() {
        LogRecord record = awaitLogRecord();
        assertThat(record.getThrown()).isInstanceOf(IOException.class);
        assertThat(record.getLevel()).isEqualTo(Level.DEBUG);
    }

    private LogRecord awaitLogRecord() {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(logHandler.getRecords()).hasSize(1));
        return logHandler.getRecords().get(0);
    }

    private static <T> T get(Future<T> future) throws Exception {
        return future.toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @Path("disconnect")
    public static class Resource {

        @GET
        @Path("small")
        public Payload small(@Context HttpServerResponse response) {
            return new Payload(response, 1);
        }

        @GET
        @Path("large")
        public Payload large(@Context HttpServerResponse response) {
            return new Payload(response, 10_000);
        }

        @GET
        @Path("failing-getter")
        public FailingPayload failingGetter() {
            return new FailingPayload();
        }
    }

    /**
     * Waits for the client to disconnect once Jackson has started to write the response.
     */
    public static class Payload {

        private final HttpServerResponse response;
        private final int size;

        public Payload(HttpServerResponse response, int size) {
            this.response = response;
            this.size = size;
        }

        public List<String> getValues() {
            writeStarted.countDown();
            await().atMost(10, TimeUnit.SECONDS).until(response::closed);
            return Collections.nCopies(size, "value");
        }
    }

    public static class FailingPayload {

        public String getValue() throws IOException {
            throw new IOException("Thrown by the getter");
        }
    }
}
