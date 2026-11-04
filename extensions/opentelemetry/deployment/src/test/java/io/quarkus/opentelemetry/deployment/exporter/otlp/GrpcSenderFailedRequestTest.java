package io.quarkus.opentelemetry.deployment.exporter.otlp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.opentelemetry.sdk.common.export.GrpcResponse;
import io.quarkus.opentelemetry.runtime.exporter.otlp.sender.VertxGrpcSender;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.Vertx;

/**
 * An export whose request cannot be executed must fail, and the warning must name the exported signal.
 */
public class GrpcSenderFailedRequestTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addClass(EmptyMessageWriter.class))
            // the exporters of the application would log the same warning, nothing listens on the default endpoint
            .overrideConfigKey("quarkus.otel.traces.enabled", "false")
            .overrideConfigKey("quarkus.otel.logs.enabled", "false")
            .overrideConfigKey("quarkus.otel.metrics.enabled", "false")
            .setLogRecordPredicate(record -> VertxGrpcSender.class.getName().equals(record.getLoggerName())
                    && record.getMessage().contains("The request could not be executed"))
            .assertLogRecords(logRecords -> assertThat(logRecords)
                    .allSatisfy(logRecord -> assertThat(logRecord.getLevel()).isEqualTo(Level.WARNING))
                    .extracting(LogRecord::getMessage)
                    .satisfiesExactlyInAnyOrder(
                            message -> assertThat(message).startsWith("Failed to export spans."),
                            message -> assertThat(message).startsWith("Failed to export metrics."),
                            message -> assertThat(message).startsWith("Failed to export logs.")));

    @Inject
    Vertx vertx;

    private VertxGrpcSender sender;

    @AfterEach
    void cleanup() {
        if (sender != null) {
            sender.shutdown();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { VertxGrpcSender.GRPC_TRACE_SERVICE_NAME, VertxGrpcSender.GRPC_METRIC_SERVICE_NAME,
            VertxGrpcSender.GRPC_LOG_SERVICE_NAME })
    void exportToUnreachableCollectorFails(String grpcServiceName) throws Exception {
        // Nothing listens on the port, so every attempt is refused
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        sender = new VertxGrpcSender(URI.create("http://localhost:" + port), grpcServiceName, false,
                Duration.ofSeconds(5), Map.of(), options -> {
                }, vertx);

        CompletableFuture<GrpcResponse> result = new CompletableFuture<>();
        sender.send(new EmptyMessageWriter(), result::complete, result::completeExceptionally);

        assertThatThrownBy(() -> result.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class);
    }
}
