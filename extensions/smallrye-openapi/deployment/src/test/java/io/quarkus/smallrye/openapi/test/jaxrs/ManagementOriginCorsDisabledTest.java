package io.quarkus.smallrye.openapi.test.jaxrs;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.logging.LogRecord;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;
import io.quarkus.value.registry.ValueRegistry;
import io.quarkus.vertx.http.HttpServer;
import io.quarkus.vertx.http.runtime.cors.ManagementOrigin;

/**
 * Swagger UI on the management interface can call the application, if CORS is not enabled.
 */
class ManagementOriginCorsDisabledTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(OpenApiResource.class, ResourceBean.class)
                    .addAsResource(new StringAsset("""
                            quarkus.management.enabled=true
                            quarkus.management.port=0
                            quarkus.management.root-path=/
                            """), "application.properties"))
            .setLogRecordPredicate(record -> record.getLoggerName().equals(ManagementOrigin.class.getName()));

    @Test
    void managementOriginIsAllowed(ValueRegistry valueRegistry) {
        String origin = managementOrigin(valueRegistry);
        given().header("Origin", origin)
                .get("/resource")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", origin);
        given().header("Origin", origin)
                .header("Access-Control-Request-Method", "PUT")
                .options("/resource")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", origin)
                .header("Access-Control-Allow-Methods", "PUT");
    }

    @Test
    void managementOriginIsLogged(ValueRegistry valueRegistry) {
        List<LogRecord> records = TEST.getLogRecords();
        assertEquals(1, records.size());
        assertEquals(
                "Cross-origin requests from the management interface (%s) to the main HTTP server are allowed in dev mode",
                records.get(0).getMessage());
        assertEquals(managementOrigin(valueRegistry), records.get(0).getParameters()[0]);
    }

    @Test
    void otherOriginsAreRejected() {
        given().header("Origin", "http://example.com")
                .get("/resource")
                .then()
                .statusCode(403)
                .header("Access-Control-Allow-Origin", nullValue());
    }

    @Test
    void devUIRejectsManagementOrigin(ValueRegistry valueRegistry) {
        given().header("Origin", "http://localhost:" + valueRegistry.get(HttpServer.LOCAL_BASE_URI).getPort())
                .get("/q/dev-ui/devui-data.js")
                .then()
                .statusCode(200);
        given().header("Origin", managementOrigin(valueRegistry))
                .get("/q/dev-ui/devui-data.js")
                .then()
                .statusCode(403);
    }

    private static String managementOrigin(ValueRegistry valueRegistry) {
        return "http://localhost:" + valueRegistry.get(HttpServer.LOCAL_MANAGEMENT_BASE_URI).getPort();
    }
}
