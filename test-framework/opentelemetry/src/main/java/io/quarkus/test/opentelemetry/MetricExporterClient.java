package io.quarkus.test.opentelemetry;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

import io.opentelemetry.sdk.metrics.data.MetricData;

/**
 * Fetches the metrics of the application under test from the route of {@link MetricExporterRoute}.
 * <p>
 * A test tells the client where the application is, usually with the injected test URL:
 *
 * <pre>{@code
 * &#64;TestHTTPResource
 * URI applicationUri;
 *
 * MetricExporterClient metricExporter() {
 *     return MetricExporterClient.at(applicationUri);
 * }
 * }</pre>
 *
 * The metrics are the {@link MetricData} of OpenTelemetry, to be checked with its own
 * {@link io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions assertions}. Every fetch makes the application
 * collect its metrics first, so a test sees what was recorded up to that point. A measurement can still be on its way
 * when the test asks, hence the waiting:
 *
 * <pre>{@code
 * metricExporter().awaitMetric("my.counter", Duration.ofSeconds(10),
 *         metric -> assertThat(metric).hasLongSumSatisfying(
 *                 sum -> sum.hasPointsSatisfying(point -> point.hasValue(2))));
 * }</pre>
 *
 * Gauges, sums and histograms are supported. Exemplars are not carried over.
 * <p>
 * A client holds no resource between two calls, so there is nothing to close: every call releases everything it
 * opened before it returns.
 */
public interface MetricExporterClient {

    /**
     * @param applicationUri the root URI of the application under test, including its HTTP root path if it has one
     */
    static MetricExporterClient at(URI applicationUri) {
        return new MetricExporterClientImpl(applicationUri);
    }

    /**
     * Fetch the current state of every metric, without waiting.
     */
    List<MetricData> fetch();

    /**
     * Wait until the metric with this name exists and meets the requirement, and return it.
     *
     * @param requirement assertions on the metric, retried until they pass
     */
    MetricData awaitMetric(String name, Duration timeout, Consumer<MetricData> requirement);
}
