package io.quarkus.it.resteasy.jackson;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.equalTo;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AsyncFileResourceTest {

    @Test
    void roundTrip() {
        given()
                .contentType("text/plain")
                .body("hello from an AsyncFile")
                .post("/async-file")
                .then()
                .statusCode(200)
                .body(equalTo("hello from an AsyncFile"));
    }
}
