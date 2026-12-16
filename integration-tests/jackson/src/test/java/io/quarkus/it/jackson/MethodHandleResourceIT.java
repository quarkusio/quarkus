package io.quarkus.it.jackson;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
public class MethodHandleResourceIT extends MethodHandleResourceTest {

    @Test
    public void testJacksonAccessUsesReflection() {
        var response = given()
                .contentType("application/json")
                .body(REQUEST_BODY)
                .when().post("/method-handle")
                .then()
                .statusCode(200)
                .extract().jsonPath();
        assertReflectionBetween(response.getList("creatorInvocationStackTrace"), MethodHandlePojo.class, "create",
                "reflect", "java.lang.reflect.Method.invoke");
        assertReflectionBetween(response.getList("setterInvocationStackTrace"), MethodHandlePojo.class, "setSetterValue",
                "reflect", "java.lang.reflect.Method.invoke");
        assertReflectionBetween(response.getList("serializationInvocationStackTrace"), MethodHandlePojo.class,
                "getSerializationInvocationStackTrace", "reflect", "java.lang.reflect.Method.invoke");
    }

    @Test
    public void testJacksonConstructorUsesReflection() {
        List<String> stack = given()
                .contentType("application/json")
                .body("{\"value\":\"constructor\"}")
                .when().post("/method-handle/constructor")
                .then()
                .statusCode(200)
                .body("value", equalTo("constructor"))
                .extract().jsonPath().getList("invocationStackTrace");
        assertReflectionBetween(stack, MethodHandleResource.ConstructorPojo.class, "<init>", "reflectConstructor",
                "java.lang.reflect.Constructor.newInstance");
    }

    private static void assertReflectionBetween(List<String> stack, Class<?> pojo, String member, String resourceMethod,
            String reflectionFrame) {
        int memberIndex = stack.indexOf(pojo.getName() + "." + member);
        int resourceIndex = stack.indexOf(MethodHandleResource.class.getName() + "." + resourceMethod);
        assertTrue(memberIndex >= 0 && resourceIndex > memberIndex,
                () -> "Expected POJO and resource frames in order: " + stack);
        assertTrue(stack.subList(memberIndex + 1, resourceIndex).contains(reflectionFrame),
                () -> "Expected " + reflectionFrame + " between POJO and resource frames: " + stack);
    }
}
