package io.quarkus.test.opentelemetry;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Reserve;
import jakarta.inject.Singleton;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.quarkus.arc.ClientProxy;
import io.vertx.core.Context;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;

/**
 * Exposes the metrics of the application under test, so that tests can fetch them with a {@link MetricExporterClient}.
 * This works the same way in JVM mode, in native mode and for a packaged application, because the metrics travel over
 * HTTP.
 * <p>
 * {@code GET /test-otel/metrics} collects the metrics and returns the current state of each of them.
 * <p>
 * The route is a plain Vert.x route, so it does not depend on the REST stack the application uses.
 */
@Singleton
class MetricExporterRoute {

    static final String PATH = "/test-otel/metrics";

    @Produces
    @Singleton
    @Reserve
    @Priority(0)
    InMemoryMetricExporter inMemoryMetricExporter() {
        return InMemoryMetricExporter.create();
    }

    void register(@Observes Router router, InMemoryMetricExporter exporter, Instance<OpenTelemetry> openTelemetry) {
        register(router, exporter, new Supplier<>() {
            @Override
            public CompletableResultCode get() {
                // resolved for each request, as OpenTelemetry may not be ready when the router is
                if (openTelemetry.isResolvable()
                        && ClientProxy.unwrap(openTelemetry.get()) instanceof OpenTelemetrySdk sdk) {
                    return sdk.getSdkMeterProvider().forceFlush();
                }
                return CompletableResultCode.ofSuccess();
            }
        });
    }

    /**
     * @param flush collects the metrics and hands them over to the exporter. The route does it first, so that a test
     *        sees what was recorded up to its request, without waiting for the next periodic export.
     */
    static void register(Router router, InMemoryMetricExporter exporter, Supplier<CompletableResultCode> flush) {
        router.get(PATH).handler(new Handler<>() {
            @Override
            public void handle(RoutingContext context) {
                // the flush completes on a thread of the metric reader, which is no place to answer a request from
                Context requestContext = Vertx.currentContext();
                flush.get().whenComplete(new Runnable() {
                    @Override
                    public void run() {
                        requestContext.runOnContext(new Handler<>() {
                            @Override
                            public void handle(Void ignored) {
                                try {
                                    context.response()
                                            .putHeader("Content-Type", "application/json")
                                            .end(MetricWireFormat.encode(latest(exporter)).encode());
                                } catch (RuntimeException e) {
                                    context.fail(e);
                                }
                            }
                        });
                    }
                });
            }
        }).failureHandler(new Handler<>() {
            @Override
            public void handle(RoutingContext context) {
                context.response().setStatusCode(500).putHeader("Content-Type", "text/plain")
                        .end("Cannot export metrics: " + context.failure().getMessage());
            }
        });
    }

    /**
     * The exporter holds one entry per metric and per export. As an export carries the whole state of a metric, only
     * the last entry of each metric matters.
     */
    private static Iterable<MetricData> latest(InMemoryMetricExporter exporter) {
        Map<MetricKey, MetricData> latest = new LinkedHashMap<>();
        for (MetricData metric : exporter.getFinishedMetricItems()) {
            latest.put(new MetricKey(metric.getResource(), metric.getInstrumentationScopeInfo(), metric.getName()), metric);
        }
        return latest.values();
    }

    private record MetricKey(Resource resource, InstrumentationScopeInfo scope, String name) {
    }
}
