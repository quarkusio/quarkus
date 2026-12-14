package io.quarkus.rest.client.reactive.error;

import static io.quarkus.rest.client.reactive.RestClientTestUtil.setUrlForClass;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.util.Map;

import jakarta.annotation.Priority;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.rest.client.RestClientBuilder;
import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.ext.ResponseExceptionMapper;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

/**
 * A priority given explicitly when registering a {@link ResponseExceptionMapper} decides the order in which the mappers
 * are tried, also when it contradicts the mapper's own {@link ResponseExceptionMapper#getPriority()}. Without an
 * explicit priority, {@code getPriority()} still applies. Mappers with the same priority are tried in the order in which
 * they are registered.
 * <p>
 * Both mappers handle every error and always return a throwable, so the first one tried wins. Their
 * {@code getPriority()} values put {@link FallbackMapper} first, which the explicit priorities reverse.
 */
public class ResponseExceptionMapperExplicitPriorityTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Resource.class, ExplicitPriorityClient.class, DefaultPriorityClient.class,
                            FallbackFirstTieClient.class, PreferredFirstTieClient.class, ProgrammaticClient.class,
                            PreferredMapper.class, FallbackMapper.class, MappedException.class)
                    .addAsResource(
                            new StringAsset(setUrlForClass(ExplicitPriorityClient.class)
                                    + setUrlForClass(DefaultPriorityClient.class)
                                    + setUrlForClass(FallbackFirstTieClient.class)
                                    + setUrlForClass(PreferredFirstTieClient.class)),
                            "application.properties"));

    @RestClient
    ExplicitPriorityClient explicitPriorityClient;

    @RestClient
    DefaultPriorityClient defaultPriorityClient;

    @RestClient
    FallbackFirstTieClient fallbackFirstTieClient;

    @RestClient
    PreferredFirstTieClient preferredFirstTieClient;

    @TestHTTPResource
    URI baseUri;

    @Test
    void registerProviderPriorityTakesPrecedenceOverGetPriority() {
        assertMappedBy(PreferredMapper.class, explicitPriorityClient::get);
    }

    @Test
    void registerProviderWithoutPriorityUsesGetPriority() {
        assertMappedBy(FallbackMapper.class, defaultPriorityClient::get);
    }

    @Test
    void registerProviderTieKeepsDeclarationOrder() {
        assertMappedBy(FallbackMapper.class, fallbackFirstTieClient::get);
        assertMappedBy(PreferredMapper.class, preferredFirstTieClient::get);
    }

    @Test
    void builderClassPriorityTakesPrecedenceOverGetPriority() {
        ProgrammaticClient client = RestClientBuilder.newBuilder()
                .baseUri(baseUri)
                .register(FallbackMapper.class, Priorities.USER + 250)
                .register(PreferredMapper.class, Priorities.USER)
                .build(ProgrammaticClient.class);
        assertMappedBy(PreferredMapper.class, client::get);
    }

    @Test
    void builderInstancePriorityTakesPrecedenceOverGetPriority() {
        ProgrammaticClient client = RestClientBuilder.newBuilder()
                .baseUri(baseUri)
                .register(new FallbackMapper(), Priorities.USER + 250)
                .register(new PreferredMapper(), Priorities.USER)
                .build(ProgrammaticClient.class);
        assertMappedBy(PreferredMapper.class, client::get);
    }

    @Test
    void builderClassContractPriorityTakesPrecedenceOverGetPriority() {
        ProgrammaticClient client = RestClientBuilder.newBuilder()
                .baseUri(baseUri)
                .register(FallbackMapper.class, Map.of(ResponseExceptionMapper.class, Priorities.USER + 250))
                .register(PreferredMapper.class, Map.of(ResponseExceptionMapper.class, Priorities.USER))
                .build(ProgrammaticClient.class);
        assertMappedBy(PreferredMapper.class, client::get);
    }

    @Test
    void builderInstanceContractPriorityTakesPrecedenceOverGetPriority() {
        ProgrammaticClient client = RestClientBuilder.newBuilder()
                .baseUri(baseUri)
                .register(new FallbackMapper(), Map.of(ResponseExceptionMapper.class, Priorities.USER + 250))
                .register(new PreferredMapper(), Map.of(ResponseExceptionMapper.class, Priorities.USER))
                .build(ProgrammaticClient.class);
        assertMappedBy(PreferredMapper.class, client::get);
    }

    @Test
    void builderWithoutPriorityUsesGetPriority() {
        ProgrammaticClient client = RestClientBuilder.newBuilder()
                .baseUri(baseUri)
                .register(FallbackMapper.class)
                .register(PreferredMapper.class, Priorities.USER - 50)
                .build(ProgrammaticClient.class);
        assertMappedBy(FallbackMapper.class, client::get);
    }

    private static void assertMappedBy(Class<?> expectedMapper, Runnable call) {
        MappedException exception = assertThrows(MappedException.class, call::run);
        assertEquals(expectedMapper.getSimpleName(), exception.getMessage());
    }

    @Path("/explicit-priority")
    public static class Resource {
        @GET
        public Response get() {
            return Response.serverError().build();
        }
    }

    // declared in the order that loses, so that only the priorities can make the test pass
    @Path("/explicit-priority")
    @RegisterRestClient
    @RegisterProvider(value = FallbackMapper.class, priority = Priorities.USER + 250)
    @RegisterProvider(value = PreferredMapper.class, priority = Priorities.USER)
    public interface ExplicitPriorityClient {
        @GET
        String get();
    }

    // FallbackMapper#getPriority() (USER - 100) is lower than PreferredMapper's explicit priority (USER - 50)
    @Path("/explicit-priority")
    @RegisterRestClient
    @RegisterProvider(FallbackMapper.class)
    @RegisterProvider(value = PreferredMapper.class, priority = Priorities.USER - 50)
    public interface DefaultPriorityClient {
        @GET
        String get();
    }

    // the explicit priorities tie, so the mapper declared first is tried first
    @Path("/explicit-priority")
    @RegisterRestClient
    @RegisterProvider(value = FallbackMapper.class, priority = Priorities.USER)
    @RegisterProvider(value = PreferredMapper.class, priority = Priorities.USER)
    public interface FallbackFirstTieClient {
        @GET
        String get();
    }

    @Path("/explicit-priority")
    @RegisterRestClient
    @RegisterProvider(value = PreferredMapper.class, priority = Priorities.USER)
    @RegisterProvider(value = FallbackMapper.class, priority = Priorities.USER)
    public interface PreferredFirstTieClient {
        @GET
        String get();
    }

    @Path("/explicit-priority")
    public interface ProgrammaticClient {
        @GET
        String get();
    }

    @Priority(Priorities.USER + 100)
    public static class PreferredMapper implements ResponseExceptionMapper<MappedException> {
        @Override
        public MappedException toThrowable(Response response) {
            return new MappedException(PreferredMapper.class.getSimpleName());
        }
    }

    public static class FallbackMapper implements ResponseExceptionMapper<MappedException> {
        @Override
        public MappedException toThrowable(Response response) {
            return new MappedException(FallbackMapper.class.getSimpleName());
        }

        @Override
        public int getPriority() {
            return Priorities.USER - 100;
        }
    }

    public static class MappedException extends RuntimeException {
        public MappedException(String message) {
            super(message);
        }
    }
}
