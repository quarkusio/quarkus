package io.quarkus.micrometer.opentelemetry;

import java.util.List;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;

import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;

@Path("")
public class ExporterResource {
    @Inject
    InMemorySpanExporter inMemorySpanExporter;
    @Inject
    InMemoryMetricExporter inMemoryMetricExporter;
    @Inject
    InMemoryLogRecordExporter inMemoryLogRecordExporter;

    @GET
    @Path("/reset")
    public Response reset() {
        inMemorySpanExporter.reset();
        inMemoryMetricExporter.reset();
        inMemoryLogRecordExporter.reset();
        return Response.ok().build();
    }

    /**
     * Will exclude export endpoint related traces
     */
    @GET
    @Path("/export")
    public List<SpanData> exportTraces() {
        return inMemorySpanExporter.getFinishedSpanItems()
                .stream()
                .filter(sd -> !sd.getName().contains("export") && !sd.getName().contains("reset"))
                .collect(Collectors.toList());
    }

    /**
     * Will exclude Quarkus startup logs
     */
    @GET
    @Path("/export/logs")
    public List<LogRecordData> exportLogs(@QueryParam("body") String message) {
        if (message == null) {
            return inMemoryLogRecordExporter.getFinishedLogRecordItems().stream()
                    .collect(Collectors.toList());
        }
        return inMemoryLogRecordExporter.getFinishedLogRecordItems().stream()
                .filter(logRecordData -> logRecordData.getBody().asString().equals(message))
                .collect(Collectors.toList());
    }

    @ApplicationScoped
    static class InMemorySpanExporterProducer {
        @Produces
        @Singleton
        InMemorySpanExporter inMemorySpanExporter() {
            return InMemorySpanExporter.create();
        }
    }

    @ApplicationScoped
    static class InMemoryLogRecordExporterProducer {
        @Produces
        @Singleton
        public InMemoryLogRecordExporter createInMemoryExporter() {
            return InMemoryLogRecordExporter.create();
        }
    }
}
