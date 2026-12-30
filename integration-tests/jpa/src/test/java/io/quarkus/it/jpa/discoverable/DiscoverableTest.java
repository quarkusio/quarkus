package io.quarkus.it.jpa.discoverable;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.core.Is.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

/**
 * Tests that metadata declared on non-entity classes through discoverable annotations
 * (Jakarta Persistence 4 {@code @Discoverable}) is taken into account, in particular in native mode,
 * where classes referenced by the annotations must be accessible reflectively.
 */
@QuarkusTest
public class DiscoverableTest {

    @Test
    public void namedQuery() {
        given().when().get("/jpa-test/discoverable/named-query").then()
                .statusCode(200)
                .body(is("named-query"));
    }

    @Test
    public void queryDeclaredInSubpackage() {
        given().when().get("/jpa-test/discoverable/package-query").then()
                .statusCode(200)
                .body(is("1"));
    }

    @Test
    public void sequenceGenerator() {
        String id = given().when().get("/jpa-test/discoverable/sequence-generator").then()
                .statusCode(200)
                .extract().asString();
        assertThat(Long.parseLong(id)).isGreaterThanOrEqualTo(DiscoverableHolders.SEQUENCE_INITIAL_VALUE);
    }

    @Test
    public void converterRegistration() {
        given().when().get("/jpa-test/discoverable/converter-registration").then()
                .statusCode(200)
                .body(is("sku:1"));
    }

    @Test
    public void javaTypeRegistration() {
        given().when().get("/jpa-test/discoverable/java-type-registration").then()
                .statusCode(200)
                .body(is("isbn:2"));
    }

    @Test
    public void typeRegistration() {
        given().when().get("/jpa-test/discoverable/type-registration").then()
                .statusCode(200)
                .body(is("barcode:3"));
    }

    @Test
    public void compositeTypeRegistration() {
        given().when().get("/jpa-test/discoverable/composite-type-registration").then()
                .statusCode(200)
                .body(is("4-5"));
    }

    @Test
    public void embeddableInstantiatorRegistration() {
        given().when().get("/jpa-test/discoverable/embeddable-instantiator-registration").then()
                .statusCode(200)
                .body(is("6x7;createdByCustomInstantiator=true"));
    }

    @Test
    public void customAnnotation() {
        given().when().get("/jpa-test/discoverable/custom-annotation").then()
                .statusCode(200)
                .body(is("true"));
    }
}
