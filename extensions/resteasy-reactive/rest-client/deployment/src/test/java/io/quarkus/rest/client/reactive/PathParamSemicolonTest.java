package io.quarkus.rest.client.reactive;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import jakarta.ws.rs.Encoded;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.PathSegment;
import jakarta.ws.rs.core.UriInfo;

import org.jboss.resteasy.reactive.RestPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.http.HttpServerRequest;

public class PathParamSemicolonTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(Resource.class, Client.class, EncodedClient.class));

    @TestHTTPResource
    URI baseUri;

    @Test
    void semicolonInPathParamStaysInTheValue() {
        Client client = QuarkusRestClientBuilder.newBuilder().baseUri(baseUri).build(Client.class);
        assertThat(client.get("a;b")).isEqualTo("/items/a%3Bb|a;b|[]");
        assertThat(client.get("a;m=1")).isEqualTo("/items/a%3Bm=1|a;m=1|[]");
        assertThat(client.getRestPath("a;m=1")).isEqualTo("/items/a%3Bm=1|a;m=1|[]");
        assertThat(client.get("a/b")).isEqualTo("/items/a%2Fb|a/b|[]");
        assertThat(client.get("ab")).isEqualTo("/items/ab|ab|[]");
    }

    @Test
    void encodedPathParamIsSentAsIs() {
        EncodedClient client = QuarkusRestClientBuilder.newBuilder().baseUri(baseUri).build(EncodedClient.class);
        assertThat(client.get("a;m=1")).isEqualTo("/items/a;m=1|a|[m]");
    }

    @Path("/items")
    public static class Resource {

        @GET
        @Path("{id}")
        public String get(@PathParam("id") String id, @Context UriInfo uriInfo, @Context HttpServerRequest request) {
            PathSegment last = uriInfo.getPathSegments().get(uriInfo.getPathSegments().size() - 1);
            return request.uri() + "|" + id + "|" + last.getMatrixParameters().keySet();
        }
    }

    @Path("/items")
    public interface Client {

        @GET
        @Path("{id}")
        String get(@PathParam("id") String id);

        @GET
        @Path("{id}")
        String getRestPath(@RestPath("id") String id);
    }

    @Path("/items")
    public interface EncodedClient {

        @GET
        @Path("{id}")
        String get(@Encoded @PathParam("id") String id);
    }
}
