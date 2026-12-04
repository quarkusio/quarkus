package io.quarkus.test.opentelemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.metrics.data.AggregationTemporality;
import io.opentelemetry.sdk.metrics.data.DoublePointData;
import io.opentelemetry.sdk.metrics.data.GaugeData;
import io.opentelemetry.sdk.metrics.data.HistogramData;
import io.opentelemetry.sdk.metrics.data.HistogramPointData;
import io.opentelemetry.sdk.metrics.data.LongPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.metrics.data.SumData;
import io.opentelemetry.sdk.metrics.data.SummaryData;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.testing.metrics.TestMetricData;

class MetricWireFormatTest {

    private static final Attributes ATTRIBUTES = Attributes.builder()
            .put("string", "value")
            .put("long", 42L)
            .put("double", 1.5d)
            .put("boolean", true)
            .put(AttributeKey.stringArrayKey("strings"), List.of("a", "b"))
            .put(AttributeKey.longArrayKey("longs"), List.of(1L, 2L))
            .put(AttributeKey.doubleArrayKey("doubles"), List.of(1.5d, 2.5d))
            .put(AttributeKey.booleanArrayKey("booleans"), List.of(true, false))
            .build();

    private static TestMetricData.Builder metric(String name) {
        return TestMetricData.builder()
                .setName(name)
                .setDescription("the description of " + name)
                .setUnit("By")
                .setResource(Resource.create(Attributes.of(AttributeKey.stringKey("service.name"), "test"), "http://resource"))
                .setInstrumentationScopeInfo(InstrumentationScopeInfo.builder("scope")
                        .setVersion("1.0")
                        .setSchemaUrl("http://scope")
                        .setAttributes(Attributes.of(AttributeKey.longKey("scope.attribute"), 7L))
                        .build());
    }

    private static List<MetricData> roundTrip(List<MetricData> metrics) {
        return MetricWireFormat.decode(MetricWireFormat.encode(metrics).encode());
    }

    @Test
    void everySupportedTypeArrivesAsItWasExported() {
        List<LongPointData> longPoints = List.of(
                LongPointData.create(1, 2, ATTRIBUTES, Long.MAX_VALUE),
                LongPointData.create(3, 4, Attributes.empty(), -5));
        List<DoublePointData> doublePoints = List.of(
                DoublePointData.create(1, 2, ATTRIBUTES, 0.1d, List.of()),
                DoublePointData.create(3, 4, Attributes.empty(), Double.NaN, List.of()),
                DoublePointData.create(5, 6, Attributes.empty(), Double.POSITIVE_INFINITY, List.of()));
        List<HistogramPointData> histogramPoints = List.of(
                HistogramPointData.create(1, 2, ATTRIBUTES, 12.5d, true, 0.5d, true, 9d, List.of(1d, 5d),
                        List.of(1L, 2L, 3L)),
                HistogramPointData.create(3, 4, Attributes.empty(), 0d, false, 0d, false, 0d, List.of(), List.of(0L)));
        List<MetricData> metrics = List.of(
                metric("long.gauge").setLongGaugeData(GaugeData.createLongGaugeData(longPoints)).build(),
                metric("double.gauge").setDoubleGaugeData(GaugeData.createDoubleGaugeData(doublePoints)).build(),
                metric("long.sum").setLongSumData(
                        SumData.createLongSumData(true, AggregationTemporality.CUMULATIVE, longPoints)).build(),
                metric("double.sum").setDoubleSumData(
                        SumData.createDoubleSumData(false, AggregationTemporality.DELTA, doublePoints)).build(),
                metric("histogram").setHistogramData(
                        HistogramData.create(AggregationTemporality.CUMULATIVE, histogramPoints)).build());

        assertThat(roundTrip(metrics)).isEqualTo(metrics);
    }

    @Test
    void metricWithoutPointsArrives() {
        List<MetricData> metrics = List.of(
                metric("empty").setLongGaugeData(GaugeData.createLongGaugeData(List.of())).build());

        assertThat(roundTrip(metrics)).isEqualTo(metrics);
    }

    static List<Attributes> nonFiniteAttributes() {
        return List.of(
                Attributes.of(AttributeKey.doubleKey("nan"), Double.NaN),
                Attributes.of(AttributeKey.doubleKey("infinity"), Double.POSITIVE_INFINITY),
                Attributes.of(AttributeKey.doubleKey("negative.infinity"), Double.NEGATIVE_INFINITY),
                Attributes.of(AttributeKey.doubleArrayKey("array"),
                        Arrays.asList(1.5d, null, -0.0d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)),
                Attributes.of(AttributeKey.valueKey("nested"), Value.of(
                        KeyValue.of("array", Value.of(List.of(Value.of(Double.POSITIVE_INFINITY),
                                Value.of(Double.NEGATIVE_INFINITY)))))));
    }

    @ParameterizedTest
    @MethodSource("nonFiniteAttributes")
    void nonFiniteAttributesArriveInResourcesScopesAndPoints(Attributes attributes) {
        List<MetricData> metrics = List.of(metric("counter")
                .setResource(Resource.create(attributes))
                .setInstrumentationScopeInfo(InstrumentationScopeInfo.builder("scope").setAttributes(attributes).build())
                .setLongSumData(SumData.createLongSumData(true, AggregationTemporality.CUMULATIVE,
                        List.of(LongPointData.create(1, 2, attributes, 1))))
                .build());

        assertThat(roundTrip(metrics)).isEqualTo(metrics);
    }

    @Test
    void primitiveValueAttributeContainingNaNArrives() {
        AttributeKey<Value<?>> key = AttributeKey.valueKey("value");
        Attributes attributes = Attributes.of(key, Value.of(Double.NaN));
        MetricData metric = metric("counter")
                .setResource(Resource.create(attributes))
                .setInstrumentationScopeInfo(InstrumentationScopeInfo.builder("scope").setAttributes(attributes).build())
                .setLongSumData(SumData.createLongSumData(true, AggregationTemporality.CUMULATIVE,
                        List.of(LongPointData.create(1, 2, attributes, 1))))
                .build();

        MetricData decoded = roundTrip(List.of(metric)).getFirst();
        // The SDK builder narrows primitive VALUE attributes; they remain readable through the original key.
        assertThat(decoded.getResource().getAttributes().get(key)).isEqualTo(Value.of(Double.NaN));
        assertThat(decoded.getInstrumentationScopeInfo().getAttributes().get(key)).isEqualTo(Value.of(Double.NaN));
        assertThat(decoded.getLongSumData().getPoints()).singleElement()
                .satisfies(point -> assertThat(point.getAttributes().get(key)).isEqualTo(Value.of(Double.NaN)));
    }

    @Test
    void unsupportedTypeIsRefusedWithItsName() {
        List<MetricData> metrics = List.of(metric("a.summary").setSummaryData(SummaryData.create(List.of())).build());

        assertThatThrownBy(() -> MetricWireFormat.encode(metrics))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("Metric 'a.summary' is a SUMMARY, which is not supported");
    }
}
