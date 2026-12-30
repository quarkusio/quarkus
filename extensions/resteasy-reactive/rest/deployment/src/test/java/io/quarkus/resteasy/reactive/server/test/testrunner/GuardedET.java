package io.quarkus.resteasy.reactive.server.test.testrunner;

import static io.restassured.RestAssured.given;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class GuardedET {

    @Test
    public void testAnonymousRequestIsRejected() {
        given()
                .when().get("/guarded")
                .then()
                .statusCode(403);
    }
}
