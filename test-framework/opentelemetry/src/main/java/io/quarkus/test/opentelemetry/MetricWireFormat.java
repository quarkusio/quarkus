package io.quarkus.test.opentelemetry;

import java.util.ArrayList;
import java.util.List;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.metrics.data.AggregationTemporality;
import io.opentelemetry.sdk.metrics.data.DoublePointData;
import io.opentelemetry.sdk.metrics.data.GaugeData;
import io.opentelemetry.sdk.metrics.data.HistogramData;
import io.opentelemetry.sdk.metrics.data.HistogramPointData;
import io.opentelemetry.sdk.metrics.data.LongPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.metrics.data.MetricDataType;
import io.opentelemetry.sdk.metrics.data.PointData;
import io.opentelemetry.sdk.metrics.data.SumData;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.testing.metrics.TestMetricData;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * The JSON exchanged between {@link MetricExporterRoute}, which runs in the application under test, and
 * {@link MetricExporterClient}, which runs in the test. The format is private to this library: both ends live here, so
 * it can change freely.
 * <p>
 * The test side rebuilds the {@link MetricData} the application exported, so that tests work with the types and the
 * assertions of OpenTelemetry itself. Gauges, sums and histograms are supported, without their exemplars.
 * <p>
 * Doubles travel as text, because JSON has no way to write a number that is infinite or not a number.
 */
final class MetricWireFormat {

    private MetricWireFormat() {
    }

    static JsonArray encode(Iterable<MetricData> metrics) {
        JsonArray result = new JsonArray();
        for (MetricData metric : metrics) {
            InstrumentationScopeInfo scope = metric.getInstrumentationScopeInfo();
            JsonObject encoded = new JsonObject()
                    .put("name", metric.getName())
                    .put("description", metric.getDescription())
                    .put("unit", metric.getUnit())
                    .put("type", metric.getType().name())
                    .put("resourceAttributes", AttributesWireFormat.encode(metric.getResource().getAttributes()))
                    .put("resourceSchemaUrl", metric.getResource().getSchemaUrl())
                    .put("scopeName", scope.getName())
                    .put("scopeVersion", scope.getVersion())
                    .put("scopeSchemaUrl", scope.getSchemaUrl())
                    .put("scopeAttributes", AttributesWireFormat.encode(scope.getAttributes()));
            JsonArray points = new JsonArray();
            switch (metric.getType()) {
                case LONG_GAUGE -> {
                    for (LongPointData point : metric.getLongGaugeData().getPoints()) {
                        points.add(encodePoint(point).put("value", point.getValue()));
                    }
                }
                case DOUBLE_GAUGE -> {
                    for (DoublePointData point : metric.getDoubleGaugeData().getPoints()) {
                        points.add(encodePoint(point).put("value", Double.toString(point.getValue())));
                    }
                }
                case LONG_SUM -> {
                    SumData<LongPointData> sum = metric.getLongSumData();
                    encoded.put("monotonic", sum.isMonotonic()).put("temporality", sum.getAggregationTemporality().name());
                    for (LongPointData point : sum.getPoints()) {
                        points.add(encodePoint(point).put("value", point.getValue()));
                    }
                }
                case DOUBLE_SUM -> {
                    SumData<DoublePointData> sum = metric.getDoubleSumData();
                    encoded.put("monotonic", sum.isMonotonic()).put("temporality", sum.getAggregationTemporality().name());
                    for (DoublePointData point : sum.getPoints()) {
                        points.add(encodePoint(point).put("value", Double.toString(point.getValue())));
                    }
                }
                case HISTOGRAM -> {
                    HistogramData histogram = metric.getHistogramData();
                    encoded.put("temporality", histogram.getAggregationTemporality().name());
                    for (HistogramPointData point : histogram.getPoints()) {
                        JsonArray boundaries = new JsonArray();
                        for (Double boundary : point.getBoundaries()) {
                            boundaries.add(boundary.toString());
                        }
                        points.add(encodePoint(point)
                                .put("sum", Double.toString(point.getSum()))
                                .put("count", point.getCount())
                                .put("hasMin", point.hasMin())
                                .put("min", Double.toString(point.getMin()))
                                .put("hasMax", point.hasMax())
                                .put("max", Double.toString(point.getMax()))
                                .put("boundaries", boundaries)
                                .put("counts", new JsonArray(point.getCounts())));
                    }
                }
                case EXPONENTIAL_HISTOGRAM, SUMMARY -> throw new UnsupportedOperationException(
                        "Metric '" + metric.getName() + "' is a " + metric.getType() + ", which is not supported");
            }
            result.add(encoded.put("points", points));
        }
        return result;
    }

    private static JsonObject encodePoint(PointData point) {
        return new JsonObject()
                .put("startEpochNanos", point.getStartEpochNanos())
                .put("epochNanos", point.getEpochNanos())
                .put("attributes", AttributesWireFormat.encode(point.getAttributes()));
    }

    static List<MetricData> decode(String json) {
        JsonArray metrics = new JsonArray(json);
        List<MetricData> result = new ArrayList<>(metrics.size());
        for (int i = 0; i < metrics.size(); i++) {
            JsonObject metric = metrics.getJsonObject(i);
            TestMetricData.Builder builder = TestMetricData.builder()
                    .setName(metric.getString("name"))
                    .setDescription(metric.getString("description"))
                    .setUnit(metric.getString("unit"))
                    .setResource(
                            Resource.create(AttributesWireFormat.decodeAttributes(metric.getJsonArray("resourceAttributes")),
                                    metric.getString("resourceSchemaUrl")))
                    .setInstrumentationScopeInfo(InstrumentationScopeInfo.builder(metric.getString("scopeName"))
                            .setVersion(metric.getString("scopeVersion"))
                            .setSchemaUrl(metric.getString("scopeSchemaUrl"))
                            .setAttributes(AttributesWireFormat.decodeAttributes(metric.getJsonArray("scopeAttributes")))
                            .build());
            JsonArray points = metric.getJsonArray("points");
            switch (MetricDataType.valueOf(metric.getString("type"))) {
                case LONG_GAUGE -> builder.setLongGaugeData(GaugeData.createLongGaugeData(decodeLongPoints(points)));
                case DOUBLE_GAUGE -> builder.setDoubleGaugeData(GaugeData.createDoubleGaugeData(decodeDoublePoints(points)));
                case LONG_SUM -> builder.setLongSumData(SumData.createLongSumData(metric.getBoolean("monotonic"),
                        AggregationTemporality.valueOf(metric.getString("temporality")), decodeLongPoints(points)));
                case DOUBLE_SUM -> builder.setDoubleSumData(SumData.createDoubleSumData(metric.getBoolean("monotonic"),
                        AggregationTemporality.valueOf(metric.getString("temporality")), decodeDoublePoints(points)));
                case HISTOGRAM -> builder.setHistogramData(HistogramData.create(
                        AggregationTemporality.valueOf(metric.getString("temporality")), decodeHistogramPoints(points)));
                case EXPONENTIAL_HISTOGRAM, SUMMARY -> throw new IllegalArgumentException(
                        "Unsupported metric type: " + metric.getString("type"));
            }
            result.add(builder.build());
        }
        return result;
    }

    private static List<LongPointData> decodeLongPoints(JsonArray points) {
        List<LongPointData> result = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            JsonObject point = points.getJsonObject(i);
            result.add(LongPointData.create(point.getLong("startEpochNanos"), point.getLong("epochNanos"),
                    attributes(point), point.getLong("value")));
        }
        return result;
    }

    private static List<DoublePointData> decodeDoublePoints(JsonArray points) {
        List<DoublePointData> result = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            JsonObject point = points.getJsonObject(i);
            result.add(DoublePointData.create(point.getLong("startEpochNanos"), point.getLong("epochNanos"),
                    attributes(point), Double.parseDouble(point.getString("value")), List.of()));
        }
        return result;
    }

    private static List<HistogramPointData> decodeHistogramPoints(JsonArray points) {
        List<HistogramPointData> result = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            JsonObject point = points.getJsonObject(i);
            JsonArray jsonBoundaries = point.getJsonArray("boundaries");
            List<Double> boundaries = new ArrayList<>(jsonBoundaries.size());
            for (int j = 0; j < jsonBoundaries.size(); j++) {
                boundaries.add(Double.valueOf(jsonBoundaries.getString(j)));
            }
            JsonArray jsonCounts = point.getJsonArray("counts");
            List<Long> counts = new ArrayList<>(jsonCounts.size());
            for (int j = 0; j < jsonCounts.size(); j++) {
                counts.add(jsonCounts.getLong(j));
            }
            result.add(HistogramPointData.create(point.getLong("startEpochNanos"), point.getLong("epochNanos"),
                    attributes(point), Double.parseDouble(point.getString("sum")),
                    point.getBoolean("hasMin"), Double.parseDouble(point.getString("min")),
                    point.getBoolean("hasMax"), Double.parseDouble(point.getString("max")),
                    boundaries, counts));
        }
        return result;
    }

    private static Attributes attributes(JsonObject point) {
        return AttributesWireFormat.decodeAttributes(point.getJsonArray("attributes"));
    }
}
