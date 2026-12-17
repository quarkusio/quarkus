package io.quarkus.rest.client.reactive.headers;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.RestClientBuilder;
import org.eclipse.microprofile.rest.client.annotation.ClientHeaderParam;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

public class ClientHeaderParamCaseInsensitiveTest {

    @TestHTTPResource
    URI baseUri;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(Client.class, ClientWithTypeLevelHeader.class, RootClient.class,
                    SubClient.class, Resource.class));

    @Test
    void shouldPreferHeaderParamWithSameCase() {
        Client client = RestClientBuilder.newBuilder().baseUri(baseUri).build(Client.class);

        assertThat(client.sameCase("explicit")).isEqualTo("explicit");
    }

    @Test
    void shouldPreferHeaderParamWithDifferentCase() {
        Client client = RestClientBuilder.newBuilder().baseUri(baseUri).build(Client.class);

        assertThat(client.differentCase("explicit")).isEqualTo("explicit");
    }

    @Test
    void shouldOverrideDefaultUserAgentWithDifferentCase() {
        Client client = RestClientBuilder.newBuilder().baseUri(baseUri).build(Client.class);

        assertThat(client.userAgent()).isEqualTo("Annotated");
    }

    @Test
    void shouldPreferMethodLevelHeaderOverTypeLevelHeaderWithDifferentCase() {
        ClientWithTypeLevelHeader client = RestClientBuilder.newBuilder().baseUri(baseUri)
                .build(ClientWithTypeLevelHeader.class);

        assertThat(client.methodLevel()).isEqualTo("method");
    }

    @Test
    void shouldPreferSubResourceHeaderOverRootHeaderWithDifferentCase() {
        RootClient client = RestClientBuilder.newBuilder().baseUri(baseUri).build(RootClient.class);

        assertThat(client.sub().get()).isEqualTo("sub|other");
    }

    @Path("/")
    public static class Resource {
        @GET
        public String returnHeaderValues(@HeaderParam("x-foo") List<String> values) {
            return String.join(",", values);
        }

        @GET
        @Path("items")
        public String returnSubResourceHeaders(@HeaderParam("x-foo") List<String> foo,
                @HeaderParam("x-other") List<String> other) {
            return String.join(",", foo) + "|" + String.join(",", other);
        }

        @GET
        @Path("user-agent")
        public String returnUserAgent(@HeaderParam("User-Agent") List<String> values) {
            return String.join(",", values);
        }
    }

    public interface Client {
        @GET
        @ClientHeaderParam(name = "x-foo", value = "fallback")
        String sameCase(@HeaderParam("x-foo") String value);

        @GET
        @ClientHeaderParam(name = "X-Foo", value = "fallback")
        String differentCase(@HeaderParam("x-foo") String value);

        @GET
        @Path("user-agent")
        @ClientHeaderParam(name = "user-agent", value = "Annotated")
        String userAgent();
    }

    @ClientHeaderParam(name = "x-foo", value = "type")
    public interface ClientWithTypeLevelHeader {
        @GET
        @ClientHeaderParam(name = "X-Foo", value = "method")
        String methodLevel();
    }

    @Path("/")
    @ClientHeaderParam(name = "x-foo", value = "root")
    public interface RootClient {
        @Path("items")
        SubClient sub();
    }

    @ClientHeaderParam(name = "X-Foo", value = "sub")
    @ClientHeaderParam(name = "X-Other", value = "other")
    public interface SubClient {
        @GET
        String get();
    }
}
