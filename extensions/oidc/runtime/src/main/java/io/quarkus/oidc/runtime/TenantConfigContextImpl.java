package io.quarkus.oidc.runtime;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.jboss.logging.Logger;

import io.quarkus.arc.ClientProxy;
import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.OidcConfigurationMetadata;
import io.quarkus.oidc.OidcRedirectFilter;
import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.oidc.Redirect;
import io.quarkus.oidc.common.runtime.OidcCommonUtils;
import io.quarkus.oidc.runtime.OidcTenantConfig.Token;
import io.quarkus.oidc.runtime.OidcTenantConfig.Token.DecryptionAlgorithm;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.smallrye.mutiny.Uni;

final class TenantConfigContextImpl implements TenantConfigContext {
    private static final Logger LOG = Logger.getLogger(TenantConfigContextImpl.class);

    /**
     * OIDC Provider
     */
    private final OidcProvider provider;

    /**
     * Tenant configuration. It differs from the {@link #originalConfig} when UserInfo is required
     * because it is injected and the OpenID Provider supports it.
     */
    private final OidcTenantConfig oidcConfig;

    /**
     * Tenant configuration this context has been created from. It is used to detect
     * whether a dynamic tenant configuration has been updated.
     */
    private final OidcTenantConfig originalConfig;

    private final Map<Redirect.Location, List<OidcRedirectFilter>> redirectFilters;

    /**
     * State cookie encryption key
     */
    private final SecretKey stateCookieEncryptionKey;

    /**
     * Session cookie encryption key
     */
    private final SecretKey sessionCookieEncryptionKey;

    /**
     * ID and access token decryption key;
     */
    private final Key tokenDecryptionKey;

    /**
     * Internal ID token generated key
     */
    private final SecretKey internalIdTokenSigningKey;

    private final boolean ready;

    TenantConfigContextImpl(OidcProvider provider, OidcTenantConfig config, boolean ready, Credentials credentials,
            boolean userInfoInjectionPointDetected) {
        this.provider = provider;
        this.originalConfig = config;
        this.oidcConfig = OidcUtils.resolveUserInfoRequired(config, provider == null ? null : provider.getMetadata(),
                userInfoInjectionPointDetected);
        this.redirectFilters = getRedirectFiltersMap(TenantFeatureFinder.find(config, OidcRedirectFilter.class));
        this.ready = ready;

        if (credentials == null) {
            this.stateCookieEncryptionKey = null;
            this.sessionCookieEncryptionKey = null;
            this.tokenDecryptionKey = null;
            this.internalIdTokenSigningKey = null;
        } else {
            this.stateCookieEncryptionKey = credentials.stateCookieEncryptionKey();
            this.sessionCookieEncryptionKey = credentials.sessionCookieEncryptionKey();
            this.tokenDecryptionKey = credentials.tokenDecryptionKey();
            this.internalIdTokenSigningKey = credentials.internalIdTokenSigningKey();
        }
    }

    TenantConfigContextImpl(TenantConfigContext tenantConfigContext, OidcTenantConfig oidcConfig,
            boolean userInfoInjectionPointDetected) {
        this.originalConfig = oidcConfig;
        this.oidcConfig = OidcUtils.resolveUserInfoRequired(oidcConfig, tenantConfigContext.getOidcMetadata(),
                userInfoInjectionPointDetected);
        this.ready = tenantConfigContext.ready();
        this.provider = tenantConfigContext.provider();
        this.sessionCookieEncryptionKey = tenantConfigContext.getSessionCookieEncryptionKey();
        this.stateCookieEncryptionKey = tenantConfigContext.getStateCookieEncryptionKey();
        this.internalIdTokenSigningKey = tenantConfigContext.getInternalIdTokenSigningKey();
        this.redirectFilters = tenantConfigContext.getLocationToRedirectFilters();
        this.tokenDecryptionKey = tenantConfigContext.getTokenDecryptionKey();
    }

    @Override
    public Map<Redirect.Location, List<OidcRedirectFilter>> getLocationToRedirectFilters() {
        return redirectFilters;
    }

    private static boolean providerIsNoNull(OidcProvider provider) {
        return provider != null && provider.client != null;
    }

    private static Key createTokenDecryptionKey(OidcProvider provider, String clientSecret) {
        Key key = null;

        OidcTenantConfig oidcConfig = provider.oidcConfig;
        Token tokenConfig = oidcConfig.token();
        if (tokenConfig.decryptionKeyLocation().isPresent()) {
            verifyTokenDecryptionAlgorithm(oidcConfig, true);
            try {
                key = OidcUtils.readDecryptionKey(tokenConfig.decryptionKeyLocation().get(),
                        OidcUtils.getTokenDecryptionAlgorithm(tokenConfig, null));
            } catch (Exception ex) {
                throw new ConfigurationException(
                        String.format("Token decryption key for tenant %s can not be read from %s",
                                oidcConfig.tenantId().get(), tokenConfig.decryptionKeyLocation().get()),
                        ex);
            }
        } else {
            if (tokenConfig.decryptIdToken().orElse(false) || tokenConfig.decryptAccessToken()) {
                if (provider.client.getClientJwtKey() != null) {
                    key = provider.client.getClientJwtKey();
                } else if (clientSecret != null) {
                    key = OidcUtils.createSecretKeyFromDigest(clientSecret);
                }
            }
            verifyTokenDecryptionAlgorithm(oidcConfig, key instanceof PrivateKey);
        }

        return key;
    }

    static void verifyTokenDecryptionAlgorithm(OidcTenantConfig oidcConfig, boolean privateKeyAvailable) {
        DecryptionAlgorithm decryptionAlgorithm = oidcConfig.token().decryptionAlgorithm().orElse(null);
        if (decryptionAlgorithm == null) {
            return;
        }
        if (decryptionAlgorithm == DecryptionAlgorithm.A256GCMKW) {
            if (privateKeyAvailable) {
                throw new ConfigurationException(
                        String.format("Tenant %s requires the %s token decryption algorithm but a private decryption key"
                                + " is configured", oidcConfig.tenantId().get(), decryptionAlgorithm));
            }
        } else if (!privateKeyAvailable) {
            throw new ConfigurationException(
                    String.format("Tenant %s requires the %s token decryption algorithm but no private decryption key"
                            + " is available", oidcConfig.tenantId().get(), decryptionAlgorithm));
        }
    }

    private static SecretKey createStateSecretKey(OidcTenantConfig config, String possiblePkceSecret) {
        if (OidcUtils.isStateCookieEncryptionRequired(config)) {
            String stateSecret = null;
            if (config.authentication().stateSecret().isPresent()) {
                stateSecret = config.authentication().stateSecret().get().get();
            }

            if (stateSecret == null) {
                LOG.debug("'quarkus.oidc.authentication.state-secret' is not configured");
                if (possiblePkceSecret != null && possiblePkceSecret.length() < 32) {
                    LOG.debug("Client secret is less than 32 characters long, the state secret will be generated");
                } else {
                    stateSecret = possiblePkceSecret;
                }
            }
            try {
                if (stateSecret == null) {
                    LOG.debug("Secret key for encrypting state cookie is missing, auto-generating it."
                            + " Note that a state cookie created before a restart or by another application instance can not be decrypted, thus failing the authentication which is in progress."
                            + " Use 'quarkus.oidc.authentication.state-secret' to configure an encryption secret.");
                    if (!config.authentication().pkceRequired().orElse(false) && !config.authentication().nonceRequired()) {
                        // Disabling the state cookie encryption has no impact if PKCE or nonce is required
                        LOG.debug(
                                "Alternatively, disable state cookie encryption with 'quarkus.oidc.authentication.state-cookie-encryption-required=false'"
                                        + " but only if it is considered to be safe in your application's network.");
                    }
                    SecretKey key = OidcCommonUtils.generateSecretKey();
                    return key;
                }
                byte[] secretBytes = stateSecret.getBytes(StandardCharsets.UTF_8);
                if (secretBytes.length < 32) {
                    String errorMessage = "Secret key for encrypting state cookie should be at least 32 characters long"
                            + " for the strongest state cookie encryption to be produced."
                            + " Please update 'quarkus.oidc.authentication.state-secret' or update the configured client secret.";
                    if (secretBytes.length < 16) {
                        throw new ConfigurationException(
                                "Secret key for encrypting state cookie is less than 16 characters long");
                    } else {
                        LOG.debug(errorMessage);
                    }
                }
                return new SecretKeySpec(OidcUtils.getSha256Digest(secretBytes), "AES");
            } catch (Exception ex) {
                throw new OIDCException(ex);
            }
        }
        return null;
    }

    private static SecretKey createTokenEncSecretKey(OidcTenantConfig config, OidcProvider provider, String clientOrJwtSecret) {
        if (config.tokenStateManager().encryptionRequired()) {
            String encSecret = null;
            if (config.tokenStateManager().encryptionSecret().isPresent()) {
                encSecret = config.tokenStateManager().encryptionSecret().get().get();
            } else {
                LOG.debug("'quarkus.oidc.token-state-manager.encryption-secret' is not configured");
                encSecret = clientOrJwtSecret;
            }
            try {
                if (encSecret != null) {
                    byte[] secretBytes = encSecret.getBytes(StandardCharsets.UTF_8);
                    if (secretBytes.length < 32) {
                        String errorMessage = "Secret key for encrypting tokens in a session cookie should be at least 32 characters long"
                                + " for the strongest cookie encryption to be produced."
                                + " Please configure 'quarkus.oidc.token-state-manager.encryption-secret'"
                                + " or update the configured client secret. You can disable the session cookie"
                                + " encryption with 'quarkus.oidc.token-state-manager.encryption-required=false'"
                                + " but only if it is considered to be safe in your application's network.";
                        if (secretBytes.length < 16) {
                            LOG.warn(errorMessage);
                        } else {
                            LOG.debug(errorMessage);
                        }
                    }
                    return OidcUtils.createSecretKeyFromDigest(secretBytes);
                } else if (provider.client.getClientJwtKey() instanceof PrivateKey) {
                    return OidcUtils.createSecretKeyFromDigest(((PrivateKey) provider.client.getClientJwtKey()).getEncoded());
                }

                LOG.warn(
                        "Secret key for encrypting OIDC authorization code flow tokens in a session cookie is not configured, auto-generating it."
                                + " Note that a new secret will be generated after a restart, thus making it impossible to decrypt the session cookie and requiring a user re-authentication."
                                + " Use 'quarkus.oidc.token-state-manager.encryption-secret' to configure an encryption secret."
                                + " Alternatively, disable session cookie encryption with 'quarkus.oidc.token-state-manager.encryption-required=false'"
                                + " but only if it is considered to be safe in your application's network.");
                return OidcCommonUtils.generateSecretKey();
            } catch (Exception ex) {
                throw new OIDCException(ex);
            }
        }
        return null;
    }

    private static SecretKey generateIdTokenSecretKey(OidcTenantConfig config, OidcProvider provider,
            String clientOrJwtSecret) {
        try {
            return (!config.authentication().idTokenRequired().orElse(true) && clientOrJwtSecret == null
                    && provider.client.getClientJwtKey() == null) ? OidcCommonUtils.generateSecretKey() : null;
        } catch (Exception ex) {
            throw new OIDCException(ex);
        }
    }

    @Override
    public OidcTenantConfig oidcConfig() {
        return oidcConfig;
    }

    @Override
    public OidcProvider provider() {
        return provider;
    }

    @Override
    public boolean ready() {
        return ready;
    }

    @Override
    public OidcTenantConfig getOidcTenantConfig() {
        return oidcConfig;
    }

    @Override
    public boolean isCreatedFrom(OidcTenantConfig oidcConfig) {
        return originalConfig == oidcConfig;
    }

    @Override
    public OidcConfigurationMetadata getOidcMetadata() {
        return provider != null ? provider.getMetadata() : null;
    }

    @Override
    public OidcProviderClientImpl getOidcProviderClient() {
        return provider != null ? provider.client : null;
    }

    @Override
    public SecretKey getStateCookieEncryptionKey() {
        return stateCookieEncryptionKey;
    }

    @Override
    public SecretKey getSessionCookieEncryptionKey() {
        return sessionCookieEncryptionKey;
    }

    @Override
    public SecretKey getInternalIdTokenSigningKey() {
        return this.internalIdTokenSigningKey;
    }

    @Override
    public Key getTokenDecryptionKey() {
        return tokenDecryptionKey;
    }

    private static Map<Redirect.Location, List<OidcRedirectFilter>> getRedirectFiltersMap(List<OidcRedirectFilter> filters) {
        Map<Redirect.Location, List<OidcRedirectFilter>> map = new HashMap<>();
        for (OidcRedirectFilter filter : filters) {
            Redirect redirect = ClientProxy.unwrap(filter).getClass().getAnnotation(Redirect.class);
            if (redirect != null) {
                for (Redirect.Location loc : redirect.value()) {
                    map.computeIfAbsent(loc, k -> new ArrayList<OidcRedirectFilter>()).add(filter);
                }
            } else {
                map.computeIfAbsent(Redirect.Location.ALL, k -> new ArrayList<OidcRedirectFilter>()).add(filter);
            }
        }
        return map;
    }

    @Override
    public List<OidcRedirectFilter> getOidcRedirectFilters(Redirect.Location loc) {
        List<OidcRedirectFilter> typeSpecific = redirectFilters.get(loc);
        List<OidcRedirectFilter> all = redirectFilters.get(Redirect.Location.ALL);
        if (typeSpecific == null && all == null) {
            return List.of();
        }
        if (typeSpecific != null && all == null) {
            return typeSpecific;
        } else if (typeSpecific == null && all != null) {
            return all;
        } else {
            List<OidcRedirectFilter> combined = new ArrayList<>(typeSpecific.size() + all.size());
            combined.addAll(typeSpecific);
            combined.addAll(all);
            return combined;
        }
    }

    record Credentials(SecretKey stateCookieEncryptionKey, SecretKey sessionCookieEncryptionKey,
            SecretKey internalIdTokenSigningKey, Key tokenDecryptionKey) {
    }

    static Uni<TenantConfigContext> createReady(OidcProvider provider, OidcTenantConfig config,
            boolean userInfoInjectionPointDetected) {
        if (providerIsNoNull(provider)) {
            final Uni<Credentials> credentialsUni;
            if (provider.client != null) {
                var tokenDecryptionKey = createTokenDecryptionKey(provider, provider.client.getClientSecret());
                final Credentials credentials;
                if (OidcUtils.isServiceApp(config)) {
                    credentials = new Credentials(null, null, null, tokenDecryptionKey);
                } else {
                    credentials = createCredentials(provider, config, provider.client.getClientOrJwtSecret(),
                            tokenDecryptionKey);
                }
                credentialsUni = Uni.createFrom().item(credentials);
            } else if (OidcUtils.isServiceApp(config)) {
                credentialsUni = OidcCommonUtils.clientSecret(config.credentials())
                        .map(clientSecret -> createTokenDecryptionKey(provider, clientSecret))
                        .map(tdk -> new Credentials(null, null, null, tdk));
            } else {
                credentialsUni = OidcCommonUtils.clientSecret(config.credentials())
                        .onItem().transformToUni(clientSecret -> {
                            if (clientSecret != null) {
                                LOG.debug("Creating credentials for client secret");
                                var tokenDecryptionKey = createTokenDecryptionKey(provider, clientSecret);
                                var credentials = createCredentials(provider, config, clientSecret, tokenDecryptionKey);
                                return Uni.createFrom().item(credentials);
                            } else {
                                LOG.debug("Creating credentials for JWT secret");
                                var tokenDecryptionKey = createTokenDecryptionKey(provider, null);
                                return OidcCommonUtils.jwtSecret(config.credentials())
                                        .map(jwtSecret -> createCredentials(provider, config, jwtSecret, tokenDecryptionKey));
                            }
                        });
            }
            return credentialsUni.map(credentials -> new TenantConfigContextImpl(provider, config, true, credentials,
                    userInfoInjectionPointDetected));
        } else {
            return Uni.createFrom()
                    .item(new TenantConfigContextImpl(provider, config, true, null, userInfoInjectionPointDetected));
        }
    }

    private static Credentials createCredentials(OidcProvider provider, OidcTenantConfig config, String clientSecret,
            Key tokenDecryptionKey) {
        var stateCookieEncryptionKey = createStateSecretKey(config, clientSecret);
        var sessionCookieEncryptionKey = createTokenEncSecretKey(config, provider, clientSecret);
        var internalIdTokenSigningKey = generateIdTokenSecretKey(config, provider, clientSecret);
        return new Credentials(stateCookieEncryptionKey, sessionCookieEncryptionKey,
                internalIdTokenSigningKey, tokenDecryptionKey);
    }
}
