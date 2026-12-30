package io.quarkus.rest.client.reactive.jackson.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.client.ClientResponseFilter;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ContextResolver;

import org.jboss.resteasy.reactive.client.impl.RestClientRequestContext;
import org.jboss.resteasy.reactive.client.spi.ResteasyReactiveClientRequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * The request context is closed on the event loop once the response is complete, which can happen while (or before)
 * {@link Response#readEntity(Class)} runs on the caller thread. Reading the entity must not fail and must still use the
 * registered {@link ContextResolver} for {@link ObjectMapper}.
 */
public class ReadEntityAfterRequestContextClosedTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Resource.class, Request.class));

    @TestHTTPResource
    URI uri;

    @Test
    void readEntityAfterRequestContextIsClosed() {
        CapturingResponseFilter filter = new CapturingResponseFilter();
        Client client = ClientBuilder.newBuilder()
                .register(new UnwrappingRootValueObjectMapperResolver())
                .register(filter)
                .build();
        try {
            Response response = client.target(uri).path("wrapped").request(MediaType.APPLICATION_JSON).get();

            // wait until the event loop has closed the request context, which clears its client request context
            RestClientRequestContext requestContext = filter.requestContext.get();
            assertThat(requestContext).isNotNull();
            await().until(() -> requestContext.getClientRequestContext() == null);

            assertThat(response.readEntity(Request.class).value).isEqualTo("good");
        } finally {
            client.close();
        }
    }

    @Path("/wrapped")
    public static class Resource {

        @GET
        @Produces(MediaType.APPLICATION_JSON)
        public String get() {
            return "{\"Request\":{\"value\":\"good\"}}";
        }
    }

    public static class Request {
        public String value;
    }

    public static class UnwrappingRootValueObjectMapperResolver implements ContextResolver<ObjectMapper> {

        @Override
        public ObjectMapper getContext(Class<?> type) {
            return JsonMapper.builder().enable(DeserializationFeature.UNWRAP_ROOT_VALUE).build();
        }
    }

    public static class CapturingResponseFilter implements ClientResponseFilter {

        final AtomicReference<RestClientRequestContext> requestContext = new AtomicReference<>();

        @Override
        public void filter(ClientRequestContext request, ClientResponseContext response) {
            requestContext.set(((ResteasyReactiveClientRequestContext) request).unwrap(RestClientRequestContext.class));
        }
    }
}
