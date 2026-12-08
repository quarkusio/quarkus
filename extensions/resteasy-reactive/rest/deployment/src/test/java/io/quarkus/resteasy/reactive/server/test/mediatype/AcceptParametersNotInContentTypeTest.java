package io.quarkus.resteasy.reactive.server.test.mediatype;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * The parameters of the media types the client accepts must not end up in the content type of the response:
 * the body is not written with the charset the client asked for, and the response may be cached for other clients.
 */
public class AcceptParametersNotInContentTypeTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(HelloResource.class));

    @Test
    public void testWildcardProduces() {
        assertContentType("/hello/wildcard");
    }

    @Test
    public void testSeveralProduces() {
        assertContentType("/hello/several");
    }

    @Test
    public void testResponse() {
        assertContentType("/hello/response");
    }

    private static void assertContentType(String path) {
        String contentType = RestAssured.given()
                .header("Accept", "text/plain;charset=utf-7;q=0.9;injected=value")
                .get(path)
                .then().statusCode(200)
                .extract().header("Content-Type");
        assertThat(contentType).startsWith("text/plain").doesNotContain("utf-7", "injected", "q=");
    }

    @Path("hello")
    public static class HelloResource {

        @GET
        @Path("wildcard")
        @Produces("*/*")
        public String wildcard() {
            return "hello";
        }

        @GET
        @Path("several")
        @Produces({ "text/plain", "text/html" })
        public String several() {
            return "hello";
        }

        @GET
        @Path("response")
        public Response response() {
            return Response.ok("hello").build();
        }
    }
}
