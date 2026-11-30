package io.quarkus.resteasy.reactive.server.test.encoded;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Encoded;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.MatrixParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * {@code @Encoded} disables the decoding of the parameter when placed on the parameter, and of all the parameters
 * when placed on the resource method or on the resource class. The raw value sent is {@code a%2Cb}, decoded it is
 * {@code a,b}.
 */
public class EncodedTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(NotEncodedResource.class, ParameterEncodedResource.class,
                    MethodEncodedResource.class, ClassEncodedResource.class, InterfaceEncodedApi.class,
                    InterfaceEncodedResource.class));

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = { "/not-encoded;a,b", "/parameter-encoded;a%2Cb", "/method-encoded;a%2Cb",
            "/class-encoded;a%2Cb" })
    void queryParam(String path, String expected) {
        given().urlEncodingEnabled(false).get(path + "/query?value=a%2Cb")
                .then().statusCode(200).body(equalTo(expected));
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = { "/not-encoded;a,b", "/parameter-encoded;a%2Cb", "/method-encoded;a%2Cb",
            "/class-encoded;a%2Cb" })
    void pathParam(String path, String expected) {
        given().urlEncodingEnabled(false).get(path + "/path/a%2Cb")
                .then().statusCode(200).body(equalTo(expected));
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = { "/not-encoded;a,b", "/parameter-encoded;a%2Cb", "/method-encoded;a%2Cb",
            "/class-encoded;a%2Cb" })
    void matrixParam(String path, String expected) {
        given().urlEncodingEnabled(false).get(path + "/matrix;value=a%2Cb")
                .then().statusCode(200).body(equalTo(expected));
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = { "/not-encoded;a,b", "/parameter-encoded;a%2Cb", "/method-encoded;a%2Cb",
            "/class-encoded;a%2Cb" })
    void formParam(String path, String expected) {
        given().urlEncodingEnabled(false).contentType("application/x-www-form-urlencoded").body("value=a%2Cb")
                .post(path + "/form")
                .then().statusCode(200).body(equalTo(expected));
    }

    @Test
    void encodedOnParameterDoesNotAffectOtherParameters() {
        given().urlEncodingEnabled(false).get("/parameter-encoded/siblings?encoded=a%2Cb&decoded=a%2Cb")
                .then().statusCode(200).body(equalTo("a%2Cb,a,b"));
    }

    @Test
    void encodedOnMethodDoesNotAffectOtherMethods() {
        given().urlEncodingEnabled(false).get("/method-encoded/other?value=a%2Cb")
                .then().statusCode(200).body(equalTo("a,b"));
    }

    @Test
    void encodedOnInterfaceMethod() {
        given().urlEncodingEnabled(false).get("/interface-encoded/query?value=a%2Cb")
                .then().statusCode(200).body(equalTo("a%2Cb"));
    }

    @Path("not-encoded")
    public static class NotEncodedResource {

        @GET
        @Path("query")
        public String query(@QueryParam("value") String value) {
            return value;
        }

        @GET
        @Path("path/{value}")
        public String path(@PathParam("value") String value) {
            return value;
        }

        @GET
        @Path("matrix")
        public String matrix(@MatrixParam("value") String value) {
            return value;
        }

        @POST
        @Path("form")
        @Consumes("application/x-www-form-urlencoded")
        public String form(@FormParam("value") String value) {
            return value;
        }
    }

    @Path("parameter-encoded")
    public static class ParameterEncodedResource {

        @GET
        @Path("query")
        public String query(@Encoded @QueryParam("value") String value) {
            return value;
        }

        @GET
        @Path("path/{value}")
        public String path(@Encoded @PathParam("value") String value) {
            return value;
        }

        @GET
        @Path("matrix")
        public String matrix(@Encoded @MatrixParam("value") String value) {
            return value;
        }

        @POST
        @Path("form")
        @Consumes("application/x-www-form-urlencoded")
        public String form(@Encoded @FormParam("value") String value) {
            return value;
        }

        @GET
        @Path("siblings")
        public String siblings(@Encoded @QueryParam("encoded") String encoded, @QueryParam("decoded") String decoded) {
            return encoded + "," + decoded;
        }
    }

    @Path("method-encoded")
    public static class MethodEncodedResource {

        @GET
        @Path("query")
        @Encoded
        public String query(@QueryParam("value") String value) {
            return value;
        }

        @GET
        @Path("path/{value}")
        @Encoded
        public String path(@PathParam("value") String value) {
            return value;
        }

        @GET
        @Path("matrix")
        @Encoded
        public String matrix(@MatrixParam("value") String value) {
            return value;
        }

        @POST
        @Path("form")
        @Consumes("application/x-www-form-urlencoded")
        @Encoded
        public String form(@FormParam("value") String value) {
            return value;
        }

        @GET
        @Path("other")
        public String other(@QueryParam("value") String value) {
            return value;
        }
    }

    @Encoded
    @Path("class-encoded")
    public static class ClassEncodedResource {

        @GET
        @Path("query")
        public String query(@QueryParam("value") String value) {
            return value;
        }

        @GET
        @Path("path/{value}")
        public String path(@PathParam("value") String value) {
            return value;
        }

        @GET
        @Path("matrix")
        public String matrix(@MatrixParam("value") String value) {
            return value;
        }

        @POST
        @Path("form")
        @Consumes("application/x-www-form-urlencoded")
        public String form(@FormParam("value") String value) {
            return value;
        }
    }

    @Path("interface-encoded")
    public interface InterfaceEncodedApi {

        @GET
        @Path("query")
        @Encoded
        String query(@QueryParam("value") String value);
    }

    public static class InterfaceEncodedResource implements InterfaceEncodedApi {

        @Override
        public String query(String value) {
            return value;
        }
    }
}
