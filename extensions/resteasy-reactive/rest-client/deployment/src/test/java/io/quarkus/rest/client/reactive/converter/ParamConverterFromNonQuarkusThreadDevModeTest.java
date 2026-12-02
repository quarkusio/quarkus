package io.quarkus.rest.client.reactive.converter;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.equalTo;

import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import jakarta.ws.rs.CookieParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.ext.ParamConverter;
import jakarta.ws.rs.ext.ParamConverterProvider;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

public class ParamConverterFromNonQuarkusThreadDevModeTest {

    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(GreetingClient.class, Kind.class, KindParamConverterProvider.class, KindParamConverter.class,
                            Resource.class)
                    .addAsResource(
                            new StringAsset(
                                    "quarkus.rest-client.greeting.url=http://${quarkus.http.host}:${quarkus.http.port}\n"),
                            "application.properties"));

    @Test
    void shouldConvertParamsFromThreadWithSystemClassLoader() {
        when()
                .get("/call")
                .then()
                .statusCode(200)
                .body(equalTo("path/query1,query2/header/cookie"));
    }

    @Path("/greet")
    @RegisterRestClient(configKey = "greeting")
    @RegisterProvider(KindParamConverterProvider.class)
    public interface GreetingClient {

        @GET
        @Path("{kind}")
        String greet(@PathParam("kind") Kind path, @QueryParam("kind") List<Kind> query, @HeaderParam("kind") Kind header,
                @CookieParam("kind") Kind cookie);
    }

    public static class Kind {

        final String value;

        public Kind(String value) {
            this.value = value;
        }
    }

    public static class KindParamConverterProvider implements ParamConverterProvider {

        @SuppressWarnings("unchecked")
        @Override
        public <T> ParamConverter<T> getConverter(Class<T> rawType, Type genericType, Annotation[] annotations) {
            if (rawType == Kind.class) {
                return (ParamConverter<T>) new KindParamConverter();
            }
            return null;
        }
    }

    public static class KindParamConverter implements ParamConverter<Kind> {

        @Override
        public Kind fromString(String value) {
            return new Kind(value);
        }

        @Override
        public String toString(Kind value) {
            return value.value;
        }
    }

    @Path("/")
    public static class Resource {

        @RestClient
        GreetingClient client;

        @GET
        @Path("greet/{kind}")
        public String greet(@PathParam("kind") String path, @QueryParam("kind") List<String> query,
                @HeaderParam("kind") String header, @CookieParam("kind") String cookie) {
            return path + "/" + String.join(",", query) + "/" + header + "/" + cookie;
        }

        @GET
        @Path("call")
        public String call() {
            CompletableFuture<String> result = new CompletableFuture<>();
            Thread thread = new Thread(() -> {
                try {
                    result.complete(client.greet(new Kind("path"), List.of(new Kind("query1"), new Kind("query2")),
                            new Kind("header"), new Kind("cookie")));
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
