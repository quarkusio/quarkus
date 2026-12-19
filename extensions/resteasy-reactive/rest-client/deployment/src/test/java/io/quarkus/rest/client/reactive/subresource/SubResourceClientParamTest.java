package io.quarkus.rest.client.reactive.subresource;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.RestClientBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.rest.client.reactive.ClientFormParam;
import io.quarkus.rest.client.reactive.ClientQueryParam;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

public class SubResourceClientParamTest {

    @TestHTTPResource
    URI baseUri;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(RootQueryClient.class, SubQueryClient.class,
                    RootFormClient.class, SubFormClient.class, Resource.class));

    @Test
    void shouldPreferSubResourceQueryParamOverRootQueryParam() {
        RootQueryClient client = RestClientBuilder.newBuilder().baseUri(baseUri).build(RootQueryClient.class);

        assertThat(client.sub().get()).isEqualTo("sub|other");
    }

    @Test
    void shouldPreferSubResourceFormParamOverRootFormParam() {
        RootFormClient client = RestClientBuilder.newBuilder().baseUri(baseUri).build(RootFormClient.class);

        assertThat(client.sub().post()).isEqualTo("sub|other");
    }

    @Path("/")
    public static class Resource {
        @GET
        @Path("query")
        public String query(@QueryParam("foo") String foo, @QueryParam("other") String other) {
            return foo + "|" + other;
        }

        @POST
        @Path("form")
        @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
        public String form(@FormParam("foo") String foo, @FormParam("other") String other) {
            return foo + "|" + other;
        }
    }

    @Path("/")
    @ClientQueryParam(name = "foo", value = "root")
    public interface RootQueryClient {
        @Path("query")
        SubQueryClient sub();
    }

    @ClientQueryParam(name = "foo", value = "sub")
    @ClientQueryParam(name = "other", value = "other")
    public interface SubQueryClient {
        @GET
        String get();
    }

    @Path("/")
    @ClientFormParam(name = "foo", value = "root")
    public interface RootFormClient {
        @Path("form")
        SubFormClient sub();
    }

    @ClientFormParam(name = "foo", value = "sub")
    @ClientFormParam(name = "other", value = "other")
    public interface SubFormClient {
        @POST
        @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
        String post();
    }
}
