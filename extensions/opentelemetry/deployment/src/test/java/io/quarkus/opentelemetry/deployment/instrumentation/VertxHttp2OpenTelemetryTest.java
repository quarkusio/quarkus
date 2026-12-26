package io.quarkus.opentelemetry.deployment.instrumentation;

import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.quarkus.opentelemetry.deployment.common.SemconvResolver.assertSemanticAttribute;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.time.Duration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.quarkus.opentelemetry.deployment.common.SemconvResolver;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporter;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporterProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.WebClientOptions;
import io.vertx.mutiny.core.Vertx;
import io.vertx.mutiny.ext.web.client.HttpResponse;
import io.vertx.mutiny.ext.web.client.WebClient;

class VertxHttp2OpenTelemetryTest {
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(TestRouter.class, SemconvResolver.class)
                    .addPackage(TestSpanExporter.class.getPackage())
                    .addAsResource(new StringAsset(TestSpanExporterProvider.class.getName()),
                            "META-INF/services/io.opentelemetry.sdk.autoconfigure.spi.traces.ConfigurableSpanExporterProvider"))
            .overrideConfigKey("quarkus.otel.traces.exporter", "test-span-exporter")
            .overrideConfigKey("quarkus.otel.bsp.schedule.delay", "50ms")
            .overrideConfigKey("quarkus.otel.metrics.enabled", "false")
            .overrideConfigKey("quarkus.otel.logs.enabled", "false")
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false");

    @Inject
    Vertx vertx;

    @Inject
    TestSpanExporter spanExporter;

    @TestHTTPResource
    URI uri;

    @AfterEach
    void reset() {
        spanExporter.reset();
    }

    @ParameterizedTest
    @CsvSource({ "HTTP_1_1, 200", "HTTP_1_1, 503", "HTTP_2, 200", "HTTP_2, 503" })
    void clientResponseEndsSpan(String protocol, int statusCode) {
        WebClient client = WebClient.create(vertx, new WebClientOptions()
                .setProtocolVersion(HttpVersion.valueOf(protocol))
                .setHttp2ClearTextUpgrade(true));
        try {
            HttpResponse<Buffer> response = client.get(uri.getPort(), uri.getHost(), "/hello")
                    .addQueryParam("status", Integer.toString(statusCode))
                    .send().await().atMost(Duration.ofSeconds(5));

            assertThat(response.statusCode()).isEqualTo(statusCode);
            assertThat(response.bodyAsString()).isEqualTo(protocol);
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(spanExporter.getPartialFinishedSpanItems())
                    .filteredOn(span -> span.getKind() == SpanKind.CLIENT)
                    .singleElement().satisfies(span -> {
                        assertThat(span.hasEnded()).isTrue();
                        assertSemanticAttribute(span, (long) statusCode, HTTP_RESPONSE_STATUS_CODE);
                        assertThat(span.getStatus().getStatusCode())
                                .isEqualTo(statusCode == 503 ? StatusCode.ERROR : StatusCode.UNSET);
                    }));
        } finally {
            client.close();
        }
    }

    @ApplicationScoped
    public static class TestRouter {
        void register(@Observes Router router) {
            router.get("/hello").handler(context -> context.response()
                    .setStatusCode(Integer.parseInt(context.request().getParam("status")))
                    .end(context.request().version().name()));
        }
    }
}
