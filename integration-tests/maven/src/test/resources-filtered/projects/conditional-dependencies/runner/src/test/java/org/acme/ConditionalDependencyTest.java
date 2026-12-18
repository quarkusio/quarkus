package org.acme;

import static org.hamcrest.CoreMatchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

@QuarkusTest
public class ConditionalDependencyTest {

    @Test
    void testOnlyConditionalDependencyIsActive() {
        RestAssured.when().get("/hello/ext-e").then()
                .statusCode(200)
                .body(is("true"));
    }
}
