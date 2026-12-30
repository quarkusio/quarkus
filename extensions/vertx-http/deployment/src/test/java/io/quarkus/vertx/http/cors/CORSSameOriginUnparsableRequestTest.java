package io.quarkus.vertx.http.cors;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.nullValue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * A request whose {@code Host} header is not a host name cannot be compared with its origin: it is a request from
 * another origin, not a server error.
 */
class CORSSameOriginUnparsableRequestTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(BeanRegisteringRoute.class))
            .overrideConfigKey("quarkus.http.cors.enabled", "true");

    @Test
    void hostHeaderWhichIsNotAHostName() {
        given().header("Origin", "http://externalhost:8081")
                .header("Host", "local_host:8081")
                .get("/test").then()
                .statusCode(403)
                .header("Access-Control-Allow-Origin", nullValue());
    }

    @Test
    void hostHeaderWhichIsNotAHostNameWithTheSameOrigin() {
        given().header("Origin", "http://local_host:8081")
                .header("Host", "local_host:8081")
                .get("/test").then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", "http://local_host:8081");
    }

    @Test
    void sameOrigin() {
        String origin = "http://localhost:8081";
        given().header("Origin", origin)
                .get("/test").then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", origin);
    }

    @Test
    void otherOrigin() {
        given().header("Origin", "http://externalhost:8081")
                .get("/test").then()
                .statusCode(403)
                .header("Access-Control-Allow-Origin", nullValue());
    }
}
