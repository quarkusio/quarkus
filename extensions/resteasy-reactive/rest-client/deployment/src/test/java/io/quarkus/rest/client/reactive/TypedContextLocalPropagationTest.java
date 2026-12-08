package io.quarkus.rest.client.reactive;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.is;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import io.vertx.core.internal.VertxBootstrap;
import io.vertx.core.spi.VertxServiceProvider;
import io.vertx.core.spi.context.storage.ContextLocal;

public class TypedContextLocalPropagationTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Resource.class, Client.class, TypedLocal.class)
                    .addAsServiceProvider(VertxServiceProvider.class, TypedLocal.class))
            .overrideRuntimeConfigKey("quarkus.rest-client.client.url",
                    "http://localhost:${quarkus.http.test-port:8081}");

    @Test
    void typedContextLocalSurvivesReactiveRestCall() {
        when().get("test/typed-local")
                .then()
                .statusCode(200)
                .body(is("hello"));
    }

    /**
     * Registers a typed ContextLocal before Vert.x initialises its context-locals array.
     * Must be a VertxServiceProvider so the static field is initialized at Vert.x boot time.
     */
    public static class TypedLocal implements VertxServiceProvider {

        public static final ContextLocal<String> LOCAL = ContextLocal.registerLocal(String.class);

        @Override
        public void init(VertxBootstrap builder) {
            LOCAL.hashCode(); // ensure static field is initialized
        }
    }

    @Path("test")
    public static class Resource {

        @RestClient
        Client client;

        @GET
        @Path("typed-local")
        public Uni<String> typedLocal() {
            TypedLocal.LOCAL.put(Vertx.currentContext(), "hello");
            return client.getUni().map(ignored -> {
                String value = TypedLocal.LOCAL.get(Vertx.currentContext());
                return value != null ? value : "lost";
            });
        }

        @GET
        @Path("toClient")
        public String toClient() {
            return "ok";
        }
    }

    @Path("test")
    @RegisterRestClient(configKey = "client")
    public interface Client {

        @GET
        @Path("toClient")
        Uni<String> getUni();
    }
}
