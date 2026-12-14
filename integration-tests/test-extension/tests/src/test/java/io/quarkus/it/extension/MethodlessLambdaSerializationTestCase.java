package io.quarkus.it.extension;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class MethodlessLambdaSerializationTestCase {

    @Test
    public void testMethodlessLambdaSerializationRoundTrip() {
        when().get("/core/lambda/methodless").then()
                .body(is("SUCCESS_METHODLESS"));
    }
}
