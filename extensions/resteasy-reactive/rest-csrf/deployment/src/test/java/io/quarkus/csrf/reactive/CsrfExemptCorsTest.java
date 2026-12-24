package io.quarkus.csrf.reactive;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

/**
 * Tests that the CORS filter restricts the origins that can send form submissions to an endpoint that does not verify them.
 */
public class CsrfExemptCorsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(TestResource.class))
            .overrideConfigKey("quarkus.http.cors.enabled", "true")
            .overrideConfigKey("quarkus.http.cors.origins", "https://spa.example");

    @Test
    public void onlyConfiguredOriginIsAccepted() {
        postFrom("https://spa.example").statusCode(200).body(equalTo("testName"));
        postFrom("https://attacker.example").statusCode(403);
        postFrom("null").statusCode(403);
    }

    private static ValidatableResponse postFrom(String origin) {
        return given().contentType(ContentType.URLENC).formParam("name", "testName").header("Origin", origin)
                .header("Sec-Fetch-Site", "cross-site").post("/exempt").then();
    }

    @Path("/exempt")
    public static class TestResource {

        @POST
        @CsrfExempt(verifyOrigin = false)
        public String exempt(@FormParam("name") String name) {
            return name;
        }
    }
}
