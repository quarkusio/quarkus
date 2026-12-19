package io.quarkus.smallrye.openapi.test.jaxrs;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.util.List;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * The links to the management interface must use the same origin that is allowed to call the application.
 */
class ManagementOriginOfLinkTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(OpenApiResource.class, ResourceBean.class)
                    .addAsResource(new StringAsset("""
                            quarkus.management.enabled=true
                            quarkus.management.host=0.0.0.0
                            quarkus.management.port=0
                            """), "application.properties"));

    @Test
    void originOfLinkIsAllowed() {
        List<String> uris = given().accept("application/json")
                .get("/does-not-exist")
                .then()
                .statusCode(404)
                .extract().path("'Additional endpoints'.uri");
        URI uri = URI.create(uris.stream().filter(u -> u.endsWith("/q/openapi")).findFirst().orElseThrow());
        assertEquals("localhost", uri.getHost());
        String origin = uri.getScheme() + "://" + uri.getAuthority();
        given().header("Origin", origin)
                .get("/resource")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", origin);
    }
}
