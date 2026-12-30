package io.quarkus.csrf.reactive;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.equalTo;

import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;

public class CsrfExemptTest {

    private static final String COOKIE_NAME = "csrf-token";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(MethodResource.class, ClassResource.class, SubResource.class,
                    AnyOriginResource.class, AnnotatedInterface.class,
                    AnnotatedInterfaceResource.class, PlainInterface.class, PlainInterfaceResource.class));

    @ParameterizedTest
    @ValueSource(strings = { "/method/exempt", "/class", "/annotated-interface", "/plain-interface/exempt" })
    public void exemptEndpointAcceptsRequestWithoutToken(String path) {
        form().post(path).then().statusCode(200).body(equalTo("testName"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/method/protected", "/plain-interface/protected" })
    public void otherEndpointsStillRequireToken(String path) {
        form().post(path).then().statusCode(400);
    }

    @Test
    public void exemptEndpointAcceptsRequestWithoutBody() {
        when().post("/method/exempt-no-body").then().statusCode(200).body(equalTo("no body"));
    }

    @Test
    public void anyCookieMakesTokenRequired() {
        form().cookie("session", "123").post("/method/exempt").then().statusCode(400);

        String token = when().get("/method/exempt").then().statusCode(200).extract().cookie(COOKIE_NAME);
        form().cookie(COOKIE_NAME, token).post("/method/exempt").then().statusCode(400);
        form().cookie(COOKIE_NAME, token).formParam(COOKIE_NAME, "WRONG").post("/method/exempt").then().statusCode(400);
        form().cookie("session", "123").cookie(COOKIE_NAME, token).formParam(COOKIE_NAME, token).post("/method/exempt")
                .then().statusCode(200).body(equalTo("testName"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://attacker.example", "http://localhost:1", "null" })
    public void crossOriginRequestIsRejected(String origin) {
        form().header("Origin", origin).post("/method/exempt").then().statusCode(400);
    }

    @Test
    public void crossSiteRequestIsRejected() {
        form().header("Sec-Fetch-Site", "cross-site").post("/method/exempt").then().statusCode(400);
    }

    @Test
    public void sameOriginRequestIsAccepted() {
        form().header("Origin", "http://localhost:" + RestAssured.port).header("Sec-Fetch-Site", "same-origin")
                .post("/method/exempt").then().statusCode(200).body(equalTo("testName"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "same-site", "none" })
    public void otherFetchSitesAreAccepted(String fetchSite) {
        form().header("Sec-Fetch-Site", fetchSite).post("/method/exempt").then().statusCode(200).body(equalTo("testName"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "Basic YWxpY2U6YWxpY2U=", "Bearer token" })
    public void authorizationHeaderIsAccepted(String authorization) {
        form().header("Authorization", authorization).post("/method/exempt").then().statusCode(200).body(equalTo("testName"));
    }

    @Test
    public void exemptEndpointAcceptsOtherMediaTypes() {
        given().multiPart("name", "testName").post("/method/exempt").then().statusCode(200).body(equalTo("testName"));
        given().contentType(ContentType.JSON).body("{}").post("/method/exempt-no-body").then().statusCode(200)
                .body(equalTo("no body"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/method/exempt/", "/method/exempt;x=y" })
    public void exemptionDependsOnMatchedMethod(String path) {
        form().urlEncodingEnabled(false).post(path).then().statusCode(200).body(equalTo("testName"));
    }

    @Test
    public void subResourceMustBeExemptedItself() {
        form().post("/class/sub/protected").then().statusCode(400);
        form().post("/class/sub/exempt").then().statusCode(200).body(equalTo("testName"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/any-origin/method", "/any-origin/class" })
    public void originCheckCanBeDisabledPerEndpoint(String path) {
        crossOrigin().post(path).then().statusCode(200).body(equalTo("testName"));
        crossOrigin().header("Authorization", "Bearer token").post(path).then().statusCode(200).body(equalTo("testName"));
        crossOrigin().cookie("session", "123").post(path).then().statusCode(400);
    }

    @Test
    public void methodAnnotationOverridesClassAnnotation() {
        crossOrigin().post("/any-origin/verified").then().statusCode(400);
        form().post("/any-origin/verified").then().statusCode(200).body(equalTo("testName"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "Basic YWxpY2U6YWxpY2U=", "basic YWxpY2U6YWxpY2U=" })
    public void originIsAlwaysCheckedForBasicCredentials(String authorization) {
        crossOrigin().header("Authorization", authorization).post("/any-origin/method").then().statusCode(400);
        form().header("Authorization", authorization).post("/any-origin/method").then().statusCode(200)
                .body(equalTo("testName"));
    }

    private static RequestSpecification crossOrigin() {
        return form().header("Origin", "https://spa.example").header("Sec-Fetch-Site", "cross-site");
    }

    private static RequestSpecification form() {
        return given().contentType(ContentType.URLENC).formParam("name", "testName");
    }

    @Path("/method")
    public static class MethodResource {

        @GET
        @Path("/exempt")
        @CsrfExempt
        public String get() {
            return "get";
        }

        @POST
        @Path("/exempt")
        @CsrfExempt
        public String exempt(@FormParam("name") String name) {
            return name;
        }

        @POST
        @Path("/exempt-no-body")
        @CsrfExempt
        public String exemptNoBody() {
            return "no body";
        }

        @POST
        @Path("/protected")
        public String notExempt(@FormParam("name") String name) {
            return name;
        }
    }

    @Path("/class")
    @CsrfExempt
    public static class ClassResource {

        @POST
        public String exempt(@FormParam("name") String name) {
            return name;
        }

        @Path("/sub")
        public SubResource subResource() {
            return new SubResource();
        }
    }

    public static class SubResource {

        @POST
        @Path("/protected")
        public String notExempt(@FormParam("name") String name) {
            return name;
        }

        @POST
        @Path("/exempt")
        @CsrfExempt
        public String exempt(@FormParam("name") String name) {
            return name;
        }
    }

    @Path("/any-origin")
    @CsrfExempt(verifyOrigin = false)
    public static class AnyOriginResource {

        @POST
        @Path("/class")
        public String exemptByClass(@FormParam("name") String name) {
            return name;
        }

        @POST
        @Path("/method")
        @CsrfExempt(verifyOrigin = false)
        public String exemptByMethod(@FormParam("name") String name) {
            return name;
        }

        @POST
        @Path("/verified")
        @CsrfExempt
        public String verified(@FormParam("name") String name) {
            return name;
        }
    }

    @Path("/annotated-interface")
    @CsrfExempt
    public interface AnnotatedInterface {

        @POST
        String exempt(@FormParam("name") String name);
    }

    public static class AnnotatedInterfaceResource implements AnnotatedInterface {

        @Override
        public String exempt(String name) {
            return name;
        }
    }

    @Path("/plain-interface")
    public interface PlainInterface {

        @POST
        @Path("/exempt")
        String exempt(@FormParam("name") String name);

        @POST
        @Path("/protected")
        String notExempt(@FormParam("name") String name);
    }

    public static class PlainInterfaceResource implements PlainInterface {

        @Override
        @CsrfExempt
        public String exempt(String name) {
            return name;
        }

        @Override
        public String notExempt(String name) {
            return name;
        }
    }
}
