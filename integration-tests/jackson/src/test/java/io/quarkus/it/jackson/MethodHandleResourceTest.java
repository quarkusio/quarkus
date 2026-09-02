package io.quarkus.it.jackson;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class MethodHandleResourceTest {

    protected static final String REQUEST_BODY = """
            {
              "creatorValue": "creator",
              "fieldValue": "field",
              "setterValue": "setter"
            }
            """;

    @Test
    public void testReflectionBasedSerializationAndDeserialization() {
        given()
                .contentType("application/json")
                .body(REQUEST_BODY)
                .when().post("/method-handle")
                .then()
                .statusCode(200)
                .body("creatorValue", equalTo("creator"))
                .body("fieldValue", equalTo("field"))
                .body("setterValue", equalTo("setter"));
    }

    @Test
    public void testGetterInvocationTargetExceptionWithoutCause() {
        given()
                .when().post("/method-handle/getter-exception")
                .then()
                .statusCode(200)
                .body(equalTo("java.lang.reflect.InvocationTargetException: getter failure"));
    }

    @Test
    public void testSetterInvocationTargetExceptionUnwrapsTarget() {
        given()
                .contentType("application/json")
                .body("{\"value\":\"setter\"}")
                .when().post("/method-handle/setter-exception")
                .then()
                .statusCode(200)
                .body(equalTo("java.io.IOException: setter failure"));
    }
}
