package io.quarkus.oidc.client;

import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import io.quarkus.oidc.client.runtime.AbstractTokensProducer;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;

@Path("/tokens-producer")
public class TokensProducerResource {

    @Inject
    ScopesAsAdditionalParamsTokensProducer scopesAsAdditionalParamsTokensProducer;

    @Inject
    SingleTokenCacheEntryTokensProducer singleTokenCacheEntryTokensProducer;

    @GET
    @Path("scopes-as-additional-params")
    public Uni<String> scopesAsAdditionalParams() {
        return scopesAsAdditionalParamsTokensProducer.getTokens().map(Tokens::getAccessToken);
    }

    @GET
    @Path("single-token-cache-entry")
    public Uni<String> singleTokenCacheEntry() {
        return singleTokenCacheEntryTokensProducer.getTokens().map(Tokens::getAccessToken);
    }

    /**
     * Acquires tokens with the scope requested by the current HTTP request.
     */
    static abstract class RequestedScopeTokensProducer extends AbstractTokensProducer {

        @Inject
        RoutingContext routingContext;

        @Override
        protected Map<String, String> additionalParameters() {
            return Map.of("scope", routingContext.request().getParam("scope"));
        }
    }

    @Singleton
    static class ScopesAsAdditionalParamsTokensProducer extends RequestedScopeTokensProducer {

        @Override
        protected Optional<String> clientId() {
            return Optional.of("scopes-as-additional-params");
        }
    }

    @Singleton
    static class SingleTokenCacheEntryTokensProducer extends RequestedScopeTokensProducer {

        @Override
        protected Optional<String> clientId() {
            return Optional.of("single-token-cache-entry");
        }
    }
}
