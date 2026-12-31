package io.quarkus.test.opentelemetry;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;

import io.opentelemetry.sdk.metrics.data.MetricData;

/**
 * Holds no resource between two calls: every operation opens an HTTP client and closes it before returning, so that a
 * test has nothing to clean up and nothing can leak, whatever the test does or forgets to do. In particular there is
 * no static state, as it would outlive the application and pin its class loader.
 * <p>
 * The requests are made with the HTTP client of the JDK, on purpose. An HTTP client of the application, or one built
 * on its Vert.x instance, is instrumented: the requests made here would show up as client spans and client metrics
 * among the telemetry the test is about to check.
 */
final class MetricExporterClientImpl implements MetricExporterClient {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final URI metricsUri;

    MetricExporterClientImpl(URI applicationUri) {
        String root = applicationUri.toString();
        if (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        this.metricsUri = URI.create(root + MetricExporterRoute.PATH);
    }

    @Override
    public List<MetricData> fetch() {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build()) {
            return fetch(client);
        }
    }

    @Override
    public MetricData awaitMetric(String name, Duration timeout, Consumer<MetricData> requirement) {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build()) {
            AtomicReference<MetricData> found = new AtomicReference<>();
            Awaitility.await().atMost(timeout).untilAsserted(() -> {
                MetricData metric = single(name, fetch(client));
                requirement.accept(metric);
                found.set(metric);
            });
            return found.get();
        } catch (ConditionTimeoutException e) {
            throw new AssertionError("Metric '" + name + "' did not meet the requirement within " + timeout + ": "
                    + (e.getCause() == null ? e.getMessage() : e.getCause().getMessage()), e);
        }
    }

    private static MetricData single(String name, List<MetricData> metrics) {
        List<MetricData> named = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (MetricData metric : metrics) {
            names.add(metric.getName());
            if (metric.getName().equals(name)) {
                named.add(metric);
            }
        }
        if (named.size() != 1) {
            throw new AssertionError("Expected exactly one metric named '" + name + "' but found " + named.size()
                    + " among " + names);
        }
        return named.get(0);
    }

    private List<MetricData> fetch(HttpClient client) {
        HttpRequest request = HttpRequest.newBuilder(metricsUri).timeout(REQUEST_TIMEOUT).build();
        CompletableFuture<HttpResponse<String>> pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> response;
        try {
            // The JDK request timeout stops at the response headers; bound the body read as well.
            response = pending.get(REQUEST_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS);
        } catch (ExecutionException e) {
            throw new IllegalStateException("GET " + metricsUri + " failed", e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("GET " + metricsUri + " timed out after " + REQUEST_TIMEOUT, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during GET " + metricsUri, e);
        } finally {
            if (!pending.isDone()) {
                pending.cancel(true);
                client.shutdownNow();
            }
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("GET " + metricsUri + " answered " + response.statusCode()
                    + (response.statusCode() == 404 ? ", is quarkus-test-opentelemetry a dependency of the application?"
                            : ": " + response.body()));
        }
        return MetricWireFormat.decode(response.body());
    }
}
