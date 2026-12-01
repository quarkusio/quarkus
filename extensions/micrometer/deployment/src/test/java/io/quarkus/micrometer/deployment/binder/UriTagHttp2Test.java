package io.quarkus.micrometer.deployment.binder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URL;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.micrometer.test.Util;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.smallrye.common.annotation.NonBlocking;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.client.WebClientOptions;

class UriTagHttp2Test {
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withConfigurationResource("test-logging.properties")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.micrometer.binder-enabled-default", "false")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.enabled", "true")
            .overrideConfigKey("quarkus.micrometer.binder.vertx.enabled", "true")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .withApplicationRoot((jar) -> jar
                    .addClasses(Util.class, ItemResource.class));

    @Inject
    MeterRegistry registry;

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

    private HttpClient httpClient;
    private WebClient client;

    @BeforeEach
    void createClient() {
        WebClientOptions options = new WebClientOptions()
                .setProtocolVersion(HttpVersion.HTTP_2)
                .setHttp2ClearTextUpgrade(false);
        httpClient = vertx.createHttpClient(options);
        client = WebClient.wrap(httpClient, options);
    }

    @AfterEach
    void closeClient() throws Exception {
        httpClient.close().await(5, TimeUnit.SECONDS);
    }

    @Test
    void blockingResourceMethod() throws Exception {
        assertTemplatedUri("/item/blocking/123", "/item/blocking/{id}");
    }

    @Test
    void nonBlockingResourceMethod() throws Exception {
        assertTemplatedUri("/item/non-blocking/123", "/item/non-blocking/{id}");
    }

    private void assertTemplatedUri(String path, String template) throws Exception {
        HttpResponse<Buffer> response = client.get(url.getPort(), url.getHost(), path).send()
                .await(10, TimeUnit.SECONDS);

        assertThat(response.version()).isEqualTo(HttpVersion.HTTP_2);
        assertThat(response.statusCode()).isEqualTo(200);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(
                () -> assertThat(registry.find("http.server.requests").tag("uri", template).timers())
                        .as(Util.foundServerRequests(registry, "HTTP/2 requests should be tagged with the path template."))
                        .hasSize(1));
    }

    @Path("/item")
    public static class ItemResource {
        @GET
        @Path("blocking/{id}")
        public String blocking(@PathParam("id") String id) {
            return id;
        }

        @GET
        @Path("non-blocking/{id}")
        @NonBlocking
        public String nonBlocking(@PathParam("id") String id) {
            return id;
        }
    }
}
