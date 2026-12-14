package io.quarkus.rest.client.reactive.provider;

import static io.quarkus.rest.client.reactive.RestClientTestUtil.setUrlForClass;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.ext.ResponseExceptionMapper;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Providers registered without a priority, through {@code @RegisterProvider} or as global {@code @Provider}s, get the
 * priority of their {@code @Priority}, except for {@code ResponseExceptionMapper}s, which are ordered by their
 * {@code getPriority()}.
 */
public class RegisterProviderWithoutPriorityTest {

    private static final String ORDER_HEADER = "X-Filter-Order";

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Resource.class, FilterClient.class, MapperClient.class, IndirectMapperClient.class,
                            ScopedFilter.class, PlainFilter.class, GlobalMapper.class, LocalMapper.class,
                            BaseMapper.class, IndirectMapper.class, MappedException.class)
                    .addAsResource(
                            new StringAsset(setUrlForClass(FilterClient.class) + setUrlForClass(MapperClient.class)
                                    + setUrlForClass(IndirectMapperClient.class)),
                            "application.properties"));

    @RestClient
    FilterClient filterClient;

    @RestClient
    MapperClient mapperClient;

    @RestClient
    IndirectMapperClient indirectMapperClient;

    @Test
    void priorityAnnotationOfNormalScopedProviderIsHonoured() {
        assertEquals("ScopedFilter,PlainFilter", filterClient.filterOrder());
    }

    @Test
    void globalProviderKeepsPriorityFromRegisterProvider() {
        MappedException exception = assertThrows(MappedException.class, mapperClient::error);
        assertEquals("LocalMapper", exception.getMessage());
    }

    @Test
    void indirectMapperUsesGetPriority() {
        MappedException exception = assertThrows(MappedException.class, indirectMapperClient::error);
        assertEquals("IndirectMapper", exception.getMessage());
    }

    @Path("/without-priority")
    public static class Resource {
        @GET
        @Path("/filter-order")
        public String filterOrder(@Context HttpHeaders headers) {
            return String.join(",", headers.getRequestHeader(ORDER_HEADER));
        }

        @GET
        @Path("/error")
        public Response error() {
            return Response.serverError().build();
        }
    }

    // declared in the order that loses, so that only the @Priority of ScopedFilter can make the test pass
    @Path("/without-priority")
    @RegisterRestClient
    @RegisterProvider(PlainFilter.class)
    @RegisterProvider(ScopedFilter.class)
    public interface FilterClient {
        @GET
        @Path("/filter-order")
        String filterOrder();
    }

    // GlobalMapper#getPriority() (USER - 100) is lower than LocalMapper's (USER), but the priority set here is higher
    @Path("/without-priority")
    @RegisterRestClient
    @RegisterProvider(value = GlobalMapper.class, priority = Priorities.USER + 100)
    @RegisterProvider(LocalMapper.class)
    public interface MapperClient {
        @GET
        @Path("/error")
        String error();
    }

    // with Priorities.USER as priority, IndirectMapper would lose to GlobalMapper#getPriority() (USER - 100)
    @Path("/without-priority")
    @RegisterRestClient
    @RegisterProvider(LocalMapper.class)
    @RegisterProvider(IndirectMapper.class)
    public interface IndirectMapperClient {
        @GET
        @Path("/error")
        String error();
    }

    // a normal-scoped bean is registered through its client proxy, which doesn't carry @Priority
    @ApplicationScoped
    @Priority(Priorities.USER - 100)
    public static class ScopedFilter implements ClientRequestFilter {
        @Override
        public void filter(ClientRequestContext requestContext) {
            appendToOrder(requestContext, ScopedFilter.class);
        }
    }

    @Priority(Priorities.USER - 50)
    public static class PlainFilter implements ClientRequestFilter {
        @Override
        public void filter(ClientRequestContext requestContext) {
            appendToOrder(requestContext, PlainFilter.class);
        }
    }

    private static void appendToOrder(ClientRequestContext requestContext, Class<?> filterClass) {
        Object order = requestContext.getHeaders().getFirst(ORDER_HEADER);
        String name = filterClass.getSimpleName();
        requestContext.getHeaders().put(ORDER_HEADER, List.of(order == null ? name : order + "," + name));
    }

    @Provider
    public static class GlobalMapper implements ResponseExceptionMapper<MappedException> {
        @Override
        public MappedException toThrowable(Response response) {
            return new MappedException(GlobalMapper.class.getSimpleName());
        }

        @Override
        public int getPriority() {
            return Priorities.USER - 100;
        }
    }

    public static class LocalMapper implements ResponseExceptionMapper<MappedException> {
        @Override
        public MappedException toThrowable(Response response) {
            return new MappedException(LocalMapper.class.getSimpleName());
        }
    }

    public abstract static class BaseMapper implements ResponseExceptionMapper<MappedException> {
    }

    // implements ResponseExceptionMapper through its superclass only
    public static class IndirectMapper extends BaseMapper {
        @Override
        public MappedException toThrowable(Response response) {
            return new MappedException(IndirectMapper.class.getSimpleName());
        }

        @Override
        public int getPriority() {
            return Priorities.USER - 200;
        }
    }

    public static class MappedException extends RuntimeException {
        public MappedException(String message) {
            super(message);
        }
    }
}
