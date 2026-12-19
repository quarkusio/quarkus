package io.quarkus.oidc.runtime;

import static io.quarkus.oidc.SecurityEvent.AUTH_SERVER_URL;
import static io.quarkus.oidc.SecurityEvent.Type.OIDC_SERVER_AVAILABLE;
import static io.quarkus.oidc.SecurityEvent.Type.OIDC_SERVER_NOT_AVAILABLE;
import static io.quarkus.oidc.common.runtime.OidcConstants.DPOP_SCHEME;
import static io.quarkus.oidc.runtime.OidcRecorder.LOG;
import static io.quarkus.oidc.runtime.OidcUtils.DEFAULT_TENANT_ID;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.microprofile.jwt.Claims;

import io.quarkus.arc.Arc;
import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.OidcConfigurationMetadata;
import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.oidc.SecurityEvent;
import io.quarkus.oidc.TenantConfigResolver;
import io.quarkus.oidc.common.OidcEndpoint;
import io.quarkus.oidc.common.OidcRequestContextProperties;
import io.quarkus.oidc.common.OidcRequestFilter;
import io.quarkus.oidc.common.OidcResponseFilter;
import io.quarkus.oidc.common.runtime.OidcCommonUtils;
import io.quarkus.oidc.common.runtime.OidcConstants;
import io.quarkus.oidc.common.runtime.OidcTlsSupport;
import io.quarkus.oidc.common.runtime.OidcWebClient;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig;
import io.quarkus.proxy.ProxyConfigurationRegistry;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.security.spi.runtime.SecurityEventHelper;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.smallrye.mutiny.TimeoutException;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;

final class TenantContextFactory {

    final boolean userInfoInjectionPointDetected;
    private final Set<String> tenantsExpectingServerAvailableEvents;
    private final Vertx vertx;
    private final OidcTlsSupport tlsSupport;
    private final boolean securityEventsEnabled;
    private final ProxyConfigurationRegistry proxyConfigurationRegistry;
    private final Set<OidcRoute> allowedRoutes;

    TenantContextFactory(Vertx vertx, TlsConfigurationRegistry tlsConfigurationRegistry, boolean securityEventsEnabled,
            ProxyConfigurationRegistry proxyConfigurationRegistry,
            Set<OidcRoute> allowedRoutes, boolean userInfoInjectionPointDetected) {
        this.vertx = vertx;
        this.tlsSupport = OidcTlsSupport.of(tlsConfigurationRegistry);
        this.securityEventsEnabled = securityEventsEnabled;
        this.tenantsExpectingServerAvailableEvents = ConcurrentHashMap.newKeySet();
        this.proxyConfigurationRegistry = proxyConfigurationRegistry;
        this.allowedRoutes = allowedRoutes;
        this.userInfoInjectionPointDetected = userInfoInjectionPointDetected;
    }

    TenantConfigContext createDefaultTenantConfig(Map<String, OidcTenantConfig> staticTenants, OidcTenantConfig defaultTenant) {
        String defaultTenantId = defaultTenant.tenantId().get();
        final OidcTenantConfig oidcConfig;
        if (isDefaultTenantDisabled(defaultTenant, !staticTenants.isEmpty())) {
            LOG.debugf("Default tenant is not configured and will be disabled"
                    + " because either 'TenantConfigResolver' which will resolve tenant configurations is registered"
                    + " or named tenants are configured.");
            oidcConfig = OidcTenantConfig.builder(defaultTenant).disableTenant().build();
        } else {
            oidcConfig = defaultTenant;
        }
        var defaultTenantInitializer = createStaticTenantContextCreator(oidcConfig, defaultTenantId);
        return createStaticTenantContext(oidcConfig, defaultTenantId, defaultTenantInitializer);
    }

    private static boolean isDefaultTenantDisabled(OidcTenantConfig defaultTenant, boolean foundNamedStaticTenants) {
        if (defaultTenant.tenantEnabled() && defaultTenant.authServerUrl().isEmpty() && defaultTenant.publicKey().isEmpty()
                && defaultTenant.certificateChain().trustStoreFile().isEmpty()
                && DEFAULT_TENANT_ID.equals(defaultTenant.tenantId().get())) {
            return foundNamedStaticTenants || Arc.requireContainer().instance(TenantConfigResolver.class).isAvailable();
        }
        return false;
    }

    Map<String, TenantConfigContext> createStaticTenantConfigs(Map<String, OidcTenantConfig> staticTenants,
            OidcTenantConfig defaultTenant) {
        final String defaultTenantId = defaultTenant.tenantId().get();
        Map<String, TenantConfigContext> staticTenantsConfig = new HashMap<>();
        for (var tenant : staticTenants.entrySet()) {
            createStaticTenantConfig(defaultTenantId, tenant.getKey(), tenant.getValue(), staticTenantsConfig);
        }
        return Map.copyOf(staticTenantsConfig);
    }

    Uni<TenantConfigContext> createDynamic(OidcTenantConfig oidcConfig) {
        var tenantId = oidcConfig.tenantId().orElseThrow();
        if (OidcUtils.DEFAULT_TENANT_ID.equals(tenantId)) {
            throw new ConfigurationException("Dynamic tenant ID cannot be same as the default tenant ID: " + tenantId);
        }
        return createTenantContext(oidcConfig, tenantId)
                .onFailure().transform(new Function<Throwable, Throwable>() {
                    @Override
                    public Throwable apply(Throwable t) {
                        return logTenantConfigContextFailure(t, tenantId);
                    }
                });
    }

    private void createStaticTenantConfig(String defaultTenantId, String tenantKey, OidcTenantConfig namedTenantConfig,
            Map<String, TenantConfigContext> staticTenantsConfig) {
        OidcCommonUtils.verifyConfigurationId(defaultTenantId, tenantKey, namedTenantConfig.tenantId());
        var staticTenantInitializer = createStaticTenantContextCreator(namedTenantConfig, tenantKey);
        staticTenantsConfig.put(tenantKey,
                createStaticTenantContext(namedTenantConfig, tenantKey, staticTenantInitializer));
    }

    private TenantConfigContext createStaticTenantContext(OidcTenantConfig oidcConfig, String tenantId,
            Supplier<Uni<TenantConfigContext>> staticTenantCreator) {

        Uni<TenantConfigContext> uniContext = createTenantContext(oidcConfig, tenantId);
        try {
            return uniContext.onFailure()
                    .recoverWithItem(new Function<Throwable, TenantConfigContext>() {
                        @Override
                        public TenantConfigContext apply(Throwable t) {
                            if (t instanceof OIDCException) {
                                LOG.warnf("Tenant '%s': '%s'."
                                        + " OIDC server is not available yet, an attempt to connect will be made during the first request."
                                        + " Access to resources protected by this tenant may fail"
                                        + " if OIDC server will not become available",
                                        tenantId, t.getMessage());
                                return TenantConfigContext.createNotReady(null, oidcConfig, staticTenantCreator,
                                        userInfoInjectionPointDetected);
                            }
                            logTenantConfigContextFailure(t, tenantId);
                            if (t instanceof ConfigurationException
                                    && !oidcConfig.authServerUrl().isPresent()
                                    && LaunchMode.DEVELOPMENT == LaunchMode.current()) {
                                // Let it start if it is a DEV mode and auth-server-url has not been configured yet
                                return TenantConfigContext.createNotReady(null, oidcConfig, staticTenantCreator,
                                        userInfoInjectionPointDetected);
                            }
                            // fail in all other cases
                            throw new OIDCException(t);
                        }
                    })
                    .await().atMost(oidcConfig.connectionTimeout());
        } catch (TimeoutException t2) {
            LOG.warnf("Tenant '%s': OIDC server is not available after a %d seconds timeout, an attempt to connect will be made"
                    + " during the first request. Access to resources protected by this tenant may fail if OIDC server"
                    + " will not become available", tenantId, oidcConfig.connectionTimeout().getSeconds());
            return TenantConfigContext.createNotReady(null, oidcConfig, staticTenantCreator, userInfoInjectionPointDetected);
        }
    }

    private Supplier<Uni<TenantConfigContext>> createStaticTenantContextCreator(OidcTenantConfig oidcConfig,
            String tenantId) {
        return new Supplier<Uni<TenantConfigContext>>() {
            @Override
            public Uni<TenantConfigContext> get() {
                return createTenantContext(oidcConfig, tenantId)
                        .onFailure().transform(new Function<Throwable, Throwable>() {
                            @Override
                            public Throwable apply(Throwable t) {
                                return logTenantConfigContextFailure(t, tenantId);
                            }
                        });
            }
        };
    }

    private Throwable logTenantConfigContextFailure(Throwable t, String tenantId) {
        LOG.debugf(
                "'%s' tenant is not initialized: '%s'. Access to resources protected by this tenant will fail.",
                tenantId, t.getMessage());
        return t;
    }

    @SuppressWarnings("resource")
    private Uni<TenantConfigContext> createTenantContext(OidcTenantConfig oidcConfig, String tenantId) {

        if (!oidcConfig.tenantEnabled()) {
            LOG.debugf("'%s' tenant configuration is disabled", tenantId);
            return TenantConfigContext.createReady(new OidcProvider(null, null, null), oidcConfig,
                    userInfoInjectionPointDetected);
        }

        if (oidcConfig.authServerUrl().isEmpty()) {
            if (oidcConfig.publicKey().isPresent() && oidcConfig.certificateChain().trustStoreFile().isPresent()) {
                throw new ConfigurationException("Both public key and certificate chain verification modes are enabled");
            }
            if (oidcConfig.publicKey().isPresent()) {
                return createTenantContextFromPublicKey(oidcConfig);
            }

            if (oidcConfig.certificateChain().trustStoreFile().isPresent()) {
                return createTenantContextToVerifyCertChain(oidcConfig);
            }
        }

        try {
            if (oidcConfig.authServerUrl().isEmpty()) {
                throw new ConfigurationException(
                        "'" + getConfigPropertyForTenant(tenantId, "auth-server-url") + "' property must be configured");
            }
            OidcCommonUtils.verifyEndpointUrl(oidcConfig.authServerUrl().get());
            OidcCommonUtils.verifyCommonConfiguration(oidcConfig, OidcUtils.isServiceApp(oidcConfig), true);
            verifyAllowedRoutes(oidcConfig, tenantId);
            if (ClientIdMetadataHandler.isClientIdMetadataUrl(oidcConfig)) {
                LOG.debugf("'%s' tenant client-id is a Client ID Metadata Document URL", tenantId);
                verifyClientIdMetadataConfiguration(oidcConfig, tenantId);
            } else if (OidcCommonUtils.isJwtPublicKeyConfigured(oidcConfig.credentials().jwt())) {
                throw new ConfigurationException(
                        "A JWT public key is configured for tenant '" + tenantId + "' but the Client ID Metadata"
                                + " Document is not enabled. The JWT public key can only be used with the Client ID"
                                + " Metadata Document");
            }
        } catch (ConfigurationException t) {
            return Uni.createFrom().failure(t);
        }

        if (oidcConfig.roles().source().orElse(null) == io.quarkus.oidc.runtime.OidcTenantConfig.Roles.Source.userinfo
                && !oidcConfig.authentication().userInfoRequired().orElse(false)) {
            throw new ConfigurationException(
                    "UserInfo is not required but UserInfo is expected to be the source of authorization roles");
        }
        if (oidcConfig.roles().source().orElse(null) == io.quarkus.oidc.runtime.OidcTenantConfig.Roles.Source.introspection
                && !oidcConfig.token().requireJwtIntrospectionOnly()) {
            LOG.debugf("Token introspection response is the source of roles for the tenant '%s' but '%s' is not enabled,"
                    + " this source of roles is only effective for opaque access tokens and for JWT access tokens"
                    + " whose verification has to fall back to the remote introspection", tenantId,
                    getConfigPropertyForTenant(tenantId, "token.require-jwt-introspection-only"));
        }
        if (oidcConfig.token().verifyAccessTokenWithUserInfo().orElse(false) && !OidcUtils.isWebApp(oidcConfig)
                && !oidcConfig.authentication().userInfoRequired().orElse(false)) {
            String propertyName = getConfigPropertyForTenant(tenantId, "token.verify-access-token-with-user-info");
            throw new ConfigurationException("UserInfo is not required but '%s' is enabled".formatted(propertyName));
        }
        if (!oidcConfig.authentication().idTokenRequired().orElse(true) && OidcUtils.isWebApp(oidcConfig)
                && StepUpAuthenticationPolicy.isEnabled()) {
            String propertyName = getConfigPropertyForTenant(tenantId, "authentication.id-token-required");
            // this can be false alarm in case Quarkus application have multiple tenants and 'acr' values are not
            // required for this tenant, which we cannot know
            LOG.warnf("Step Up Authentication is not supported for tenant '%s', because the internal IdToken is"
                    + " generated by Quarkus. Please see the '%s' configuration property documentation for more information",
                    tenantId, propertyName);
        }
        if (!oidcConfig.authentication().idTokenRequired().orElse(true)
                && !oidcConfig.authentication().userInfoRequired().orElse(false)
                && oidcConfig.token().verifyAccessTokenWithUserInfo().orElse(false)) {
            throw new ConfigurationException(
                    "UserInfo is not required for OIDC tenant '%s' but it will be needed to verify a code flow access token"
                            .formatted(tenantId));
        }

        if (!oidcConfig.discoveryEnabled().orElse(true)) {
            if (!OidcUtils.isServiceApp(oidcConfig)) {
                if (oidcConfig.authorizationPath().isEmpty() || oidcConfig.tokenPath().isEmpty()) {
                    String authorizationPathProperty = getConfigPropertyForTenant(tenantId, "authorization-path");
                    String tokenPathProperty = getConfigPropertyForTenant(tenantId, "token-path");
                    throw new ConfigurationException(
                            "'web-app' applications must have '" + authorizationPathProperty + "' and '" + tokenPathProperty
                                    + "' properties "
                                    + "set when the discovery is disabled.",
                            Set.of(authorizationPathProperty, tokenPathProperty));
                }
            }
            // JWK and introspection endpoints have to be set for both 'web-app' and 'service' applications
            if (oidcConfig.jwksPath().isEmpty() && oidcConfig.introspectionPath().isEmpty()) {
                if (!oidcConfig.authentication().idTokenRequired().orElse(true)
                        && oidcConfig.authentication().userInfoRequired().orElse(false)) {
                    LOG.debugf("tenant %s supports only UserInfo", oidcConfig.tenantId().get());
                } else if (OidcUtils.isServiceApp(oidcConfig)) {
                    throw new ConfigurationException(
                            "Either 'jwks-path' or 'introspection-path' properties must be set when the discovery is disabled.",
                            Set.of("quarkus.oidc.jwks-path", "quarkus.oidc.introspection-path"));
                }
            }
            if (oidcConfig.authentication().userInfoRequired().orElse(false) && oidcConfig.userInfoPath().isEmpty()) {
                String configProperty = getConfigPropertyForTenant(tenantId, "user-info-path");
                throw new ConfigurationException(
                        "UserInfo is required but '" + configProperty + "' is not configured.",
                        Set.of(configProperty));
            }
        }

        if (OidcUtils.isServiceApp(oidcConfig)) {
            if (oidcConfig.token().refreshExpired()) {
                throw new ConfigurationException(
                        "The '" + getConfigPropertyForTenant(tenantId, "token.refresh-expired")
                                + "' property can only be enabled for "
                                + io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType.WEB_APP
                                + " application types");
            }
            if (oidcConfig.token().refreshTokenTimeSkew().isPresent()) {
                throw new ConfigurationException(
                        "The '" + getConfigPropertyForTenant(tenantId, "token.refresh-token-time-skew")
                                + "' property can only be enabled for "
                                + io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType.WEB_APP
                                + " application types");
            }
            if (oidcConfig.logout().path().isPresent()) {
                throw new ConfigurationException(
                        "The '" + getConfigPropertyForTenant(tenantId, "logout.path") + "' property can only be enabled for "
                                + io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType.WEB_APP + " application types");
            }
            if (oidcConfig.roles().source().isPresent()
                    && oidcConfig.roles().source().get() == io.quarkus.oidc.runtime.OidcTenantConfig.Roles.Source.idtoken) {
                throw new ConfigurationException(
                        "The '" + getConfigPropertyForTenant(tenantId, "roles.source")
                                + "' property can only be set to 'idtoken' for "
                                + io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType.WEB_APP
                                + " application types");
            }
        } else {
            if (oidcConfig.authentication().sessionAgeExtension().isPresent()
                    && !oidcConfig.token().refreshExpired()) {
                LOG.warn(
                        "Session age extension will not be effective because 'quarkus.oidc.token.refresh-expired=true' is not set");
            }
            if (!oidcConfig.token().refreshExpired()
                    && !oidcConfig.token().refreshTokenCacheTimeToLive().isZero()) {
                throw new ConfigurationException(
                        "'" + getConfigPropertyForTenant(tenantId, "token.refresh-expired")
                                + "' must be enabled to use '"
                                + getConfigPropertyForTenant(tenantId, "token.refresh-token-cache-time-to-live")
                                + "'");
            }
        }

        if (oidcConfig.tokenStateManager()
                .strategy() != io.quarkus.oidc.runtime.OidcTenantConfig.TokenStateManager.Strategy.KEEP_ALL_TOKENS) {

            if (oidcConfig.authentication().userInfoRequired().orElse(false)
                    || oidcConfig.roles().source()
                            .orElse(null) == io.quarkus.oidc.runtime.OidcTenantConfig.Roles.Source.userinfo) {
                throw new ConfigurationException(
                        "UserInfo is required but DefaultTokenStateManager is configured to not keep the access token");
            }
            if (oidcConfig.roles().source().orElse(null) == io.quarkus.oidc.runtime.OidcTenantConfig.Roles.Source.accesstoken) {
                throw new ConfigurationException(
                        "Access token is required to check the roles but DefaultTokenStateManager is configured to not keep the access token");
            }
            if (oidcConfig.roles().source()
                    .orElse(null) == io.quarkus.oidc.runtime.OidcTenantConfig.Roles.Source.introspection) {
                throw new ConfigurationException(
                        "Access token is required to introspect it and check the roles but DefaultTokenStateManager is configured to not keep the access token");
            }
        }

        if (oidcConfig.token().verifyAccessTokenWithUserInfo().orElse(false)) {
            if (!oidcConfig.discoveryEnabled().orElse(true)) {
                if (oidcConfig.userInfoPath().isEmpty()) {
                    throw new ConfigurationException(
                            "UserInfo path is missing but 'verifyAccessTokenWithUserInfo' is enabled");
                }
                if (oidcConfig.introspectionPath().isPresent()) {
                    throw new ConfigurationException(
                            "Introspection path is configured and 'verifyAccessTokenWithUserInfo' is enabled, these options are mutually exclusive");
                }
            }
        }

        if (!oidcConfig.token().issuedAtRequired() && oidcConfig.token().age().isPresent()) {
            String tokenIssuedAtRequired = getConfigPropertyForTenant(tenantId, "token.issued-at-required");
            String tokenAge = getConfigPropertyForTenant(tenantId, "token.age");
            throw new ConfigurationException(
                    "The '" + tokenIssuedAtRequired + "' can only be set to false if '" + tokenAge + "' is not set." +
                            " Either set '" + tokenIssuedAtRequired + "' to true or do not set '" + tokenAge + "'.",
                    Set.of(tokenIssuedAtRequired, tokenAge));
        }

        if (oidcConfig.logout().backchannel().path().isPresent()) {
            String logoutTokenKey = oidcConfig.logout().backchannel().logoutTokenKey();
            String logoutTokenKeyProperty = getConfigPropertyForTenant(tenantId, "logout.backchannel.logout-token-key");
            boolean logoutTokenKeyIsSid = OidcConstants.BACK_CHANNEL_LOGOUT_SID_CLAIM.equals(logoutTokenKey);
            if (!logoutTokenKeyIsSid && !Claims.sub.name().equals(logoutTokenKey)) {
                throw new ConfigurationException(
                        "The '%s' property must be set to either 'sub' or 'sid' but it is set to '%s'"
                                .formatted(logoutTokenKeyProperty, logoutTokenKey),
                        Set.of(logoutTokenKeyProperty));
            }
            if (logoutTokenKeyIsSid && oidcConfig.logout().backchannel().logoutAllSessions()) {
                String logoutAllSessionsProperty = getConfigPropertyForTenant(tenantId,
                        "logout.backchannel.logout-all-sessions");
                throw new ConfigurationException(
                        ("The '%s' property can not be enabled when the '%s' property is set to 'sid'"
                                + " because logout tokens with the 'sid' claim always identify a single session")
                                .formatted(logoutAllSessionsProperty, logoutTokenKeyProperty),
                        Set.of(logoutAllSessionsProperty, logoutTokenKeyProperty));
            }
        }

        if (!DPOP_SCHEME.equalsIgnoreCase(oidcConfig.token().authorizationScheme())) {
            boolean dpopExplicitlyConfigured = oidcConfig.dpop().proofAge().toMinutes() != 2;
            if (dpopExplicitlyConfigured) {
                String tokenAuthorizationScheme = getConfigPropertyForTenant(tenantId, "token.authorization-scheme");
                throw new ConfigurationException(
                        "DPoP properties are configured for tenant '%s', but the '%s' is not set to 'DPoP'"
                                .formatted(tenantId, tokenAuthorizationScheme));
            }
        }

        return createOidcProvider(oidcConfig)
                .flatMap(p -> TenantConfigContext.createReady(p, oidcConfig, userInfoInjectionPointDetected));
    }

    private void verifyAllowedRoutes(OidcTenantConfig oidcConfig, String tenantId) {
        if (!allowedRoutes.contains(OidcRoute.BACKCHANNEL_LOGOUT) && oidcConfig.logout().backchannel().path().isPresent()) {
            LOG.warnf("'%s' is configured but the 'backchannel-logout' route is not in"
                    + " 'quarkus.oidc.allowed-routes'; this tenant will not support back-channel logout",
                    getConfigPropertyForTenant(tenantId, "logout.backchannel.path"), tenantId);
        }
        if (!allowedRoutes.contains(OidcRoute.RESOURCE_METADATA) && oidcConfig.resourceMetadata().enabled()) {
            LOG.warnf("'%s' is enabled but the 'resource-metadata' route is not in"
                    + " 'quarkus.oidc.allowed-routes'; this tenant will not provide protected resource metadata",
                    getConfigPropertyForTenant(tenantId, "resource-metadata.enabled"), tenantId);
        }
        if (!allowedRoutes.contains(OidcRoute.CLIENT_ID_METADATA)
                && ClientIdMetadataHandler.isClientIdMetadataUrl(oidcConfig)) {
            LOG.warnf("'%s' is a Client ID Metadata Document URL but the 'client-id-metadata' route is not in"
                    + " 'quarkus.oidc.allowed-routes'; this tenant will not publish its Client ID Metadata Document",
                    getConfigPropertyForTenant(tenantId, "client-id"));
        }
    }

    static String getConfigPropertyForTenant(String tenantId, String configSubKey) {
        if (DEFAULT_TENANT_ID.equals(tenantId)) {
            return "quarkus.oidc." + configSubKey;
        } else {
            return "quarkus.oidc." + tenantId + "." + configSubKey;
        }
    }

    private static boolean hasDotPathSegment(String rawPath) {
        for (String segment : rawPath.split("/")) {
            String decodedSegment = segment.replace("%2e", ".").replace("%2E", ".");
            if (".".equals(decodedSegment) || "..".equals(decodedSegment)) {
                return true;
            }
        }
        return false;
    }

    static void verifyClientIdMetadataConfiguration(OidcTenantConfig oidcConfig, String tenantId) {
        if (OidcUtils.isServiceApp(oidcConfig)) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-id")
                            + "' Client ID Metadata Document URL can not be currently used with 'service' applications");
        }

        final URI clientIdUri;
        try {
            clientIdUri = URI.create(oidcConfig.clientId().get());
        } catch (IllegalArgumentException ex) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-id")
                            + "' Client ID Metadata Document URL is not a valid URL",
                    ex);
        }

        if (clientIdUri.getRawPath() == null || clientIdUri.getRawPath().isEmpty()
                || "/".equals(clientIdUri.getRawPath())) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-id")
                            + "' Client ID Metadata Document URL must have a path component");
        }

        if (hasDotPathSegment(clientIdUri.getRawPath())) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-id")
                            + "' Client ID Metadata Document URL must not contain single-dot or double-dot path"
                            + " components");
        }

        if (clientIdUri.getRawUserInfo() != null) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-id")
                            + "' Client ID Metadata Document URL must not contain a userinfo component");
        }

        if (clientIdUri.getRawQuery() != null) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-id")
                            + "' Client ID Metadata Document URL must not contain a query component");
        }

        if (clientIdUri.getRawFragment() != null) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-id")
                            + "' Client ID Metadata Document URL must not contain a fragment component");
        }

        if (oidcConfig.clientName().isEmpty()) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "client-name")
                            + "' must be set when the client-id is a Client ID Metadata Document URL");
        }

        var credentials = oidcConfig.credentials();
        if (credentials.secret().isPresent()
                || credentials.clientSecret().value().isPresent()
                || credentials.clientSecret().provider().key().isPresent()
                || credentials.jwt().secret().isPresent()
                || credentials.jwt().secretProvider().key().isPresent()) {
            throw new ConfigurationException(
                    "Client ID Metadata Document does not permit shared secret authentication methods"
                            + " for tenant '" + tenantId + "'."
                            + " Use 'private_key_jwt' or remove the client secret configuration");
        }

        boolean hasPrivateKey = OidcCommonUtils.isJwtPrivateKeyConfigured(credentials.jwt());
        boolean hasPublicKey = OidcCommonUtils.isJwtPublicKeyConfigured(credentials.jwt());
        if (hasPrivateKey && !hasPublicKey) {
            throw new ConfigurationException(
                    "A JWT private key is configured for tenant '" + tenantId + "' but no JWT public key is set."
                            + " A JWT public key must be configured for the authorization server to verify"
                            + " the private key client assertion signature");
        }
        if (hasPublicKey && !hasPrivateKey) {
            throw new ConfigurationException(
                    "A JWT public key is configured for tenant '" + tenantId + "' but no JWT private key is set."
                            + " The JWT public key can not be used without a JWT private key");
        }

        if (oidcConfig.authentication().redirectPath().isEmpty()) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "authentication.redirect-path")
                            + "' must be set when the client-id is a Client ID Metadata Document URL");
        }

        String redirectPath = oidcConfig.authentication().redirectPath().get();
        if (redirectPath.startsWith("//")) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "authentication.redirect-path")
                            + "' must not start with '//'");
        }

        final URI redirectPathUri;
        try {
            redirectPathUri = URI.create(redirectPath);
        } catch (IllegalArgumentException ex) {
            throw new ConfigurationException(
                    "'" + getConfigPropertyForTenant(tenantId, "authentication.redirect-path")
                            + "' is not a valid URI",
                    ex);
        }

        if (redirectPathUri.isAbsolute()) {
            String clientIdAuthority = OidcUtils.getUriAuthority(clientIdUri);
            if (!redirectPath.startsWith(clientIdAuthority)) {
                throw new ConfigurationException(
                        "'" + getConfigPropertyForTenant(tenantId, "authentication.redirect-path")
                                + "' authority must match the client-id URL authority");
            }
        }
    }

    private Uni<TenantConfigContext> createTenantContextFromPublicKey(OidcTenantConfig oidcConfig) {
        if (!OidcUtils.isServiceApp(oidcConfig)) {
            throw new ConfigurationException("'public-key' property can only be used with the 'service' applications");
        }
        LOG.debug("'public-key' property for the local token verification is set,"
                + " no connection to the OIDC server will be created");

        return TenantConfigContext.createReady(new OidcProvider(oidcConfig.publicKey().get(), oidcConfig), oidcConfig,
                userInfoInjectionPointDetected);
    }

    private Uni<TenantConfigContext> createTenantContextToVerifyCertChain(OidcTenantConfig oidcConfig) {
        if (!OidcUtils.isServiceApp(oidcConfig)) {
            throw new ConfigurationException(
                    "Currently only 'service' applications can be used to verify tokens with inlined certificate chains");
        }

        return TenantConfigContext.createReady(new OidcProvider(null, oidcConfig), oidcConfig, userInfoInjectionPointDetected);
    }

    private OIDCException toOidcException(Throwable cause, String authServerUrl, String tenantId) {
        final String message = OidcCommonUtils.formatConnectionErrorMessage(authServerUrl);
        LOG.warn(message);
        fireOidcServerNotAvailableEvent(authServerUrl, tenantId);
        return new OIDCException("OIDC Server is not available", cause);
    }

    private Uni<OidcProvider> createOidcProvider(OidcTenantConfig oidcConfig) {
        return createOidcClientUni(oidcConfig)
                .flatMap(new Function<OidcProviderClientImpl, Uni<? extends OidcProvider>>() {
                    @Override
                    public Uni<OidcProvider> apply(OidcProviderClientImpl client) {
                        if (oidcConfig.jwks().resolveEarly()
                                && client.getMetadata().getJsonWebKeySetUri() != null
                                && !oidcConfig.token().requireJwtIntrospectionOnly()) {
                            return getJsonWebSetUni(client, oidcConfig).onItem()
                                    .transform(new Function<JsonWebKeySet, OidcProvider>() {
                                        @Override
                                        public OidcProvider apply(JsonWebKeySet jwks) {
                                            return new OidcProvider(client, oidcConfig, jwks);
                                        }
                                    });
                        } else {
                            return Uni.createFrom()
                                    .item(new OidcProvider(client, oidcConfig, null));
                        }
                    }
                });
    }

    private Uni<JsonWebKeySet> getJsonWebSetUni(OidcProviderClientImpl client, OidcTenantConfig oidcConfig) {
        if (!oidcConfig.discoveryEnabled().orElse(true)) {
            String tenantId = oidcConfig.tenantId().orElse(DEFAULT_TENANT_ID);
            if (shouldFireOidcServerAvailableEvent(tenantId)) {
                return getJsonWebSetUniWhenDiscoveryDisabled(client, oidcConfig)
                        .invoke(new Runnable() {
                            @Override
                            public void run() {
                                fireOidcServerAvailableEvent(oidcConfig.authServerUrl().get(), tenantId);
                            }
                        });
            }
            return getJsonWebSetUniWhenDiscoveryDisabled(client, oidcConfig);
        } else {
            return client.getJsonWebKeySet(null);
        }
    }

    private Uni<JsonWebKeySet> getJsonWebSetUniWhenDiscoveryDisabled(OidcProviderClientImpl client,
            OidcTenantConfig oidcConfig) {
        final long connectionDelayInMillisecs = OidcCommonUtils.getConnectionDelayInMillis(oidcConfig);
        return client.getJsonWebKeySet(null).onFailure(OidcCommonUtils.oidcEndpointNotAvailable())
                .retry()
                .withBackOff(OidcCommonUtils.CONNECTION_BACKOFF_DURATION, OidcCommonUtils.CONNECTION_BACKOFF_DURATION)
                .expireIn(connectionDelayInMillisecs)
                .onFailure()
                .transform(new Function<Throwable, Throwable>() {
                    @Override
                    public Throwable apply(Throwable t) {
                        return toOidcException(t, oidcConfig.authServerUrl().get(),
                                oidcConfig.tenantId().orElse(DEFAULT_TENANT_ID));
                    }
                })
                .onFailure()
                .invoke(client::close);
    }

    private Uni<OidcProviderClientImpl> createOidcClientUni(OidcTenantConfig oidcConfig) {

        try {
            OidcCommonUtils.validateCredentialsForAllEndpoints(oidcConfig.credentials(), true);
        } catch (ConfigurationException e) {
            return Uni.createFrom().failure(e);
        }

        var mutinyVertx = new io.vertx.mutiny.core.Vertx(vertx);
        OidcWebClient client = OidcWebClient.create(oidcConfig, tlsSupport, mutinyVertx, proxyConfigurationRegistry,
                "OIDC tenant `" + oidcConfig.tenantId().get() + "`");

        Map<OidcEndpoint.Type, List<OidcRequestFilter>> oidcRequestFilters = OidcUtils.getOidcRequestFilters(oidcConfig);
        Map<OidcEndpoint.Type, List<OidcResponseFilter>> oidcResponseFilters = OidcUtils.getOidcResponseFilters(oidcConfig);

        return OidcProviderClientImpl.of(client, vertx,
                clientCredentials -> createOidcConfigurationMetadata(oidcConfig, client, oidcRequestFilters,
                        oidcResponseFilters, clientCredentials, mutinyVertx),
                oidcConfig, oidcRequestFilters, oidcResponseFilters);
    }

    private Uni<OidcConfigurationMetadata> createOidcConfigurationMetadata(OidcTenantConfig oidcConfig, OidcWebClient client,
            Map<OidcEndpoint.Type, List<OidcRequestFilter>> oidcRequestFilters,
            Map<OidcEndpoint.Type, List<OidcResponseFilter>> oidcResponseFilters,
            OidcProviderClientImpl.ClientCredentials clientCredentials,
            io.vertx.mutiny.core.Vertx mutinyVertx) {

        String authServerUriString = OidcCommonUtils.getAuthServerUrl(oidcConfig);

        final Uni<OidcConfigurationMetadata> metadataUni;
        if (!oidcConfig.discoveryEnabled().orElse(true)) {
            metadataUni = Uni.createFrom().item(createLocalMetadata(oidcConfig, authServerUriString));
        } else {
            final long connectionDelayInMillisecs = OidcCommonUtils.getConnectionDelayInMillis(oidcConfig);
            final String discoveryUri = OidcCommonUtils.getDiscoveryUri(authServerUriString, oidcConfig.discoveryPath());
            OidcRequestContextProperties contextProps = new OidcRequestContextProperties(
                    Map.of(OidcUtils.TENANT_ID_ATTRIBUTE, oidcConfig.tenantId().orElse(OidcUtils.DEFAULT_TENANT_ID)));
            final Map<OidcEndpoint.Type, List<OidcRequestFilter>> discoveryFilters;
            if (oidcConfig.credentials().forAllEndpoints()) {
                discoveryFilters = new HashMap<>(oidcRequestFilters);
                OidcRequestFilter authFilter = new OidcRequestFilter() {
                    @Override
                    public Uni<Void> filter(OidcRequestFilterContext context) {
                        return OidcProviderClientImpl.withAsyncCredentials(clientCredentials.clientAssertionProvider())
                                .invoke(asyncCredentials -> OidcProviderClientImpl.setHttpAuthorizationForDiscovery(
                                        context.request(),
                                        clientCredentials, oidcConfig, asyncCredentials))
                                .replaceWithVoid();
                    }
                };
                discoveryFilters.computeIfAbsent(OidcEndpoint.Type.DISCOVERY, k -> new ArrayList<>()).add(authFilter);
            } else {
                discoveryFilters = oidcRequestFilters;
            }
            metadataUni = OidcCommonUtils
                    .discoverMetadata(client, discoveryFilters, contextProps, oidcResponseFilters, discoveryUri,
                            connectionDelayInMillisecs,
                            mutinyVertx,
                            oidcConfig.useBlockingDnsLookup())
                    .onItem()
                    .transform(new Function<JsonObject, OidcConfigurationMetadata>() {
                        @Override
                        public OidcConfigurationMetadata apply(JsonObject json) {
                            return new OidcConfigurationMetadata(json, createLocalMetadata(oidcConfig, authServerUriString),
                                    discoveryUri);
                        }
                    });
        }
        return metadataUni.onItemOrFailure()
                .transformToUni(
                        new BiFunction<OidcConfigurationMetadata, Throwable, Uni<? extends OidcConfigurationMetadata>>() {

                            @Override
                            public Uni<OidcConfigurationMetadata> apply(OidcConfigurationMetadata metadata, Throwable t) {
                                String tenantId = oidcConfig.tenantId().orElse(DEFAULT_TENANT_ID);
                                if (t != null) {
                                    return Uni.createFrom().failure(toOidcException(t, authServerUriString, tenantId));
                                }
                                if (shouldFireOidcServerAvailableEvent(tenantId)) {
                                    fireOidcServerAvailableEvent(authServerUriString, tenantId);
                                }
                                if (metadata == null) {
                                    return Uni.createFrom().failure(new ConfigurationException(
                                            "OpenId Connect Provider configuration metadata is not configured and can not be discovered"));
                                }
                                if (oidcConfig.logout().path().isPresent()) {
                                    if (oidcConfig.endSessionPath().isEmpty() && metadata.getEndSessionUri() == null) {
                                        return Uni.createFrom().failure(new ConfigurationException(
                                                "The application supports RP-Initiated Logout but the OpenID Provider does not advertise the end_session_endpoint"));
                                    }
                                }
                                if (oidcConfig.authentication().userInfoRequired().orElse(false)
                                        && metadata.getUserInfoUri() == null) {
                                    return Uni.createFrom().failure(new ConfigurationException(
                                            "UserInfo is required but the OpenID Provider UserInfo endpoint is not configured."
                                                    + " Use '%s' if the discovery is disabled."
                                                            .formatted(
                                                                    getConfigPropertyForTenant(tenantId, "user-info-path"))));
                                }
                                if (OidcUtils.isParEnabled(oidcConfig.authentication(), metadata)) {
                                    if (metadata.getPushedAuthorizationRequestUri() == null) {
                                        String exceptionMessage = ("OIDC tenant '%s' has enabled the pushed authorization requests, but "
                                                + "the OpenID Provider PAR endpoint is not configured. Use '%s' if the discovery is disabled.")
                                                .formatted(tenantId,
                                                        getConfigPropertyForTenant(tenantId, "authentication.par.path"));
                                        return Uni.createFrom().failure(new ConfigurationException(exceptionMessage));
                                    }
                                    if (!LaunchMode.current().isDevOrTest()
                                            && !"https".startsWith(metadata.getPushedAuthorizationRequestUri().toLowerCase())) {
                                        LOG.debugf("OIDC tenant '%s' has the OpenID Provider PAR endpoint '%s', " +
                                                "however the HTTPS scheme is required by the specification. Proceeding" +
                                                " with HTTP assuming a secure internal network or proxy.", tenantId,
                                                metadata.getPushedAuthorizationRequestUri());
                                    }

                                    boolean clientSecretQueryAuthentication = oidcConfig.credentials().clientSecret().method()
                                            .orElse(null) == OidcClientCommonConfig.Credentials.Secret.Method.QUERY;
                                    if (clientSecretQueryAuthentication) {
                                        String exceptionMessage = ("OIDC tenant '%s' has enabled the pushed authorization requests, "
                                                + "and uses the client authentication method 'query'. Please set different"
                                                + " client authentication method").formatted(tenantId);
                                        return Uni.createFrom().failure(new ConfigurationException(exceptionMessage));
                                    }
                                }
                                return Uni.createFrom().item(metadata);
                            }

                        });
    }

    private OidcConfigurationMetadata createLocalMetadata(OidcTenantConfig oidcConfig, String authServerUriString) {
        String tokenUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString, oidcConfig.tokenPath());
        String introspectionUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString,
                oidcConfig.introspectionPath());
        String authorizationUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString,
                oidcConfig.authorizationPath());
        String jwksUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString, oidcConfig.jwksPath());
        String userInfoUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString, oidcConfig.userInfoPath());
        String endSessionUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString, oidcConfig.endSessionPath());
        String registrationUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString, oidcConfig.registrationPath());
        String revocationUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString, oidcConfig.revokePath());
        String pushedAuthorizationRequestUri = OidcCommonUtils.getOidcEndpointUrl(authServerUriString,
                oidcConfig.authentication().par().path());
        return new OidcConfigurationMetadata(tokenUri,
                introspectionUri, authorizationUri, jwksUri, userInfoUri, endSessionUri, registrationUri, revocationUri,
                oidcConfig.token().issuer().orElse(null), pushedAuthorizationRequestUri);
    }

    private void fireOidcServerNotAvailableEvent(String authServerUrl, String tenantId) {
        if (fireOidcServerEvent(authServerUrl, OIDC_SERVER_NOT_AVAILABLE)) {
            tenantsExpectingServerAvailableEvents.add(tenantId);
        }
    }

    private void fireOidcServerAvailableEvent(String authServerUrl, String tenantId) {
        if (fireOidcServerEvent(authServerUrl, OIDC_SERVER_AVAILABLE)) {
            tenantsExpectingServerAvailableEvents.remove(tenantId);
        }
    }

    private boolean shouldFireOidcServerAvailableEvent(String tenantId) {
        return tenantsExpectingServerAvailableEvents.contains(tenantId);
    }

    private boolean fireOidcServerEvent(String authServerUrl, SecurityEvent.Type eventType) {
        if (securityEventsEnabled) {
            SecurityEventHelper.fire(
                    Arc.container().beanManager().getEvent().select(SecurityEvent.class),
                    new SecurityEvent(eventType, Map.of(AUTH_SERVER_URL, authServerUrl)));
            return true;
        }
        return false;
    }
}
