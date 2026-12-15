package io.quarkus.spring.data.rest.crud;

import static io.restassured.RestAssured.given;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.spring.data.rest.AbstractEntity;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Redeclaring the methods of a repository that is not exported must not export them.
 */
class NotExportedCrudResourceTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(AbstractEntity.class, Record.class, NotExportedRecordsRepository.class)
                    .addAsResource("application.properties")
                    .addAsResource("import.sql"));

    @Test
    void shouldNotList() {
        given().accept("application/json")
                .when().get("/not-exported")
                .then().statusCode(404);
    }

    @Test
    void shouldNotGet() {
        given().accept("application/json")
                .when().get("/not-exported/1")
                .then().statusCode(404);
    }

    @Test
    void shouldNotDelete() {
        given()
                .when().delete("/not-exported/1")
                .then().statusCode(404);
    }
}
