package io.quarkus.it.jackson;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class NumberParsingTest {
    @Test
    void parsesLongSignificandsExponentsAndNegativeZero() {
        // The decimal skips one eight-zero block, then must stop skipping at the first nonzero fractional digit.
        given().contentType("text/plain").body("""
                [1.2345678901234567,-1.2345678901234567e-150,-0.0,
                 123456789012345678901234567890.0000000012345678901234567890]
                """)
                .when().post("/number-parsing")
                .then().statusCode(200)
                .body(equalTo(bits(1.2345678901234567) + ":" + bits(-1.2345678901234567e-150)
                        + ":8000000000000000:123456789012345678901234567890.0000000012345678901234567890"));
    }

    private static String bits(double value) {
        return Long.toHexString(Double.doubleToRawLongBits(value));
    }
}
