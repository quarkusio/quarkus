package io.quarkus.test.opentelemetry;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.AggregationTemporality;
import io.opentelemetry.sdk.metrics.data.LongPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.metrics.data.SumData;
import io.opentelemetry.sdk.metrics.data.SummaryData;
import io.opentelemetry.sdk.metrics.export.PeriodicMetricReader;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.opentelemetry.sdk.testing.metrics.TestMetricData;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;

/**
 * Runs the route and the client against each other, over HTTP.
 */
class MetricExporterClientTest {

    private static final AttributeKey<String> KIND = AttributeKey.stringKey("kind");

    private final InMemoryMetricExporter exporter = InMemoryMetricExporter.create();
    // as in an application: the metrics are exported periodically, here so rarely that only a flush exports them
    private final SdkMeterProvider meterProvider = SdkMeterProvider.builder()
            .registerMetricReader(PeriodicMetricReader.builder(exporter).setInterval(Duration.ofMinutes(10)).build())
            .build();
    private final Meter meter = meterProvider.get("test");

    private Vertx vertx;
    private URI serverUri;
    private MetricExporterClient client;

    @BeforeEach
    void startServer() throws Exception {
        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        MetricExporterRoute.register(router, exporter, meterProvider::forceFlush);
        // the same route again, as an application with an HTTP root path serves it
        Router main = Router.router(vertx);
        main.route("/root/*").subRouter(router);
        main.route().subRouter(router);
        HttpServer server = vertx.createHttpServer().requestHandler(main).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        serverUri = URI.create("http://localhost:" + server.actualPort() + "/");
        client = MetricExporterClient.at(serverUri);
    }

    @AfterEach
    void stopServer() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        meterProvider.close();
    }

    @Test
    void fetchSeesWhatWasRecordedSoFarWithoutWaitingForThePeriodicExport() {
        assertThat(ownMetrics(client)).isEmpty();

        meter.counterBuilder("requests").setDescription("The requests").setUnit("{request}").build()
                .add(3, Attributes.of(KIND, "read"));
        meter.histogramBuilder("duration").build().record(1.5d);

        assertThat(ownMetrics(client)).extracting(MetricData::getName).containsExactlyInAnyOrder("requests", "duration");
        assertThat(client.awaitMetric("requests", Duration.ofSeconds(10), metric -> {
        })).hasDescription("The requests").hasUnit("{request}").hasLongSumSatisfying(
                sum -> sum.isMonotonic().hasPointsSatisfying(point -> point.hasValue(3).hasAttribute(KIND, "read")));
    }

    @Test
    void everyMetricComesOnceInItsLatestState() {
        LongCounter counter = meter.counterBuilder("requests").build();
        counter.add(1);
        client.fetch();
        counter.add(1);

        assertThat(ownMetrics(client)).hasSize(1).allSatisfy(metric -> assertThat(metric)
                .hasLongSumSatisfying(sum -> sum.hasPointsSatisfying(point -> point.hasValue(2))));
    }

    @Test
    void preservesMetricsFromDifferentScopeVersions() {
        meterProvider.meterBuilder("test").setInstrumentationVersion("1").build()
                .counterBuilder("requests").build().add(1);
        meterProvider.meterBuilder("test").setInstrumentationVersion("2").build()
                .counterBuilder("requests").build().add(2);

        assertThat(ownMetrics(client)).hasSize(2)
                .extracting(metric -> metric.getInstrumentationScopeInfo().getVersion()).containsExactlyInAnyOrder("1", "2");
        assertThatThrownBy(() -> client.awaitMetric("requests", Duration.ofMillis(300), metric -> {
        })).isInstanceOf(AssertionError.class).hasMessageContaining("found 2");
    }

    @Test
    void preservesScopeAndResourceIdentityWhenSelectingLatestMetrics() {
        Resource resource = Resource.create(Attributes.of(KIND, "resource"), "resource-schema");
        InstrumentationScopeInfo scope = InstrumentationScopeInfo.create("test");
        List<MetricData> metrics = List.of(
                counter(scope, resource, 1),
                counter(InstrumentationScopeInfo.builder("test").setSchemaUrl("scope-schema").build(), resource, 2),
                counter(InstrumentationScopeInfo.builder("test").setAttributes(Attributes.of(KIND, "scope")).build(),
                        resource, 3),
                counter(scope, Resource.create(Attributes.of(KIND, "another-resource"), "resource-schema"), 4),
                counter(scope, Resource.create(resource.getAttributes(), "another-schema"), 5));
        exporter.export(List.of(counter(scope, resource, 0)));
        exporter.export(metrics);

        assertThat(ownMetrics(client)).containsExactlyInAnyOrderElementsOf(metrics);
    }

    private static MetricData counter(InstrumentationScopeInfo scope, Resource resource, long value) {
        return TestMetricData.builder().setName("requests").setDescription("").setUnit("")
                .setInstrumentationScopeInfo(scope).setResource(resource)
                .setLongSumData(SumData.createLongSumData(true, AggregationTemporality.CUMULATIVE,
                        List.of(LongPointData.create(1, 2, Attributes.empty(), value))))
                .build();
    }

    @Test
    @Timeout(20)
    void serializationFailureAnswersWithTheMetricError() {
        exporter.export(List.of(TestMetricData.builder().setName("a.summary").setDescription("").setUnit("")
                .setSummaryData(SummaryData.create(List.of())).build()));

        assertThatThrownBy(client::fetch).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("answered 500")
                .hasMessageContaining("Metric 'a.summary' is a SUMMARY, which is not supported");
    }

    @Test
    @Timeout(20)
    void requestTimeoutIncludesTheResponseBodyAndReleasesTheClient() throws Exception {
        Set<Thread> before = httpClientThreads();
        HttpServer slowServer = vertx.createHttpServer().requestHandler(request -> {
            request.response().setChunked(true).write("[");
            // Finish eventually so the regression fails instead of hanging the test runner.
            vertx.setTimer(12000, id -> request.response().end("]"));
        }).listen(0).toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        MetricExporterClient slowClient = MetricExporterClient.at(URI.create("http://localhost:" + slowServer.actualPort()));

        try {
            assertThatThrownBy(slowClient::fetch).isInstanceOf(IllegalStateException.class)
                    .hasCauseInstanceOf(TimeoutException.class);
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(httpClientThreads()).isSubsetOf(before));
        } finally {
            slowServer.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    @Timeout(10)
    void awaitTimeoutCancelsAStalledResponseAndReleasesTheClient() throws Exception {
        Set<Thread> before = httpClientThreads();
        HttpServer slowServer = vertx.createHttpServer().requestHandler(request -> {
            request.response().setChunked(true).write("[");
        }).listen(0).toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
        MetricExporterClient slowClient = MetricExporterClient.at(URI.create("http://localhost:" + slowServer.actualPort()));

        try {
            assertThatThrownBy(() -> slowClient.awaitMetric("requests", Duration.ofMillis(500), metric -> {
            })).isInstanceOf(AssertionError.class).hasMessageContaining("within PT0.5S");
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(httpClientThreads()).isSubsetOf(before));
        } finally {
            slowServer.close().toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void awaitsUntilTheRequirementIsMet() {
        LongCounter counter = meter.counterBuilder("requests").build();
        counter.add(1);
        vertx.setTimer(300, id -> counter.add(1));

        MetricData metric = client.awaitMetric("requests", Duration.ofSeconds(10), awaited -> assertThat(awaited)
                .hasLongSumSatisfying(sum -> sum.hasPointsSatisfying(point -> point.hasValue(2))));

        assertThat(metric).hasName("requests");
    }

    @Test
    void awaitFailureTellsWhatIsWrongWithTheMetric() {
        meter.counterBuilder("requests").build().add(1);

        assertThatThrownBy(() -> client.awaitMetric("requests", Duration.ofMillis(300), metric -> assertThat(metric)
                .hasUnit("unexpected")))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("Metric 'requests' did not meet the requirement within PT0.3S: ")
                .hasMessageContaining("unexpected");
    }

    @Test
    void awaitFailureListsTheMetricsFoundWhenTheMetricIsMissing() {
        meter.counterBuilder("requests").build().add(1);

        assertThatThrownBy(() -> client.awaitMetric("missing", Duration.ofMillis(300), metric -> {
        }))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Expected exactly one metric named 'missing' but found 0 among [")
                .hasMessageContaining("requests");
    }

    @Test
    void worksBehindAnHttpRootPath() {
        meter.counterBuilder("requests").build().add(1);

        assertThat(ownMetrics(MetricExporterClient.at(serverUri.resolve("/root")))).hasSize(1);
        assertThat(ownMetrics(MetricExporterClient.at(serverUri.resolve("/root/")))).hasSize(1);
    }

    @Test
    void failsFastWhenTheApplicationHasNoRoute() {
        MetricExporterClient elsewhere = MetricExporterClient.at(serverUri.resolve("/elsewhere"));

        assertThatThrownBy(() -> elsewhere.awaitMetric("requests", Duration.ofSeconds(10), metric -> {
        }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("answered 404, is quarkus-test-opentelemetry a dependency of the application?");
    }

    /**
     * The client creates an HTTP client for every operation. None of their threads may survive the operation.
     */
    @Test
    void leavesNoThreadBehind() {
        meter.counterBuilder("requests").build().add(1);
        Set<Thread> before = httpClientThreads();

        client.fetch();
        client.awaitMetric("requests", Duration.ofSeconds(10), metric -> {
        });
        assertThatThrownBy(() -> client.awaitMetric("missing", Duration.ofMillis(300), metric -> {
        })).isInstanceOf(AssertionError.class);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(httpClientThreads()).isSubsetOf(before));
    }

    /**
     * The metrics of the test, without the ones the SDK records about itself.
     */
    private static List<MetricData> ownMetrics(MetricExporterClient client) {
        List<MetricData> own = new ArrayList<>();
        for (MetricData metric : client.fetch()) {
            if (metric.getInstrumentationScopeInfo().getName().equals("test")) {
                own.add(metric);
            }
        }
        return own;
    }

    private static Set<Thread> httpClientThreads() {
        Set<Thread> threads = new HashSet<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().startsWith("HttpClient-")) {
                threads.add(thread);
            }
        }
        return threads;
    }
}
