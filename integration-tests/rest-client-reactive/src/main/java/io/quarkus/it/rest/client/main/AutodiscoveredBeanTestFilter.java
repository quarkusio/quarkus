package io.quarkus.it.rest.client.main;

import jakarta.inject.Singleton;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.ext.Provider;

import tools.jackson.databind.ObjectMapper;

/**
 * Not registered on any client and not injected anywhere: discovered through {@link Provider} only.
 */
@Provider
@Singleton
public class AutodiscoveredBeanTestFilter implements ClientRequestFilter {

    // used only to ensure that the bean is not removed as unused and CDI injection works properly
    private final ObjectMapper mapper;

    public AutodiscoveredBeanTestFilter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void filter(ClientRequestContext requestContext) {
        //noinspection ResultOfMethodCallIgnored
        mapper.deserializationConfig();
    }
}
