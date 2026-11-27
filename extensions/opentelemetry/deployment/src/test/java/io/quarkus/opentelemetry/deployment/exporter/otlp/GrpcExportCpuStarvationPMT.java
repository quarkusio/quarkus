package io.quarkus.opentelemetry.deployment.exporter.otlp;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.opentelemetry.api.metrics.Meter;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.QuarkusProdModeTest;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerResponse;

/**
 * The gRPC sender registers its response handlers after the request is sent. When the exporting thread is descheduled
 * for about one round trip in between, the response is fully processed before the handlers exist. Vert.x does not
 * replay the end of the stream to a handler set later, so that export never completes and the periodic metric reader
 * stops exporting until the application restarts.
 * <p>
 * The application runs in its own JVM, started with {@code -XX:ActiveProcessorCount=1}, and burns CPU on more threads
 * than the JVM has processors while it exports a metric every {@link #EXPORT_INTERVAL}. Under those conditions the
 * exporting thread is regularly descheduled. The collector runs in the test JVM, and the test requires that exports
 * keep arriving.
 * <p>
 * The stall was only reproduced on Linux, so the test is not run on other systems.
 */
@EnabledOnOs(value = OS.LINUX, disabledReason = "The stall could only be reproduced with the Linux scheduler")
public class GrpcExportCpuStarvationPMT {

    private static final String EXPORT_INTERVAL = "10ms";

    // The longest pause between two exports the test accepts, long compared to the export interval
    private static final Duration MAX_PAUSE = Duration.ofSeconds(3);

    private static final AtomicReference<Instant> lastExport = new AtomicReference<>();

    // Declared before the extension: the application is configured with the port of the collector
    private static final Vertx vertx = Vertx.vertx();
    private static final HttpServer collector = vertx.createHttpServer()
            .requestHandler(request -> request.endHandler(v -> {
                lastExport.set(Instant.now());
                grpcOk(request.response());
            }))
            .listen(0, "localhost").toCompletionStage().toCompletableFuture().join();

    @RegisterExtension
    static final QuarkusProdModeTest config = new QuarkusProdModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addClass(CpuBurner.class))
            .setApplicationName("grpc-export-cpu-starvation")
            .setApplicationVersion("0.1-SNAPSHOT")
            .setRun(true)
            // setJVMArgs replaces the default list, so the heap limit has to be repeated
            .setJVMArgs(List.of("-Xmx192m", "-XX:ActiveProcessorCount=1"))
            .overrideConfigKey("quarkus.http.port", "0")
            .overrideConfigKey("quarkus.otel.exporter.otlp.protocol", "grpc")
            .overrideConfigKey("quarkus.otel.exporter.otlp.endpoint", "http://localhost:" + collector.actualPort())
            .overrideConfigKey("quarkus.otel.metrics.enabled", "true")
            .overrideConfigKey("quarkus.otel.metric.export.interval", EXPORT_INTERVAL)
            // Only metrics are exported: the batch span processor gives up on a lost export after a timeout and keeps
            // going, so span exports would keep reaching the collector while the metric reader is stuck
            .overrideConfigKey("quarkus.otel.traces.enabled", "false")
            .overrideConfigKey("quarkus.otel.logs.enabled", "false");

    @AfterAll
    static void closeCollector() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, SECONDS);
    }

    @Test
    void exportsKeepArriving() {
        await().atMost(Duration.ofSeconds(10)).until(() -> lastExport.get() != null);

        // A stuck export never completes, so the pause then only grows and this cannot hold for 20 s in a row
        await().during(Duration.ofSeconds(20)).atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> assertThat(Duration.between(lastExport.get(), Instant.now()))
                        .as("time since the last export reached the collector")
                        .isLessThan(MAX_PAUSE));
    }

    private static void grpcOk(HttpServerResponse response) {
        response.putHeader("content-type", "application/grpc");
        // one empty message: no compression flag, zero length
        response.write(Buffer.buffer(new byte[5]));
        response.putTrailer("grpc-status", "0");
        response.end();
    }

    @ApplicationScoped
    public static class CpuBurner {

        void onStart(@Observes StartupEvent event, Meter meter) {
            // an instrument that reports a value, so every export carries data
            meter.gaugeBuilder("cpu.starvation.gauge").buildWithCallback(measurement -> measurement.record(1));
            for (int i = 0; i < 6; i++) {
                Thread burner = new Thread(() -> {
                    long sink = 0;
                    while (true) {
                        sink += System.nanoTime();
                    }
                }, "cpu-burner-" + i);
                burner.setDaemon(true);
                burner.start();
            }
        }
    }
}
