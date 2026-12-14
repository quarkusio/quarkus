package io.quarkus.oidc.runtime;

import static io.quarkus.runtime.configuration.DurationConverter.parseDuration;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import jakarta.enterprise.util.TypeLiteral;

import org.jboss.logging.Logger;

import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.arc.SyntheticCreationalContext;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.oidc.DPoPNonceProvider;
import io.quarkus.oidc.Oidc;
import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.oidc.TenantIdentityProvider;
import io.quarkus.proxy.ProxyConfigurationRegistry;
import io.quarkus.runtime.annotations.Recorder;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.runtime.SecurityConfig;
import io.quarkus.security.spi.runtime.BlockingSecurityExecutor;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.ext.web.RoutingContext;

@Recorder
public class OidcRecorder {
    public static final String ACR_VALUES_TO_MAX_AGE_SEPARATOR = "@#$%@";

    static final Logger LOG = Logger.getLogger(OidcRecorder.class);

    public static TenantConfigBean createTenantConfigBean(Vertx vertx, TlsConfigurationRegistry tlsConfigurationRegistry,
            ProxyConfigurationRegistry proxyConfigurationRegistry, OidcConfig oidcConfig, SecurityConfig securityConfig,
            ArcContainer container, List<OidcRoute> allowedRoutes, boolean userInfoInjectionPointDetected,
            boolean defaultTokenCacheEnabled) {
        final OidcImpl oidc = new OidcImpl(oidcConfig);
        container.beanManager().getEvent().select(Oidc.class).fire(oidc);
        return new TenantConfigBean(vertx, tlsConfigurationRegistry, oidc, securityConfig.events().enabled(),
                proxyConfigurationRegistry, Set.copyOf(allowedRoutes), userInfoInjectionPointDetected,
                defaultTokenCacheEnabled && oidcConfig.tokenCache().maxSize() > 0);
    }

    public static Function<String, Consumer<RoutingContext>> tenantResolverInterceptorCreator() {
        return new Function<String, Consumer<RoutingContext>>() {
            @Override
            public Consumer<RoutingContext> apply(String tenantId) {
                return new Consumer<RoutingContext>() {
                    @Override
                    public void accept(RoutingContext routingContext) {
                        OidcTenantConfig tenantConfig = routingContext.get(OidcTenantConfig.class.getName());
                        if (tenantConfig != null) {
                            // authentication has happened before @Tenant annotation was matched with the HTTP request
                            String tenantUsedForAuth = tenantConfig.tenantId().orElse(null);
                            if (tenantId.equals(tenantUsedForAuth)) {
                                // @Tenant selects the same tenant as already selected
                                return;
                            } else {
                                // @Tenant selects the different tenant than already selected
                                throw new AuthenticationFailedException(
                                        """
                                                The '%1$s' selected with the @Tenant annotation must be used to authenticate
                                                the request but it was already authenticated with the '%2$s' tenant. It
                                                can happen if the '%1$s' is selected with an annotation but '%2$s' is
                                                resolved during authentication required by the HTTP Security Policy which
                                                is enforced before the JAX-RS chain is run. In such cases, please set the
                                                'quarkus.http.auth.permission."permissions".applies-to=JAXRS' to all HTTP
                                                Security Policies which secure the same REST endpoints as the ones
                                                where the '%1$s' tenant is resolved by the '@Tenant' annotation.
                                                """
                                                .formatted(tenantId, tenantUsedForAuth));
                            }
                        }

                        LOG.debugf("@Tenant annotation set a '%s' tenant id on the %s request path", tenantId,
                                routingContext.request().path());
                        routingContext.put(OidcUtils.TENANT_ID_SET_BY_ANNOTATION, tenantId);
                        routingContext.put(OidcUtils.TENANT_ID_ATTRIBUTE, tenantId);
                    }
                };
            }
        };
    }

    public static class TenantIdentityProviderCreator implements BeanCreator<TenantIdentityProvider> {

        public static final String TENANT_NAME_PARAMETER = "io.quarkus.oidc.tenant-name";

        @Override
        public TenantIdentityProvider create(SyntheticCreationalContext<TenantIdentityProvider> ctx) {
            DefaultTenantConfigResolver resolver = ctx.getInjectedReference(DefaultTenantConfigResolver.class);
            BlockingSecurityExecutor blockingExecutor = ctx.getInjectedReference(BlockingSecurityExecutor.class);
            InjectableInstance<DPoPNonceProvider> dPoPNonceProvider = ctx.getInjectedReference(new TypeLiteral<>() {
            });
            String tenantName = ctx.getParams().get(TENANT_NAME_PARAMETER).toString();
            return new TenantSpecificOidcIdentityProvider(tenantName, resolver, blockingExecutor, dPoPNonceProvider);
        }
    }

    public static Function<String, Consumer<RoutingContext>> authenticationContextInterceptorCreator() {
        StepUpAuthenticationPolicy.markAsEnabled();
        return new Function<String, Consumer<RoutingContext>>() {
            @Override
            public Consumer<RoutingContext> apply(String annotationBinding) {
                int separatorIndex = annotationBinding.indexOf(ACR_VALUES_TO_MAX_AGE_SEPARATOR);
                String acrValues = annotationBinding.substring(0, separatorIndex);
                String maxAgeAsStr = annotationBinding.substring(separatorIndex + ACR_VALUES_TO_MAX_AGE_SEPARATOR.length());
                final Duration maxAgeDuration;
                if (maxAgeAsStr.isEmpty()) {
                    maxAgeDuration = null;
                } else {
                    maxAgeDuration = parseDuration(maxAgeAsStr);
                }
                StepUpAuthenticationPolicy policy = new StepUpAuthenticationPolicy(acrValues, maxAgeDuration);
                return new Consumer<RoutingContext>() {
                    @Override
                    public void accept(RoutingContext routingContext) {
                        String requestPath = routingContext.request().path();
                        OidcTenantConfig tenantConfig = routingContext.get(OidcTenantConfig.class.getName());
                        if (tenantConfig != null || routingContext.user() != null) {
                            throw new AuthenticationFailedException("""
                                    Authentication has happened before the '@AuthenticationContext' annotation was
                                    matched with the HTTP request path '%s'. It can happen when the authentication
                                    is required by an HTTP Security Policy before the JAX-RS chain is run. In such
                                    cases, please set the 'quarkus.http.auth.permission."permissions".applies-to=JAXRS'
                                    to all HTTP Security Policies which secure the same REST endpoints as the ones
                                    annotated with the '@AuthenticationContext' annotation.
                                    """.formatted(requestPath));
                        }
                        LOG.debugf("The '@AuthenticationContext' annotation set required 'acr' values '%s' "
                                + "and max age '%s' for the request path '%s'", acrValues, maxAgeAsStr, requestPath);
                        policy.storeSelfOnContext(routingContext);
                    }
                };
            }
        };
    }

    public Handler<RoutingContext> getBackChannelLogoutHandler(BeanContainer beanContainer) {
        return beanContainer.beanInstance(BackChannelLogoutHandler.class);
    }

    public Handler<RoutingContext> getResourceMetadataHandler(BeanContainer beanContainer) {
        return beanContainer.beanInstance(ResourceMetadataHandler.class);
    }

    public Handler<RoutingContext> getClientIdMetadataHandler(BeanContainer beanContainer) {
        return beanContainer.beanInstance(ClientIdMetadataHandler.class);
    }

    public Handler<RoutingContext> getAttestationJwksHandler(BeanContainer beanContainer) {
        return beanContainer.beanInstance(AttestationJwksHandler.class);
    }
}
