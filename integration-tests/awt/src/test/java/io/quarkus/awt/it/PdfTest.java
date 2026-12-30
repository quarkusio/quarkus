package io.quarkus.awt.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class PdfTest {

    @Test
    public void readsUnencryptedPdfWithoutBouncyCastle() {
        given().when().get("/pdf").then().statusCode(200).body(is("1"));
    }
}
