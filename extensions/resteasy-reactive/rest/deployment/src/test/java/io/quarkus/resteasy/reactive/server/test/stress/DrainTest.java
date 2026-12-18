package io.quarkus.resteasy.reactive.server.test.stress;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;
import jakarta.ws.rs.ext.Provider;

import org.assertj.core.api.Assertions;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpConnection;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.http.StreamResetException;

public class DrainTest {

    private static final long RUN_TIMEOUT = System.getenv("CI") != null ? 120 : 60;

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(MyEndpoint.class, BytesData.class, Data.class, DataBodyWriter.class)
                    .addAsResource("server-keystore.jks"))
            .overrideConfigKey("quarkus.http.ssl.certificate.key-store-file", "server-keystore.jks")
            .overrideConfigKey("quarkus.http.ssl.certificate.key-store-password", "secret");

    @Test
    void testAsyncHttp1() throws Exception {
        assertTimeoutPreemptively(Duration.ofSeconds(RUN_TIMEOUT), () -> {
            runTest("/test/bytesAsync", createHttp1Options());
        });
    }

    @Test
    void testSyncHttp1() throws Exception {
        assertTimeoutPreemptively(Duration.ofSeconds(RUN_TIMEOUT), () -> {
            runTest("/test/bytesSync", createHttp1Options());
        });
    }

    @Test
    void testAsyncHttp2() throws Exception {
        assertTimeoutPreemptively(Duration.ofSeconds(RUN_TIMEOUT), () -> {
            runTest("/test/bytesAsync", createHttp2Options());
        });
    }

    @Test
    void testSyncHttp2() throws Exception {
        assertTimeoutPreemptively(Duration.ofSeconds(RUN_TIMEOUT), () -> {
            runTest("/test/bytesSync", createHttp2Options());
        });
    }

    private void runTest(String path, HttpClientOptions options) throws Exception {
        int num = 10_000;
        Vertx vertx = Vertx.vertx();
        Diagnostics diagnostics = new Diagnostics();
        HttpClient client = vertx.httpClientBuilder()
                .with(options)
                .with(new PoolOptions().setHttp1MaxSize(64))
                .withConnectHandler(diagnostics::connected)
                .build();
        try {
            CountDownLatch latch = new CountDownLatch(num);
            AtomicLong sum = new AtomicLong();
            AtomicReference<Throwable> failure = new AtomicReference<>();

            for (int i = 0; i < num; i++) {
                int id = i;
                diagnostics.requestStarted(id);
                client.request(HttpMethod.GET, path)
                        .compose(HttpClientRequest::send)
                        .compose(resp -> {
                            Promise<Long> promise = Promise.promise();
                            AtomicLong bodyLength = new AtomicLong();
                            resp.handler(buffer -> bodyLength.addAndGet(buffer.length()));
                            resp.endHandler(v -> promise.complete(bodyLength.get()));
                            resp.exceptionHandler(promise::fail);
                            return promise.future();
                        })
                        .onSuccess(length -> {
                            diagnostics.requestSucceeded();
                            sum.addAndGet(length);
                            latch.countDown();
                        })
                        .onFailure(err -> {
                            diagnostics.requestFailed(id, err);
                            if (!failure.compareAndSet(null, err)) {
                                failure.get().addSuppressed(err);
                            }
                            latch.countDown();
                        });
            }

            boolean completed = latch.await(RUN_TIMEOUT, TimeUnit.SECONDS);
            if (!completed || failure.get() != null) {
                // The events are printed first, so that they are available even if the assertions below are not enough
                // to understand the failure.
                System.err.println(diagnostics.report());
            }
            Assertions.assertThat(completed).isTrue();
            if (failure.get() != null) {
                Assertions.fail("Request failed", failure.get());
            }
            Assertions.assertThat(sum.get()).isEqualTo(1_000_000_000L);
        } finally {
            client.shutdown().await();
            vertx.close().await();
        }
    }

    /**
     * Records what happens on the client side, to be able to tell in which order things fail and why when a request
     * fails. Nothing is printed when the test passes.
     * <p>
     * The first failures are what matters: they show how many requests were in flight, what the server announced as
     * {@code SETTINGS_MAX_CONCURRENT_STREAMS} at that time, and whether the connection had received a GOAWAY or was
     * closed before.
     */
    private static class Diagnostics {

        private static final int MAX_EVENTS = 200;

        private final long start = System.nanoTime();
        private final Queue<String> events = new ConcurrentLinkedQueue<>();
        private final AtomicInteger eventCount = new AtomicInteger();
        private final AtomicInteger started = new AtomicInteger();
        private final AtomicInteger succeeded = new AtomicInteger();
        private final AtomicInteger failed = new AtomicInteger();
        private final AtomicInteger peakPending = new AtomicInteger();
        private volatile HttpConnection lastConnection;

        void connected(HttpConnection connection) {
            lastConnection = connection;
            record("connection opened: " + connection.remoteAddress() + ", remote settings at connect: "
                    + connection.remoteSettings());
            connection.remoteSettingsHandler(settings -> record("remote settings received (started=" + started.get()
                    + ", pending=" + pending() + "): " + settings));
            connection.goAwayHandler(goAway -> record("GOAWAY received (errorCode=" + goAway.getErrorCode()
                    + ", lastStreamId=" + goAway.getLastStreamId() + ", pending=" + pending() + ")"));
            connection.shutdownHandler(v -> record("connection shutdown (pending=" + pending() + ")"));
            connection.exceptionHandler(t -> record("connection exception (pending=" + pending() + "): " + t));
            connection.closeHandler(v -> record("connection closed (pending=" + pending() + ")"));
        }

        void requestStarted(int id) {
            started.incrementAndGet();
            peakPending.accumulateAndGet(pending(), Math::max);
        }

        void requestSucceeded() {
            succeeded.incrementAndGet();
        }

        void requestFailed(int id, Throwable t) {
            int count = failed.incrementAndGet();
            if (count <= 20) {
                String code = t instanceof StreamResetException reset ? " (RST_STREAM code " + reset.getCode() + ")" : "";
                record("request #" + id + " failed" + code + " [started=" + started.get() + ", succeeded=" + succeeded.get()
                        + ", failed=" + count + ", pending=" + pending() + "]: " + t);
            }
        }

        private int pending() {
            // Not exact, as the counters are not read atomically, but good enough to see the order of magnitude.
            return started.get() - succeeded.get() - failed.get();
        }

        private void record(String message) {
            if (eventCount.incrementAndGet() <= MAX_EVENTS) {
                events.add(String.format("[+%6d ms] [%s] %s", (System.nanoTime() - start) / 1_000_000,
                        Thread.currentThread().getName(), message));
            }
        }

        String report() {
            StringBuilder sb = new StringBuilder("DrainTest diagnostics: started=").append(started.get())
                    .append(", succeeded=").append(succeeded.get())
                    .append(", failed=").append(failed.get())
                    .append(", peak pending requests when sending=").append(peakPending.get());
            HttpConnection connection = lastConnection;
            if (connection != null) {
                sb.append(", last connection remote settings=").append(connection.remoteSettings());
            }
            sb.append(System.lineSeparator());
            events.forEach(e -> sb.append("  ").append(e).append(System.lineSeparator()));
            if (eventCount.get() > MAX_EVENTS) {
                sb.append("  ... ").append(eventCount.get() - MAX_EVENTS).append(" more events not recorded");
            }
            return sb.toString();
        }
    }

    private static HttpClientOptions createHttp1Options() {
        return new HttpClientOptions()
                .setDefaultHost("localhost")
                .setDefaultPort(8444)
                .setSsl(true)
                .setTrustAll(true);
    }

    private static HttpClientOptions createHttp2Options() {
        return new HttpClientOptions()
                .setDefaultHost("localhost")
                .setDefaultPort(8444)
                .setSsl(true)
                .setTrustAll(true)
                .setUseAlpn(true)
                .setProtocolVersion(HttpVersion.HTTP_2);
    }

    public interface Data {

        byte[] bytes();

    }

    public record BytesData(byte[] bytes) implements Data {

    }

    private static final Data DATA = new BytesData(new byte[100_000]);

    @Path("/test")
    public static class MyEndpoint {
        @GET
        @Path("bytesAsync")
        @Produces({ "application/json", "application/cbor" }) // Not really what is produced...
        public Uni<Data> getBytesAsync() {
            return Uni.createFrom().item(DATA);
        }

        @GET
        @Path("bytesSync")
        @Produces({ "application/json", "application/cbor" }) // Not really what is produced...
        public Data getBytesSync() {
            return DATA;
        }
    }

    @Provider
    @ApplicationScoped
    @Produces({ "application/json", "application/cbor" })
    public static class DataBodyWriter implements MessageBodyWriter<Data> {

        @Override
        public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
            return Data.class.isAssignableFrom(type);
        }

        @Override
        public void writeTo(Data data, Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType,
                MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream)
                throws IOException, WebApplicationException {
            entityStream.write(data.bytes());
        }

    }

}
