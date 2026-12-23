package io.quarkus.opentelemetry.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporter;
import io.quarkus.opentelemetry.deployment.common.exporter.TestSpanExporterProvider;
import io.quarkus.test.QuarkusDevModeTest;
import io.restassured.RestAssured;

/**
 * Only the endpoints of the management interface are not traced, and not the application endpoints with the same paths in
 * the main HTTP server.
 */
public class OpenTelemetryManagementPathsInMainServerTest {

    @RegisterExtension
    final static QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(ApplicationResource.class, TestSpanExporter.class, TestSpanExporterProvider.class)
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
                                    quarkus.management.root-path=/
                                    quarkus.datasource.devservices.enabled=false
                                    quarkus.observability.enabled=false
                                    """),
                            "application.properties"));

    // The path of a management route, and a path that only matches the wildcard of a management route
    @ParameterizedTest
    @ValueSource(strings = { "/health", "/health-ui/application" })
    void applicationEndpointIsTraced(String path) throws Exception {
        // Must not be traced
        RestAssured.get("http://localhost:9001/health").then().statusCode(200);
        RestAssured.get("http://localhost:9001/health-ui/healthui.js").then().statusCode(200);
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_2).build()) {
            // Two requests, because the first one is an upgrade from HTTP/1.1
            for (int i = 0; i < 2; i++) {
                HttpResponse<Void> response = client.send(
                        HttpRequest.newBuilder(URI.create("http://localhost:9001/health")).build(),
                        HttpResponse.BodyHandlers.discarding());
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.version()).isEqualTo(HttpClient.Version.HTTP_2);
            }
        }

        RestAssured.get(path).then().statusCode(200);
        RestAssured.get("/last").then().statusCode(200);

        List<String> spans = List.of(RestAssured.get("/spans").then().statusCode(200).extract().asString().split(";"));
        assertThat(spans).containsExactly("GET " + path, "GET /last");
    }

    @Path("/")
    public static class ApplicationResource {

        @Inject
        TestSpanExporter spanExporter;

        @GET
        @Path("/health")
        public String health() {
            return "application";
        }

        @GET
        @Path("/health-ui/application")
        public String healthUi() {
            return "application";
        }

        @GET
        @Path("/last")
        public String last() {
            return "application";
        }

        @GET
        @Path("/spans")
        public String spans() throws InterruptedException {
            // At least the span of /last is expected, and any other is exported before
            return String.join(";", spanExporter.getFinishedSpanItemsAtLeast(1).stream().map(SpanData::getName).toList());
        }
    }
}
