package io.quarkus.agroal.runtime;

import java.util.Optional;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.agroal.api.AgroalDataSource;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.jdbc.datasource.JdbcTelemetry;
import io.opentelemetry.instrumentation.jdbc.datasource.OpenTelemetryDataSource;

public class AgroalOpenTelemetryWrapper {

    @Inject
    OpenTelemetry openTelemetry;

    // This bean is only registered when the OpenTelemetry extension is present, which owns this property.
    // The property is read by name because the OpenTelemetry is optional.
    @ConfigProperty(name = "quarkus.otel.sdk.disabled")
    Optional<Boolean> sdkDisabled;

    public AgroalDataSource wrap(AgroalDataSource originalDataSource,
            DataSourceJdbcRuntimeConfig dataSourceJdbcRuntimeConfig) {
        if (sdkDisabled.orElse(false)) {
            return originalDataSource;
        }
        OpenTelemetryDataSource otelDataSource = (OpenTelemetryDataSource) JdbcTelemetry
                .builder(openTelemetry)
                .setDataSourceInstrumenterEnabled(dataSourceJdbcRuntimeConfig.telemetry().traceConnection())
                .build()
                .wrap(originalDataSource);
        return new OpenTelemetryAgroalDataSource(originalDataSource, otelDataSource);
    }
}
