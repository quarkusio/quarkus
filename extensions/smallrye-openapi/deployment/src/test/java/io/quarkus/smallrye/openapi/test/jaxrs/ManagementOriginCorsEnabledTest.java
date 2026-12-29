package io.quarkus.smallrye.openapi.test.jaxrs;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.nullValue;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;
import io.quarkus.value.registry.ValueRegistry;
import io.quarkus.vertx.http.HttpServer;

/**
 * Swagger UI on the management interface can call the application, in addition to the configured origins.
 */
class ManagementOriginCorsEnabledTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(OpenApiResource.class, ResourceBean.class)
                    .addAsResource(new StringAsset("""
                            quarkus.management.enabled=true
                            quarkus.management.port=0
                            quarkus.http.cors.enabled=true
                            quarkus.http.cors.origins=http://allowed.com
                            quarkus.http.cors.methods=GET
                            """), "application.properties"));

    @Test
    void managementOriginIsAllowed(ValueRegistry valueRegistry) {
        String origin = managementOrigin(valueRegistry);
        given().header("Origin", origin)
                .get("/resource")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", origin);
        given().header("Origin", origin)
                .header("Access-Control-Request-Method", "GET")
                .options("/resource")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", origin)
                .header("Access-Control-Allow-Methods", "GET");
    }

    @Test
    void configuredOriginsStillApply() {
        given().header("Origin", "http://allowed.com")
                .get("/resource")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", "http://allowed.com");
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
