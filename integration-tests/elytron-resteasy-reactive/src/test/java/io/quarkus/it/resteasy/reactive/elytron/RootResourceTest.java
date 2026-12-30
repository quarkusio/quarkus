package io.quarkus.it.resteasy.reactive.elytron;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

@QuarkusTest
class RootResourceTest {

    @Test
    void testPost() {
        // This is a regression test in that we had a problem where the Vert.x request was not paused
        // before the authentication filters ran and the post message was thrown away by Vert.x because
        // RESTEasy hadn't registered its request handlers yet.
        given()
                .auth().preemptive().basic("john", Users.password("john"))
                .body("{\"traveller\" : {\"firstName\" : \"John\",\"lastName\" : \"Doe\",\"email\" : \"john.doe@example.com\",\"nationality\" : \"American\",\"address\" : {\"street\" : \"main street\",\"city\" : \"Boston\",\"zipCode\" : \"10005\",\"country\" : \"US\"}}}")
                .contentType(ContentType.TEXT)
                .when()
                .post("/")
                .then()
                .statusCode(200)
                .body(is("post success"));
    }

    @Test
    void testGet() {
        given()
                .auth().preemptive().basic("john", Users.password("john"))
                .when()
                .get("/")
                .then()
                .statusCode(200)
                .body(is("get success"));
    }

    @Test
    void testCustomPermission() {
        // test HTTP policy granting permissions with enabled proactive auth
        given()
                .auth().preemptive().basic("mary", Users.password("mary"))
                .when()
                .get("/manager-permission")
                .then()
                .statusCode(200)
                .body(is("mary"));
        given()
                .auth().preemptive().basic("john", Users.password("john"))
                .when()
                .get("/manager-permission")
                .then()
                .statusCode(403);
    }

    @Test
    void testAuthorizationPolicyMetaAnnotation() {
        // the endpoint is annotated with @ManagersOnly, which is annotated with @AuthorizationPolicy
        given()
                .auth().preemptive().basic("mary", Users.password("mary"))
                .when()
                .get("/managers-only")
                .then()
                .statusCode(200)
                .body(is("mary"));
        given()
                .auth().preemptive().basic("john", Users.password("john"))
                .when()
                .get("/managers-only")
                .then()
                .statusCode(403);
        given()
                .when()
                .get("/managers-only")
                .then()
                .statusCode(401);
    }

    @Test
    void testRolesAllowedConfigExpression() {
        given()
                .auth().preemptive().basic("john", Users.password("john"))
                .when()
                .get("/employee")
                .then()
                .statusCode(200)
                .body(is("john"));
    }

}
