package io.quarkus.spiffe.client.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.spiffe.svid.x509.X509Svid;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;

@QuarkusTestResource(SpiffeX509TestResource.class)
class SpiffeX509SvidUnsupportedProtocolsTest {

    @RegisterExtension
    static final QuarkusExtensionTest CONFIG = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addClass(TlsConfigurations.class))
            .setForcedDependencies(
                    List.of(Dependency.of("io.quarkus", "quarkus-tls-registry-deployment", Version.getVersion())))
            .overrideRuntimeConfigKey("quarkus.spiffe-client.endpoint-socket", "${x509.quarkus.spiffe-client.endpoint-socket}")
            .overrideRuntimeConfigKey("quarkus.tls.spiffe-tls12.protocols", "TLSv1.3,TLSv1.2")
            .assertException(throwable -> assertThat(throwable)
                    .isInstanceOf(ConfigurationException.class)
                    .hasMessageContaining("The TLS configuration 'spiffe-tls12' is backed by the X.509-SVID and only"
                            + " supports TLSv1.3"));

    @X509Svid(tls = "spiffe-tls12")
    static class TlsConfigurations {
    }

    @Test
    void startupFails() {
        fail("The application must not start with a TLS configuration that enables TLS 1.2");
    }
}
