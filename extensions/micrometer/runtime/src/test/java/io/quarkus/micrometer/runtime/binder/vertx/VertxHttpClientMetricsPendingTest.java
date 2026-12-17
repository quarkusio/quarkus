package io.quarkus.micrometer.runtime.binder.vertx;

import java.util.Optional;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.micrometer.runtime.binder.HttpBinderConfiguration;
import io.quarkus.micrometer.runtime.config.runtime.HttpClientConfig;
import io.quarkus.micrometer.runtime.config.runtime.HttpServerConfig;
import io.quarkus.micrometer.runtime.meters.Gauges;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.net.SocketAddress;
import io.vertx.core.spi.metrics.ClientMetrics;
import io.vertx.core.spi.observability.HttpRequest;
import io.vertx.core.spi.observability.HttpResponse;

public class VertxHttpClientMetricsPendingTest {

    @Test
    public void ignoredRequestReturnsPendingToZeroWithoutRecordingTheTimer() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ClientMetrics<VertxHttpClientMetrics.RequestTracker, HttpRequest, HttpResponse> metrics = endpoint(registry);

        VertxHttpClientMetrics.RequestTracker tracker = begin(metrics, "/items/1");
        Assertions.assertEquals(1, pending(registry));
        tracker.markAsIgnored();

        metrics.requestEnd(tracker, 0);
        metrics.responseBegin(tracker, response(200));
        metrics.responseEnd(tracker, 0);

        Assertions.assertEquals(0, pending(registry));
        Assertions.assertNull(registry.find("http.client.requests").timer());
    }

    @Test
    public void ignoredRequestResetReturnsPendingToZero() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ClientMetrics<VertxHttpClientMetrics.RequestTracker, HttpRequest, HttpResponse> metrics = endpoint(registry);

        VertxHttpClientMetrics.RequestTracker tracker = begin(metrics, "/items/1");
        tracker.markAsIgnored();
        metrics.requestReset(tracker);
        metrics.requestEnd(tracker, 0);
        metrics.responseEnd(tracker, 0);

        Assertions.assertEquals(0, pending(registry));
    }

    @Test
    public void completedRequestReturnsPendingToZeroAndRecordsTheTimer() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ClientMetrics<VertxHttpClientMetrics.RequestTracker, HttpRequest, HttpResponse> metrics = endpoint(registry);

        VertxHttpClientMetrics.RequestTracker tracker = begin(metrics, "/items/1");
        metrics.requestEnd(tracker, 0);
        metrics.responseBegin(tracker, response(200));
        metrics.responseEnd(tracker, 0);

        Assertions.assertEquals(0, pending(registry));
        Timer timer = registry.find("http.client.requests").timer();
        Assertions.assertNotNull(timer);
        Assertions.assertEquals(1, timer.count());
    }

    private static ClientMetrics<VertxHttpClientMetrics.RequestTracker, HttpRequest, HttpResponse> endpoint(
            SimpleMeterRegistry registry) {
        HttpServerConfig serverConfig = Mockito.mock(HttpServerConfig.class);
        HttpClientConfig clientConfig = Mockito.mock(HttpClientConfig.class);
        Mockito.doReturn(Optional.empty()).when(serverConfig).ignorePatterns();
        Mockito.doReturn(Optional.empty()).when(serverConfig).matchPatterns();
        Mockito.doReturn(Optional.empty()).when(clientConfig).ignorePatterns();
        Mockito.doReturn(Optional.empty()).when(clientConfig).matchPatterns();

        VertxHttpClientMetrics client = new VertxHttpClientMetrics(
                registry, "", Tags.of("clientName", "test"),
                new HttpBinderConfiguration(true, true, serverConfig, clientConfig),
                false, Gauges.longAdder());
        return client.createEndpointMetrics(SocketAddress.inetSocketAddress(443, "example.test"), 1);
    }

    private static VertxHttpClientMetrics.RequestTracker begin(
            ClientMetrics<VertxHttpClientMetrics.RequestTracker, HttpRequest, HttpResponse> metrics, String uri) {
        HttpRequest request = Mockito.mock(HttpRequest.class);
        Mockito.when(request.method()).thenReturn(HttpMethod.GET);
        Mockito.when(request.uri()).thenReturn(uri);
        VertxHttpClientMetrics.RequestTracker tracker = metrics.init();
        metrics.requestBegin(tracker, uri, request);
        return tracker;
    }

    private static HttpResponse response(int status) {
        HttpResponse response = Mockito.mock(HttpResponse.class);
        Mockito.when(response.statusCode()).thenReturn(status);
        return response;
    }

    private static double pending(SimpleMeterRegistry registry) {
        return registry.get("http.client.pending").gauge().value();
    }
}
