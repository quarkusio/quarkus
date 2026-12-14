package io.quarkus.rest.client.reactive.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;

import org.junit.jupiter.api.Test;

import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;

class QuarkusRestClientBuilderImplTest {

    @Test
    void registerClassWithContractsReturnsBuilder() {
        RestClientBuilderImpl delegate = mock(RestClientBuilderImpl.class);
        QuarkusRestClientBuilder builder = new QuarkusRestClientBuilderImpl(delegate);

        QuarkusRestClientBuilder returned = builder.register(HeaderFilter.class, ClientRequestFilter.class);

        assertThat(returned).isSameAs(builder);
        verify(delegate).register(HeaderFilter.class, ClientRequestFilter.class);
    }

    @Test
    void registerInstanceWithContractsReturnsBuilder() {
        QuarkusRestClientBuilder builder = QuarkusRestClientBuilder.newBuilder();
        HeaderFilter filter = new HeaderFilter();

        QuarkusRestClientBuilder returned = builder.register(filter, ClientRequestFilter.class);

        assertThat(returned).isSameAs(builder);
        assertThat(builder.getConfiguration().isRegistered(filter)).isTrue();
    }

    public static class HeaderFilter implements ClientRequestFilter {
        @Override
        public void filter(ClientRequestContext requestContext) {
        }
    }
}
