package io.quarkus.vertx.http.cors;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.nullValue;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.deployment.AllowManagementOriginBuildItem;

/**
 * An extension can only allow the origin of the management interface in dev mode.
 */
class ManagementOriginNotAllowedOutsideDevModeTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(BeanRegisteringRoute.class)
                    .addAsResource(new StringAsset("""
                            quarkus.management.enabled=true
                            """), "application.properties"))
            .addBuildChainCustomizer(buildChainBuilder -> buildChainBuilder.addBuildStep(new BuildStep() {
                @Override
                public void execute(BuildContext context) {
                    context.produce(new AllowManagementOriginBuildItem());
                }
            }).produces(AllowManagementOriginBuildItem.class).build());

    @Test
    void managementOriginIsNotAllowed() {
        given().header("Origin", "http://localhost:9001")
                .get("/test")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", nullValue());
    }

    @Test
    void corsIsNotEnabled() {
        // the CORS filter would reject an origin that is not allowed
        given().header("Origin", "http://example.com")
                .get("/test")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", nullValue());
    }
}
