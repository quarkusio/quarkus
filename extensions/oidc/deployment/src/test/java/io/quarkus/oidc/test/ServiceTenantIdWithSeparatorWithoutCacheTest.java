package io.quarkus.oidc.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.oidc.runtime.TenantConfigBean;
import io.quarkus.test.QuarkusExtensionTest;

public class ServiceTenantIdWithSeparatorWithoutCacheTest {

    @Inject
    TenantConfigBean tenantConfigBean;

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.devservices.enabled=false
                    quarkus.oidc.token-cache.max-size=0
                    quarkus.oidc."a|b".auth-server-url=http://localhost/oidc
                    quarkus.oidc."a|b".discovery-enabled=false
                    quarkus.oidc."a|b".introspection-path=/introspect
                    quarkus.oidc."a|b".application-type=service
                    quarkus.oidc."a|b".allow-token-introspection-cache=true
                    """), "application.properties"));

    @Test
    public void shouldAllowTenantIdWhenDefaultCacheIsInactive() {
        assertTrue(tenantConfigBean.getStaticTenantsConfig().containsKey("a|b"));
    }
}
