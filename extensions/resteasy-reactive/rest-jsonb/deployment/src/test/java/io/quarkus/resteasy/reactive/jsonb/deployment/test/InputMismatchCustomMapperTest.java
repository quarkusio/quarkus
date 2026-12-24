package io.quarkus.resteasy.reactive.jsonb.deployment.test;

import java.util.List;
import java.util.function.Supplier;

import jakarta.json.bind.JsonbException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;

public class InputMismatchCustomMapperTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .setArchiveProducer(new Supplier<>() {
                @Override
                public JavaArchive get() {
                    return ShrinkWrap.create(JavaArchive.class)
                            .addClasses(EchoResource.class, Payload.class, CustomJsonbExceptionMapper.class);
                }
            }).overrideConfigKey("quarkus.rest.exception-mapping.disable-mapper-for",
                    "io.quarkus.resteasy.reactive.jsonb.runtime.mappers.BuiltinJsonParsingExceptionMapper");

    @Test
    public void objectInsteadOfArrayReachesCustomMapper() {
        // the endpoint expects a JSON array but receives a JSON object: the JsonbException
        // must reach the custom mapper instead of being wrapped in a 400 response
        RestAssured.with().contentType(ContentType.JSON).body("{ \"name\": \"cheese\", \"price\": 10 }")
                .post("/echo")
                .then().statusCode(888);
    }

    @Path("echo")
    public static class EchoResource {

        @POST
        @Consumes(MediaType.APPLICATION_JSON)
        public List<Payload> echo(List<Payload> payload) {
            return payload;
        }
    }

    public static class Payload {
        public String name;
        public int price;
    }

    @Provider
    public static class CustomJsonbExceptionMapper implements ExceptionMapper<JsonbException> {

        @Override
        public Response toResponse(JsonbException exception) {
            return Response.status(888).entity("Custom mapper handled: " + exception.getMessage()).build();
        }
    }
}
