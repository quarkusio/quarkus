package io.quarkus.resteasy.reactive.server.test.providers;

import static io.restassured.RestAssured.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.nio.file.Path;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.ext.Providers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class PathMessageBodyReaderLookupTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(Resource.class));

    @Test
    public void pathReaderIsFound() {
        String body = when().get("/path-reader").then().statusCode(200).extract().asString();
        assertThat(body).isEqualTo("true");
    }

    @jakarta.ws.rs.Path("/path-reader")
    public static class Resource {

        @GET
        public String lookup(@Context Providers providers) {
            return String.valueOf(providers.getMessageBodyReader(Path.class, Path.class, new Annotation[0],
                    MediaType.APPLICATION_OCTET_STREAM_TYPE) != null);
        }
    }
}
