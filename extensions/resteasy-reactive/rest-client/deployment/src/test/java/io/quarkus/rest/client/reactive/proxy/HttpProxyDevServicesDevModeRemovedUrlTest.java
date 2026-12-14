package io.quarkus.rest.client.reactive.proxy;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.equalTo;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

public class HttpProxyDevServicesDevModeRemovedUrlTest {

    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(RemovedUrlResource.class, RemovedUrlClient.class)
                    .addAsResource(new StringAsset("""
                            quarkus.rest-client.removed-url.url=quarkus://vertx-http/configured
                            quarkus.rest-client.removed-url.enable-local-proxy=true
                            """), "application.properties"));

    @Test
    void reusedProxyForwardsToTheBaseUriOfTheAnnotationOnceTheUrlIsRemoved() {
        when().get("/through-proxy")
                .then()
                .statusCode(200)
                .body(equalTo("configured"));

        TEST.modifyResourceFile("application.properties",
                properties -> properties.replace("quarkus.rest-client.removed-url.url=quarkus://vertx-http/configured\n", ""));

        when().get("/through-proxy")
                .then()
                .statusCode(200)
                .body(equalTo("annotation"));
    }

    @Path("/")
    public static class RemovedUrlResource {

        @RestClient
        RemovedUrlClient client;

        @GET
        @Path("configured/value")
        public String configured() {
            return "configured";
        }

        @GET
        @Path("annotation/value")
        public String annotation() {
            return "annotation";
        }

        @GET
        @Path("through-proxy")
        public String throughProxy() {
            return client.value();
        }
    }

    @RegisterRestClient(configKey = "removed-url", baseUri = "quarkus://vertx-http/annotation")
    public interface RemovedUrlClient {

        @GET
        @Path("value")
        String value();
    }
}
