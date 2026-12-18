package io.quarkus.vertx.http.filters;

import static io.restassured.RestAssured.get;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.Matchers.is;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.LogRecord;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http2.Http2FrameTypes;
import io.quarkus.runtime.shutdown.ShutdownRecorder;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.core.runtime.VertxCoreRecorder;
import io.restassured.RestAssured;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClosedException;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.Router;

public class GracefulShutdownFilterTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(MyBean.class, GracefulShutdownFilterTest.class))
            .overrideConfigKey("quarkus.shutdown.timeout", "10")
            .overrideConfigKey("quarkus.vertx.event-loops-pool-size", "1")
            .setLogRecordPredicate(r -> r.getLoggerName().equals(VertxCoreRecorder.class.getName()) && r.getThrown() != null)
            .assertLogRecords(records -> Assertions.assertThat(records).extracting(LogRecord::getThrown).isEmpty());

    @Inject
    Vertx vertx;

    @Test
    public void test() throws URISyntaxException, IOException, InterruptedException, TimeoutException {
        get("/").then().statusCode(200)
                .header(HttpHeaders.CONNECTION.toString(), is(not((HttpHeaderValues.CLOSE.toString()))))
                .body(is("http/1.1"));

        ShutdownRecorder.runShutdown();

        testWithJdkHttpClientAndHttp2AfterShutdown();

        testWithVertxHttpClientAndHttp2GracefulShutdown();

        testWithRestAssuredAndHttp11AfterShutdown();

        testDisconnectBeforePingAck();
    }

    private void testDisconnectBeforePingAck() throws IOException {
        // Use a raw h2c client so the PING isn't automatically acknowledged.
        try (Socket client = new Socket("localhost", RestAssured.port)) {
            requestAndReadUntilPing(client);
        }

        // Both connections use the same event loop. Once the second PING times out and the
        // server closes this socket, the first timeout has also run. A shutdown on the
        // disconnected client would have logged an uncaught exception in VertxCoreRecorder.
        try (Socket silentClient = new Socket("localhost", RestAssured.port)) {
            requestAndReadUntilPing(silentClient);
            silentClient.setSoTimeout(40_000);
            silentClient.getInputStream().readAllBytes();
        }
    }

    private static void requestAndReadUntilPing(Socket client) throws IOException {
        client.setSoTimeout(5_000);
        DataOutputStream out = new DataOutputStream(client.getOutputStream());
        out.writeBytes("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n");
        writeFrame(out, Http2FrameTypes.SETTINGS, 0, 0, new byte[0]);
        // HPACK: :method GET, :scheme http, :path /, :authority localhost
        byte[] headers = HexFormat.of().parseHex("82868401096c6f63616c686f7374");
        writeFrame(out, Http2FrameTypes.HEADERS, 0x5 /* END_HEADERS | END_STREAM */, 1, headers);

        DataInputStream in = new DataInputStream(client.getInputStream());
        boolean receivedGoAway = false;
        while (true) {
            int length = (in.readUnsignedByte() << 16) | in.readUnsignedShort();
            int type = in.readUnsignedByte();
            int flags = in.readUnsignedByte();
            int streamId = in.readInt();
            in.skipNBytes(length);
            if (type == Http2FrameTypes.SETTINGS && flags == 0) {
                writeFrame(out, Http2FrameTypes.SETTINGS, 1 /* ACK */, 0, new byte[0]);
            } else if (type == Http2FrameTypes.GO_AWAY) {
                receivedGoAway = true;
            } else if (type == Http2FrameTypes.PING && flags == 0) {
                Assertions.assertThat(receivedGoAway).as("GOAWAY before PING").isTrue();
                Assertions.assertThat(streamId).isZero();
                Assertions.assertThat(length).isEqualTo(8);
                return;
            }
        }
    }

    private static void writeFrame(DataOutputStream out, int type, int flags, int streamId, byte[] payload) throws IOException {
        out.writeInt((payload.length << 8) | type);
        out.writeByte(flags);
        out.writeInt(streamId);
        out.write(payload);
        out.flush();
    }

    private void testWithRestAssuredAndHttp11AfterShutdown() {
        get("/").then().statusCode(200)
                .header(HttpHeaders.CONNECTION.toString(), is(HttpHeaderValues.CLOSE.toString()))
                .body(is("http/1.1"));
    }

    private void testWithVertxHttpClientAndHttp2GracefulShutdown() throws TimeoutException {
        HttpClient client = vertx.createHttpClient(new HttpClientOptions()
                .setProtocolVersion(HttpVersion.HTTP_2)
                .setDefaultHost("localhost")
                .setDefaultPort(RestAssured.port));

        // Per RFC 9113 §6.8, streams ≤ lastStreamId may complete during graceful shutdown.
        // The server may close the connection before the client consumes the response, which is fine.
        Future<String> response = client
                .request(HttpMethod.GET, "/")
                .compose(HttpClientRequest::send)
                .compose(resp -> {
                    Assertions.assertThat(resp.statusCode()).isEqualTo(200);
                    return resp.body().map(Buffer::toString);
                });

        try {
            String body = response.await(10, TimeUnit.SECONDS);
            Assertions.assertThat(body).isEqualTo("h2");
        } catch (HttpClosedException e) {
            // Fine: server closed the connection before the client consumed the response.
        }

        client.close().await(5, TimeUnit.SECONDS);
    }

    private void testWithJdkHttpClientAndHttp2AfterShutdown()
            throws URISyntaxException, IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(new URI(RestAssured.baseURI + ":" + RestAssured.port))
                .GET()
                .build();
        java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        Assertions.assertThat(response.headers().firstValue(HttpHeaders.CONNECTION.toString())).isEmpty();
        Assertions.assertThat(response.body()).isEqualTo("h2");
    }

    @ApplicationScoped
    public static class MyBean {

        public void register(@Observes Router router) {
            router
                    .get("/")
                    .handler(rc -> rc.response().end(rc.request().version().alpnName()));
        }

    }

}
