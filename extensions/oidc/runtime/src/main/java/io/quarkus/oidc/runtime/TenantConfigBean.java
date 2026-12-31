package io.quarkus.oidc.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.jboss.logging.Logger;

import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.proxy.ProxyConfigurationRegistry;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;

public final class TenantConfigBean {

    private static final Logger LOG = Logger.getLogger(TenantConfigBean.class);
    private static final int DELAY_5_SECONDS = 5000;

    private final Map<String, TenantConfigContext> staticTenantsConfig;
    private final Map<String, TenantConfigContext> dynamicTenantsConfig;
    private final TenantConfigContext defaultTenant;
    private final TenantContextFactory tenantContextFactory;
    private final boolean defaultTokenCacheActive;

    TenantConfigBean(Vertx vertx, TlsConfigurationRegistry tlsConfigurationRegistry, OidcImpl oidc,
            boolean securityEventsEnabled, ProxyConfigurationRegistry proxyConfigurationRegistry,
            Set<OidcRoute> allowedRoutes, boolean userInfoInjectionPointDetected, boolean defaultTokenCacheActive) {
        this.defaultTokenCacheActive = defaultTokenCacheActive;
        verifyDefaultCacheTenantId(oidc.getDefaultTenantConfig());
        oidc.getStaticTenantConfigs().values().forEach(this::verifyDefaultCacheTenantId);
        this.tenantContextFactory = new TenantContextFactory(vertx, tlsConfigurationRegistry, securityEventsEnabled,
                proxyConfigurationRegistry, allowedRoutes, userInfoInjectionPointDetected);
        this.dynamicTenantsConfig = new ConcurrentHashMap<>();

        this.staticTenantsConfig = tenantContextFactory.createStaticTenantConfigs(oidc.getStaticTenantConfigs(),
                oidc.getDefaultTenantConfig());
        this.defaultTenant = tenantContextFactory.createDefaultTenantConfig(oidc.getStaticTenantConfigs(),
                oidc.getDefaultTenantConfig());
        verifyTenantIds();
    }

    private void verifyTenantIds() {
        for (TenantConfigContext tenant : getAllTenantConfigs()) {
            OidcUtils.verifyTenantId(tenant.getOidcTenantConfig(), this);
        }
    }

    private void verifyDefaultCacheTenantId(OidcTenantConfig oidcConfig) {
        if (defaultTokenCacheActive && oidcConfig.tenantEnabled() && OidcUtils.isServiceApp(oidcConfig)
                && oidcConfig.tenantId().orElseThrow().indexOf('|') >= 0) {
            throw new ConfigurationException("OIDC service tenant id '" + oidcConfig.tenantId().get()
                    + "' cannot contain '|' while the default token cache is active");
        }
    }

    Uni<TenantConfigContext> createDynamicTenantContext(OidcTenantConfig oidcConfig) {
        var tenantId = oidcConfig.tenantId().orElseThrow();
        verifyDefaultCacheTenantId(oidcConfig);

        var tenant = dynamicTenantsConfig.get(tenantId);
        if (tenant != null) {
            return Uni.createFrom().item(tenant);
        }

        return tenantContextFactory.createDynamic(oidcConfig).onItem().transform(
                new Function<TenantConfigContext, TenantConfigContext>() {
                    @Override
                    public TenantConfigContext apply(TenantConfigContext t) {
                        var previousValue = dynamicTenantsConfig.putIfAbsent(tenantId, t);
                        if (previousValue == null) {
                            try {
                                // the ids of the existing tenants may start with the new tenant id as well
                                verifyTenantIds();
                            } catch (ConfigurationException ex) {
                                dynamicTenantsConfig.remove(tenantId);
                                if (t.provider() != null) {
                                    t.provider().close();
                                }
                                throw ex;
                            }
                            BackChannelLogoutHandler.fireBackChannelLogoutReadyEvent(oidcConfig);
                            ResourceMetadataHandler.fireResourceMetadataReadyEvent(oidcConfig);
                            ClientIdMetadataHandler.fireClientIdMetadataReadyEvent(oidcConfig);
                            AttestationJwksHandler.fireAttestationJwksReadyEvent(oidcConfig);
                        }
                        return t;
                    }
                });
    }

    Uni<TenantConfigContext> updateDynamicTenantContext(OidcTenantConfig oidcConfig) {
        var tenantId = oidcConfig.tenantId().orElseThrow();
        verifyDefaultCacheTenantId(oidcConfig);
        var tenant = dynamicTenantsConfig.get(tenantId);
        if (tenant != null) {
            LOG.debugf("Updating the resolved tenant %s configuration with a new configuration", tenantId);
            var newTenant = new TenantConfigContextImpl(tenant, oidcConfig,
                    tenantContextFactory.userInfoInjectionPointDetected);
            dynamicTenantsConfig.put(tenantId, newTenant);
            BackChannelLogoutHandler.fireBackChannelLogoutChangedEvent(oidcConfig, tenant);
            ResourceMetadataHandler.fireResourceMetadataChangedEvent(oidcConfig, tenant);
            ClientIdMetadataHandler.fireClientIdMetadataChangedEvent(oidcConfig, tenant);
            AttestationJwksHandler.fireAttestationJwksChangedEvent(oidcConfig, tenant);
            return Uni.createFrom().item(newTenant);
        } else {
            return createDynamicTenantContext(oidcConfig);
        }
    }

    Uni<TenantConfigContext> replaceDynamicTenantContext(OidcTenantConfig oidcConfig, Vertx vertx) {
        var tenantId = oidcConfig.tenantId().orElseThrow();
        verifyDefaultCacheTenantId(oidcConfig);
        LOG.debugf("Replacing the resolved tenant %s configuration with a new configuration", tenantId);
        var previousContext = dynamicTenantsConfig.remove(tenantId);
        if (previousContext != null && previousContext.provider() != null) {
            // even though we are replacing the context, it could be that other HTTP request is currently using it
            vertx.setTimer(DELAY_5_SECONDS, ignored -> previousContext.provider().close());
        }
        return createDynamicTenantContext(oidcConfig);
    }

    public Map<String, TenantConfigContext> getStaticTenantsConfig() {
        return staticTenantsConfig;
    }

    List<TenantConfigContext> getAllTenantConfigs() {
        List<TenantConfigContext> result = new ArrayList<>();
        result.add(getDefaultTenant());
        result.addAll(getStaticTenantsConfig().values());
        result.addAll(dynamicTenantsConfig.values());
        return result;
    }

    public TenantConfigContext getStaticTenant(String tenantId) {
        return staticTenantsConfig.get(tenantId);
    }

    /**
     * @return true if the tenant id is an id of the default, static or already created dynamic tenant
     */
    boolean isKnownTenantId(String tenantId) {
        return OidcUtils.DEFAULT_TENANT_ID.equals(tenantId) || staticTenantsConfig.containsKey(tenantId)
                || dynamicTenantsConfig.containsKey(tenantId);
    }

    /**
     * @return configuration of the static or already created dynamic tenant, null if there is no such tenant
     */
    OidcTenantConfig getTenantConfig(String tenantId) {
        TenantConfigContext tenant = staticTenantsConfig.get(tenantId);
        if (tenant == null) {
            tenant = dynamicTenantsConfig.get(tenantId);
        }
        return tenant == null ? null : tenant.getOidcTenantConfig();
    }

    public TenantConfigContext getDefaultTenant() {
        return defaultTenant;
    }

    public TenantConfigContext getDynamicTenant(String tenantId) {
        return dynamicTenantsConfig.get(tenantId);
    }

    public void close() {
        if (defaultTenant != null && defaultTenant.provider() != null) {
            defaultTenant.provider().close();
        }
        for (var i : staticTenantsConfig.values()) {
            if (i.provider() != null) {
                i.provider().close();
            }
        }
        for (var i : dynamicTenantsConfig.values()) {
            if (i.provider() != null) {
                i.provider().close();
            }
        }
    }
}
