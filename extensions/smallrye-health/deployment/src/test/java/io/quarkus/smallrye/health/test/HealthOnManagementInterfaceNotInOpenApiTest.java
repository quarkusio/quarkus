package io.quarkus.smallrye.health.test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * The OpenAPI document describes the main HTTP server, so it must not include the health endpoints if they are exposed
 * on the management interface.
 */
class HealthOnManagementInterfaceNotInOpenApiTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(BasicHealthCheck.class, OpenApiRoute.class))
            .overrideConfigKey("quarkus.management.enabled", "true")
            .overrideConfigKey("quarkus.smallrye-health.management.enabled", "true")
            .overrideConfigKey("quarkus.smallrye-health.openapi.included", "true")
            .overrideConfigKey("quarkus.smallrye-openapi.management.enabled", "false");

    @Test
    void healthEndpointsAreNotInOpenApiDocument() {
        given().accept("application/json")
                .get("/q/openapi")
                .then()
                .statusCode(200)
                .body("paths", hasKey("/resource"))
                .body("paths", not(hasKey("/q/health")))
                .body("paths", not(hasKey("/q/health/live")))
                .body("paths", not(hasKey("/q/health/ready")))
                .body("paths", not(hasKey("/q/health/started")));
    }

    @Test
    void healthEndpointsAreOnManagementInterface() {
        given().get("http://localhost:9001/q/health/live").then().statusCode(200);
        given().get("/q/health/live").then().statusCode(404);
    }
}
