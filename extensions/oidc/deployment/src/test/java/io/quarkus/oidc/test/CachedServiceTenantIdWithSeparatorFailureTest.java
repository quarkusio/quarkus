package io.quarkus.oidc.test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.test.QuarkusExtensionTest;

public class CachedServiceTenantIdWithSeparatorFailureTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.devservices.enabled=false
                    quarkus.oidc.token-cache.max-size=100
                    quarkus.oidc."a|b".auth-server-url=http://localhost/oidc
                    quarkus.oidc."a|b".discovery-enabled=false
                    quarkus.oidc."a|b".introspection-path=/introspect
                    quarkus.oidc."a|b".application-type=service
                    quarkus.oidc."a|b".allow-token-introspection-cache=false
                    """), "application.properties"))
            .assertException(t -> {
                Throwable cause = t;
                while (cause != null && !(cause instanceof ConfigurationException)) {
                    cause = cause.getCause();
                }
                ConfigurationException configurationException = assertInstanceOf(ConfigurationException.class, cause);
                assertTrue(configurationException.getMessage().contains("OIDC service tenant id 'a|b' cannot contain '|'"));
            });

    @Test
    public void shouldRejectAmbiguousTenantIdAtStartup() {
        throw new AssertionError("Application startup must fail");
    }
}
