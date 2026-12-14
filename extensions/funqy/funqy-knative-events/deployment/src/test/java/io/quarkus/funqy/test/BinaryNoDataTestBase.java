package io.quarkus.funqy.test;

import static io.quarkus.funqy.test.NoDataCloudEvents.NO_DATA;
import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;

import io.restassured.RestAssured;
import io.restassured.specification.RequestSpecification;

/**
 * A binary-mode CloudEvent without a body has no data.
 */
public abstract class BinaryNoDataTestBase {

    @Test
    public void testByteArrayData() {
        binaryEvent("no-data-bytes")
                .contentType("application/octet-stream")
                .post("/")
                .then()
                .statusCode(200)
                .body(equalTo("\"" + NO_DATA + "\""));
    }

    @Test
    public void testByteArrayDataWithBody() {
        binaryEvent("no-data-bytes")
                .contentType("application/octet-stream")
                .body(new byte[] { 1, 2, 3 })
                .post("/")
                .then()
                .statusCode(200)
                .body(equalTo("\"3 bytes\""));
    }

    @Test
    public void testJsonData() {
        binaryEvent("no-data-bean")
                .contentType("application/json")
                .post("/")
                .then()
                .statusCode(200)
                .body(equalTo("\"" + NO_DATA + "\""));
    }

    @Test
    public void testDataWithoutContentType() {
        binaryEvent("no-data-bean")
                .noContentType()
                .post("/")
                .then()
                .statusCode(200)
                .body(equalTo("\"" + NO_DATA + "\""));
    }

    @Test
    public void testUnwrappedData() {
        binaryEvent("no-data-unwrapped")
                .contentType("application/json")
                .post("/")
                .then()
                .statusCode(200)
                .body(equalTo("\"" + NO_DATA + "\""));
    }

    @Test
    public void testGet() {
        binaryEvent("no-data-unwrapped")
                .contentType("application/json")
                .get("/")
                .then()
                .statusCode(200)
                .body(equalTo("\"" + NO_DATA + "\""));
    }

    private static RequestSpecification binaryEvent(String type) {
        return RestAssured.given()
                .header("ce-id", "test-id")
                .header("ce-specversion", "1.0")
                .header("ce-source", "test-source")
                .header("ce-type", type);
    }
}
