package io.quarkus.rest.client.reactive.form;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.RestClientBuilder;
import org.jboss.resteasy.reactive.RestForm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.rest.client.reactive.ClientFormParam;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

public class ClientFormParamMultipartTest {

    @TestHTTPResource
    URI baseUri;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(Client.class, Resource.class));

    @Test
    void shouldSendClientFormParamInMultipartRequest() {
        Client client = RestClientBuilder.newBuilder().baseUri(baseUri).build(Client.class);

        assertThat(client.call("explicit")).isEqualTo("explicit/fallback");
    }

    @Test
    void shouldPreferRestFormOverClientFormParamInMultipartRequest() {
        Client client = RestClientBuilder.newBuilder().baseUri(baseUri).build(Client.class);

        assertThat(client.callWithExplicitFallback("explicit", "overridden")).isEqualTo("explicit/overridden");
        assertThat(client.callWithExplicitFallback("explicit", null)).isEqualTo("explicit/fallback");
    }

    @Path("/")
    public static class Resource {
        @POST
        @Consumes(MediaType.MULTIPART_FORM_DATA)
        public String returnFormValues(@RestForm String explicit, @RestForm String fallback) {
            return explicit + "/" + fallback;
        }
    }

    public interface Client {
        @POST
        @Consumes(MediaType.MULTIPART_FORM_DATA)
        @ClientFormParam(name = "fallback", value = "fallback")
        String call(@RestForm("explicit") String explicit);

        @POST
        @Consumes(MediaType.MULTIPART_FORM_DATA)
        @ClientFormParam(name = "fallback", value = "fallback")
        String callWithExplicitFallback(@RestForm("explicit") String explicit, @RestForm("fallback") String fallback);
    }
}
