package io.quarkus.rest.client.reactive;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.equalTo;

import java.util.concurrent.CompletableFuture;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * In dev mode, a thread that Quarkus does not manage can have the system ClassLoader as its context ClassLoader, which
 * cannot see the application classes or its configuration. As of Java 25, this is the case for the threads of the common
 * {@link java.util.concurrent.ForkJoinPool}. The client is created lazily, so the first call to it can happen on such a
 * thread.
 */
public class ClientCreationFromNonQuarkusThreadDevModeTest {

    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(GreetingClient.class, Resource.class)
                    .addAsResource(
                            new StringAsset(
                                    "quarkus.rest-client.greeting.url=http://${quarkus.http.host}:${quarkus.http.port}\n"),
                            "application.properties"));

    @Test
    void shouldCreateClientFromThreadWithSystemClassLoader() {
        when()
                .get("/call")
                .then()
                .statusCode(200)
                .body(equalTo("hello"));
    }

    @Path("/greet")
    @RegisterRestClient(configKey = "greeting")
    public interface GreetingClient {

        @GET
        String greet();
    }

    @Path("/")
    public static class Resource {

        @RestClient
        GreetingClient client;

        @GET
        @Path("greet")
        public String greet() {
            return "hello";
        }

        @GET
        @Path("call")
        public String call() {
            CompletableFuture<String> result = new CompletableFuture<>();
            Thread thread = new Thread(() -> {
                try {
                    result.complete(client.greet());
                } catch (Throwable t) {
                    result.completeExceptionally(t);
                }
            });
            thread.setContextClassLoader(ClassLoader.getSystemClassLoader());
            thread.start();
            return result.join();
        }
    }
}
