package io.quarkus.it.data.hibernate.compatibility;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class PanacheCompatibilityTest {
    @AfterEach
    public void clearEntities() {
        given().delete("/compatibility/panache").then().statusCode(204);
    }

    @Test
    public void blockingRepositoriesCoexist() {
        int panacheId = given().contentType("text/plain").body("from-panache")
                .post("/compatibility/panache/blocking")
                .then().statusCode(200)
                .body("id", greaterThan(0)).body("name", is("from-panache-updated"))
                .extract().path("id");

        int dataId = given().contentType("text/plain").body("from-data")
                .post("/compatibility/data/blocking")
                .then().statusCode(200)
                .body("id", greaterThan(0)).body("name", is("from-data-updated"))
                .extract().path("id");

        // Both entity mappings must return both committed rows from the shared table.
        given().get("/compatibility/panache/blocking")
                .then().statusCode(200).body("", containsInAnyOrder(
                        Map.of("id", panacheId, "name", "from-panache-updated"),
                        Map.of("id", dataId, "name", "from-data-updated")));
        given().get("/compatibility/data/blocking")
                .then().statusCode(200).body("", containsInAnyOrder(
                        Map.of("id", panacheId, "name", "from-panache-updated"),
                        Map.of("id", dataId, "name", "from-data-updated")));
    }

    @Test
    public void reactiveRepositoriesCoexist() {
        int panacheId = given().contentType("text/plain").body("from-panache")
                .post("/compatibility/panache/reactive")
                .then().statusCode(200)
                .body("id", greaterThan(0))
                .body("name", is("from-panache"))
                .extract().path("id");

        int dataId = given().contentType("text/plain").body("from-data")
                .post("/compatibility/data/reactive")
                .then().statusCode(200)
                .body("id", greaterThan(0))
                .body("name", is("from-data"))
                .extract().path("id");

        // Both entity mappings must return both committed rows from the shared table.
        given().get("/compatibility/panache/reactive")
                .then().statusCode(200).body("", containsInAnyOrder(
                        Map.of("id", panacheId, "name", "from-panache"),
                        Map.of("id", dataId, "name", "from-data")));
        given().get("/compatibility/data/reactive")
                .then().statusCode(200).body("", containsInAnyOrder(
                        Map.of("id", panacheId, "name", "from-panache"),
                        Map.of("id", dataId, "name", "from-data")));
    }
}
