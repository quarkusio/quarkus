package io.quarkus.resteasy.reactive.jsonb.deployment.test;

import java.util.function.Supplier;

import jakarta.json.JsonException;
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

public class MalformedInputWithDisabledBuiltInMapperTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .setArchiveProducer(new Supplier<>() {
                @Override
                public JavaArchive get() {
                    return ShrinkWrap.create(JavaArchive.class)
                            .addClasses(EchoResource.class, Payload.class, CustomJsonExceptionMapper.class);
                }
            }).overrideConfigKey("quarkus.rest.exception-mapping.disable-mapper-for",
                    "io.quarkus.resteasy.reactive.jsonb.runtime.mappers.BuiltinJsonParsingExceptionMapper");

    @Test
    public void test() {
        RestAssured.with().contentType(ContentType.JSON).body("{ \"name\": \"cheese\" \"price\": 10 }")
                .post("/echo")
                .then().statusCode(888);
    }

    @Path("echo")
    public static class EchoResource {

        @POST
        @Consumes(MediaType.APPLICATION_JSON)
        public Payload echo(Payload payload) {
            return payload;
        }
    }

    public static class Payload {
        public String name;
        public int price;
    }

    @Provider
    public static class CustomJsonExceptionMapper implements ExceptionMapper<JsonException> {

        @Override
        public Response toResponse(JsonException exception) {
            return Response.status(888).entity("Custom mapper handled: " + exception.getMessage()).build();
        }
    }
}
