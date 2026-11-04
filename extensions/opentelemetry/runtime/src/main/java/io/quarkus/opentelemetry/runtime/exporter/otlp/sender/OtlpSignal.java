package io.quarkus.opentelemetry.runtime.exporter.otlp.sender;

/**
 * The signals the OTLP senders export, with what their messages need to name them.
 */
enum OtlpSignal {

    TRACES(VertxGrpcSender.GRPC_TRACE_SERVICE_NAME, VertxHttpSender.TRACES_PATH, "spans", "OTEL_TRACES_EXPORTER",
            "traces"),
    METRICS(VertxGrpcSender.GRPC_METRIC_SERVICE_NAME, VertxHttpSender.METRICS_PATH, "metrics", "OTEL_METRICS_EXPORTER",
            "metrics"),
    LOGS(VertxGrpcSender.GRPC_LOG_SERVICE_NAME, VertxHttpSender.LOGS_PATH, "logs", "OTEL_LOGS_EXPORTER", "logs");

    private final String grpcServiceName;
    private final String httpPath;
    // What is exported, as in the messages of the OpenTelemetry SDK
    final String exportedItems;
    final String exporterEnvVar;
    // The signal segment of the quarkus.otel.exporter.otlp.<signal>.* properties
    final String configName;

    OtlpSignal(String grpcServiceName, String httpPath, String exportedItems, String exporterEnvVar, String configName) {
        this.grpcServiceName = grpcServiceName;
        this.httpPath = httpPath;
        this.exportedItems = exportedItems;
        this.exporterEnvVar = exporterEnvVar;
        this.configName = configName;
    }

    /**
     * @throws IllegalArgumentException if the service is not one of the OTLP collector services
     */
    static OtlpSignal ofGrpcService(String grpcServiceName) {
        for (OtlpSignal signal : values()) {
            if (signal.grpcServiceName.equals(grpcServiceName)) {
                return signal;
            }
        }
        throw new IllegalArgumentException("Unsupported OTLP gRPC service: " + grpcServiceName);
    }

    /**
     * @return the signal, or {@code null} if the path does not end with one of the OTLP signal paths
     */
    static OtlpSignal ofHttpPath(String signalPath) {
        // Other extensions can use their own path, e.g. a vendor endpoint ending with /v1/traces
        for (OtlpSignal signal : values()) {
            if (signalPath.endsWith(signal.httpPath)) {
                return signal;
            }
        }
        return null;
    }
}
