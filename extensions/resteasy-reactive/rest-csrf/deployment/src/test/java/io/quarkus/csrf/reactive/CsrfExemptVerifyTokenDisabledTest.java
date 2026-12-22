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
import io.restassured.specification.RequestSpecification;

/**
 * Tests {@link CsrfExempt} when the token verification in the filter is disabled and the filter only requires the CSRF cookie.
 */
public class CsrfExemptVerifyTokenDisabledTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(TestResource.class))
            .overrideRuntimeConfigKey("quarkus.rest-csrf.verify-token", "false");

    @Test
    public void exemptEndpointRequiresCsrfCookieOnlyIfRequestHasCookies() {
        form().post("/exempt").then().statusCode(200).body(equalTo("testName"));
        form().cookie("session", "123").post("/exempt").then().statusCode(400);
    }

    @Test
    public void otherEndpointsStillRequireCsrfCookie() {
        form().post("/protected").then().statusCode(400);
    }

    private static RequestSpecification form() {
        return given().contentType(ContentType.URLENC).formParam("name", "testName");
    }

    @Path("/")
    public static class TestResource {

        @POST
        @Path("/exempt")
        @CsrfExempt
        public String exempt(@FormParam("name") String name) {
            return name;
        }

        @POST
        @Path("/protected")
        public String notExempt(@FormParam("name") String name) {
            return name;
        }
    }
}
