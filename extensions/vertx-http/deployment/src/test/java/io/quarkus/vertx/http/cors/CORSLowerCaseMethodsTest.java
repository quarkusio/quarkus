package io.quarkus.vertx.http.cors;

import static io.restassured.RestAssured.given;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class CORSLowerCaseMethodsTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(BeanRegisteringRoute.class)
                    .addAsResource(new StringAsset("""
                            quarkus.http.cors.enabled=true
                            quarkus.http.cors.methods=get,post
                            quarkus.http.cors.origins=http://www.quarkus.io
                            """), "application.properties"));

    @Test
    void testLowerCaseMethodAllowedForCrossOriginRequest() {
        given().header("Origin", "http://www.quarkus.io")
                .get("/test").then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", "http://www.quarkus.io")
                .header("Access-Control-Allow-Methods", "GET,POST");
    }

    @Test
    void testLowerCaseMethodInPreflightResponse() {
        given().header("Origin", "http://www.quarkus.io")
                .header("Access-Control-Request-Method", "POST")
                .options("/test").then()
                .statusCode(200)
                .header("Access-Control-Allow-Methods", "GET,POST");
    }
}
