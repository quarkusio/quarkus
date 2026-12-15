package io.quarkus.rest.client.reactive.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.restclient.config.RestClientsConfig;
import io.quarkus.test.QuarkusExtensionTest;

public class HttpProxyDevServicesAnnotationBaseUriTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Resource.class, Client.class))
            .overrideConfigKey("quarkus.rest-client.\"client\".enable-local-proxy", "true");

    @RestClient
    Client client;

    @Inject
    RestClientsConfig restClientsConfig;

    @Test
    void proxyForwardsToTheBaseUriOfTheAnnotation() {
        assertThat(restClientsConfig.clients().get(Client.class.getName()).overrideUri()).isPresent();
        assertThat(client.hello()).isEqualTo("hello from annotation");
    }

    @RegisterRestClient(configKey = "client", baseUri = "quarkus://vertx-http/annotation")
    public interface Client {

        @GET
        @Path("hello")
        String hello();
    }

    @Path("annotation")
    public static class Resource {

        @GET
        @Path("hello")
        public String hello() {
            return "hello from annotation";
        }
    }
}
