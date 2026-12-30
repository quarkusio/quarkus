package io.quarkus.oidc.client.runtime;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.quarkus.oidc.client.runtime.OidcClientConfig.Grant;
import io.quarkus.oidc.common.runtime.ClientAssertionProvider;
import io.quarkus.oidc.common.runtime.OidcCommonUtils;
import io.quarkus.oidc.common.runtime.OidcWebClient;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig.Credentials.Jwt.Source;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.vertx.core.Vertx;

final class OidcClientUtils {

    // Reserved token exchange grant options which configure how the token exchange grant subject token is loaded
    static final String EXCHANGE_GRANT_SUBJECT_TOKEN_PATH = "subject-token-path";
    static final String EXCHANGE_GRANT_SUBJECT_TOKEN_SOURCE = "subject-token-source";
    private static final String EXCHANGE_GRANT_SUBJECT_TOKEN_SOURCE_BEARER = "bearer";
    private static final String EXCHANGE_GRANT_SUBJECT_TOKEN_SOURCE_SPIFFE_JWT = "spiffe-jwt";

    private OidcClientUtils() {
    }

    /**
     * Check if the token exchange grant subject token is loaded by Quarkus, as configured with the reserved
     * token exchange grant options.
     */
    static boolean isSubjectTokenProvided(OidcClientConfig oidcConfig) {
        Map<String, String> exchangeGrantOptions = getExchangeGrantOptions(oidcConfig);
        return exchangeGrantOptions != null
                && (exchangeGrantOptions.containsKey(EXCHANGE_GRANT_SUBJECT_TOKEN_PATH)
                        || exchangeGrantOptions.containsKey(EXCHANGE_GRANT_SUBJECT_TOKEN_SOURCE));
    }

    private static Map<String, String> getExchangeGrantOptions(OidcClientConfig oidcConfig) {
        if (oidcConfig.grant().type() == Grant.Type.EXCHANGE && oidcConfig.grantOptions() != null) {
            return oidcConfig.grantOptions().get(Grant.Type.EXCHANGE.name().toLowerCase());
        }
        return null;
    }

    static ClientAssertionProvider getSubjectTokenProvider(OidcWebClient client, OidcClientConfig oidcConfig,
            Vertx vertx) {
        Map<String, String> exchangeGrantOptions = getExchangeGrantOptions(oidcConfig);
        String sourceValue = exchangeGrantOptions.get(EXCHANGE_GRANT_SUBJECT_TOKEN_SOURCE);
        String tokenPathValue = exchangeGrantOptions.get(EXCHANGE_GRANT_SUBJECT_TOKEN_PATH);
        final Source source;
        if (sourceValue == null || EXCHANGE_GRANT_SUBJECT_TOKEN_SOURCE_BEARER.equals(sourceValue)) {
            source = Source.BEARER;
            if (tokenPathValue == null) {
                client.close();
                throw new ConfigurationException(
                        "'grant-options.exchange.subject-token-path' must be set when the token exchange grant"
                                + " subject token is a JWT bearer token",
                        Set.of("quarkus.oidc-client.grant-options"));
            }
        } else if (EXCHANGE_GRANT_SUBJECT_TOKEN_SOURCE_SPIFFE_JWT.equals(sourceValue)) {
            source = Source.SPIFFE_JWT;
        } else {
            client.close();
            throw new ConfigurationException(
                    "Unsupported 'grant-options.exchange.subject-token-source' value '" + sourceValue
                            + "', only 'bearer' and 'spiffe-jwt' are supported",
                    Set.of("quarkus.oidc-client.grant-options"));
        }
        Optional<Path> tokenPath = tokenPathValue == null ? Optional.empty() : Optional.of(Path.of(tokenPathValue));
        try {
            // The subject token is a grant parameter, prefer the default audiences configured for the SPIFFE client
            return OidcCommonUtils.getClientAssertionProvider(vertx, source, tokenPath, Optional.empty(),
                    oidcConfig.authServerUrl(), true, "grant-options.exchange.subject-token-");
        } catch (ConfigurationException ex) {
            client.close();
            throw ex;
        }
    }
}
