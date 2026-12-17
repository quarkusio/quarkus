package io.quarkus.smallrye.health.test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * Health endpoints that are excluded from the management interface are served by the main HTTP server.
 */
class NotFoundPageHealthNotOnManagementInterfaceTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.http.root-path=/app
                    quarkus.management.enabled=true
                    quarkus.management.port=0
                    quarkus.smallrye-health.management.enabled=false
                    """), "application.properties"));

    @Test
    void healthEndpointsUseMainServer() {
        given().accept("application/json")
                .basePath("/")
                .get("/app/does-not-exist")
                .then()
                .statusCode(404)
                .body("'Additional endpoints'.uri", hasItem("http://localhost:8080/app/q/health"));
        given().basePath("/").get("/app/q/health").then().statusCode(200);
        // The health UI must call the health endpoint of the server that it is served from
        given().basePath("/").get("/app/q/health-ui/healthui.js").then().statusCode(200)
                .body(containsString("/app/q/health"));
    }
}
