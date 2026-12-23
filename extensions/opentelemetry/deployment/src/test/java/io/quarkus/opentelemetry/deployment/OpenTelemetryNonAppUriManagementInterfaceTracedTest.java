package io.quarkus.opentelemetry.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporter;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporterProvider;
import io.quarkus.test.QuarkusDevModeTest;
import io.restassured.RestAssured;

/**
 * The endpoints of the management interface are traced when the non-application URIs are not suppressed.
 */
public class OpenTelemetryNonAppUriManagementInterfaceTracedTest {

    @RegisterExtension
    final static QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(HelloResource.class, TestSpanExporter.class, TestSpanExporterProvider.class)
                    .addAsResource(new StringAsset(TestSpanExporterProvider.class.getCanonicalName()),
                            "META-INF/services/io.opentelemetry.sdk.autoconfigure.spi.traces.ConfigurableSpanExporterProvider")
                    .add(new StringAsset(
                            """
                                    quarkus.otel.traces.exporter=test-span-exporter
                                    quarkus.otel.metrics.exporter=none
                                    quarkus.otel.logs.exporter=none
                                    quarkus.otel.bsp.export.timeout=1s
                                    quarkus.otel.bsp.schedule.delay=50
                                    quarkus.management.enabled=true
                                    quarkus.management.port=9001
                                    quarkus.otel.traces.suppress-non-application-uris=false
                                    quarkus.datasource.devservices.enabled=false
                                    quarkus.observability.enabled=false
                                    """),
                            "application.properties"));

    @Test
    void managementEndpointIsTraced() {
        RestAssured.get("http://localhost:9001/q/health").then().statusCode(200);
        RestAssured.get("/hello").then().statusCode(200);

        List<String> spans = Arrays.asList(RestAssured.get("/hello/spans").then().statusCode(200).extract().asString()
                .split(";"));
        assertThat(spans).contains("GET /q/health", "GET /hello");
    }

    @Path("/hello")
    public static class HelloResource {

        @Inject
        TestSpanExporter spanExporter;

        @GET
        public String greetings() {
            return "Hello test";
        }

        /**
         * Gets a string with the received spans names concatenated by ;
         *
         * @return
         */
        @GET
        @Path("/spans")
        public String greetingsInsertAtLeast() {
            String spanNames = spanExporter.getFinishedSpanItemsAtLeast(2).stream()
                    .map(SpanData::getName)
                    .reduce((s1, s2) -> s1 + ";" + s2).orElse("");
            System.out.println(spanNames);
            return spanNames;
        }
    }
}
