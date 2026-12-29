package io.quarkus.smallrye.openapi.test.jaxrs;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.nullValue;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * The management interface is not an allowed origin, if OpenAPI is not part of it.
 */
class ManagementOriginOpenApiNotOnManagementTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(OpenApiResource.class, ResourceBean.class)
                    .addAsResource(new StringAsset("""
                            quarkus.management.enabled=true
                            quarkus.smallrye-openapi.management.enabled=false
                            """), "application.properties"));

    @Test
    void managementOriginIsNotAllowed() {
        given().header("Origin", "http://localhost:9000")
                .get("/resource")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", nullValue());
    }
}
