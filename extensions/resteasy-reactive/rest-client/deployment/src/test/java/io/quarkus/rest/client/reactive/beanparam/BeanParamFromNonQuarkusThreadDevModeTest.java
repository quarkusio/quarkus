package io.quarkus.rest.client.reactive.beanparam;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.equalTo;

import java.util.concurrent.CompletableFuture;

import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;


public class BeanParamFromNonQuarkusThreadDevModeTest {

    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(GreetingClient.class, MyBeanParam.class, Resource.class)
                    .addAsResource(
                            new StringAsset(
                                    "quarkus.rest-client.greeting.url=http://${quarkus.http.host}:${quarkus.http.port}\n"),
                            "application.properties"));

    @Test
    void shouldReadBeanParamFieldsFromThreadWithSystemClassLoader() {
        when()
                .get("/call")
                .then()
                .statusCode(200)
                .body(equalTo("secret/foo"));
    }

    @Path("/greet")
    @RegisterRestClient(configKey = "greeting")
    public interface GreetingClient {

        @GET
        String greet(@BeanParam MyBeanParam beanParam);
    }

    public static class MyBeanParam {

        @HeaderParam("X-Api-Key")
        public String apiKey;

        @QueryParam("name")
        private String name;

        public MyBeanParam(String apiKey, String name) {
            this.apiKey = apiKey;
            this.name = name;
        }
    }

    @Path("/")
    public static class Resource {

        @RestClient
        GreetingClient client;

        @GET
        @Path("greet")
        public String greet(@HeaderParam("X-Api-Key") String apiKey, @QueryParam("name") String name) {
            return apiKey + "/" + name;
        }

        @GET
        @Path("call")
        public String call() {
            // the client is created lazily, which needs the Quarkus ClassLoader, so make sure that has already happened
            client.greet(new MyBeanParam("warmup", "warmup"));

            CompletableFuture<String> result = new CompletableFuture<>();
            Thread thread = new Thread(() -> {
                try {
                    result.complete(client.greet(new MyBeanParam("secret", "foo")));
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
