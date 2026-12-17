package io.quarkus.smallrye.health.test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasItem;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;
import io.quarkus.value.registry.ValueRegistry;
import io.quarkus.vertx.http.HttpServer;

/**
 * The not found page must show the port that the management interface is bound to, which is only known at runtime.
 */
class NotFoundPageManagementUrlTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.management.enabled=true
                    quarkus.management.port=0
                    quarkus.management.root-path=/management
                    """), "application.properties"));

    @Test
    void managementEndpointsUseRuntimePort(ValueRegistry valueRegistry) {
        int port = valueRegistry.get(HttpServer.LOCAL_MANAGEMENT_BASE_URI).getPort();

        given().accept("application/json")
                .get("/does-not-exist")
                .then()
                .statusCode(404)
                .body("'Additional endpoints'.uri", hasItem("http://localhost:" + port + "/management/health"));
        given().get("http://localhost:" + port + "/management/health").then().statusCode(200);
    }
}
