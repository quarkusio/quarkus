package io.quarkus.rest.client.reactive.tls;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.Closeable;
import java.io.File;
import java.net.URL;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.netty.handler.ssl.OpenSsl;
import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.smallrye.certs.Format;
import io.smallrye.certs.junit5.Certificate;
import io.smallrye.certs.junit5.Certificates;
import io.vertx.core.net.OpenSSLEngineOptions;
import io.vertx.core.net.SSLEngineOptions;

@Certificates(baseDir = "target/certs", certificates = @Certificate(name = "tls-pqc-explicit-openssl-test", password = "secret", formats = {
        Format.PEM }))
@EnabledIf("isOpenSsl35Available")
public class PqcOpenSslEngineExplicitTest {

    // Evaluated once at class-load time before QuarkusClassLoader restarts can unload OpenSSL JNI state.
    private static final boolean OPENSSL_35_AVAILABLE = OpenSsl.isAvailable() && OpenSsl.version() >= 0x30500000L;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Resource.class, ExplicitOpenSslPqcClient.class, ManualPqcClient.class)
                    .addAsResource(new File("target/certs/tls-pqc-explicit-openssl-test.key"), "server-key.pem")
                    .addAsResource(new File("target/certs/tls-pqc-explicit-openssl-test.crt"), "server-cert.pem")
                    .addAsResource(new File("target/certs/tls-pqc-explicit-openssl-test-ca.crt"), "server-ca.pem"))
            .overrideConfigKey("quarkus.tls.key-store.pem.0.cert", "server-cert.pem")
            .overrideConfigKey("quarkus.tls.key-store.pem.0.key", "server-key.pem")
            .overrideConfigKey("quarkus.tls.ssl-engine", "openssl")
            .overrideConfigKey("quarkus.tls.pqc-enforcement-policy", "strict")
            .overrideConfigKey("quarkus.tls.key-exchange-groups", "X25519MLKEM768")
            // Client enables ssl-engine=openssl while keeping pqc-enforcement-policy=relaxed so
            // Vert.x only selects OpenSSL when OpenSSLEngineOptions is propagated from tls-registry.
            .overrideConfigKey("quarkus.tls.pqc-openssl-bucket.trust-store.pem.certs", "server-ca.pem")
            .overrideConfigKey("quarkus.tls.pqc-openssl-bucket.ssl-engine", "openssl")
            .overrideConfigKey("quarkus.tls.pqc-openssl-bucket.pqc-enforcement-policy", "relaxed")
            .overrideConfigKey("quarkus.tls.pqc-openssl-bucket.key-exchange-groups", "X25519MLKEM768")
            .overrideConfigKey("quarkus.rest-client.pqc-openssl-cdi.url", "quarkus://vertx-https")
            .overrideConfigKey("quarkus.rest-client.pqc-openssl-cdi.tls-configuration-name", "pqc-openssl-bucket");

    @RestClient
    ExplicitOpenSslPqcClient cdiClient;

    @Inject
    TlsConfigurationRegistry registry;

    @TestHTTPResource(tls = true)
    URL httpsUrl;

    @Test
    void cdiClientWithExplicitOpenSslConnectsToStrictPqcServerWithRelaxedClientPolicy() {
        assertThat(cdiClient.hello()).isEqualTo("hello-pqc");
    }

    @Test
    void programmaticClientWithExplicitOpenSslConnectsToStrictPqcServerWithRelaxedClientPolicy() throws Exception {
        TlsConfiguration openSslTls = registry.get("pqc-openssl-bucket").orElseThrow();
        AtomicReference<Optional<SSLEngineOptions>> captured = new AtomicReference<>();

        try (ManualPqcClient client = QuarkusRestClientBuilder.newBuilder()
                .baseUrl(httpsUrl)
                .tlsConfiguration(openSslTls)
                .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                .build(ManualPqcClient.class)) {
            assertThat(client.hello()).isEqualTo("hello-pqc");
        }

        assertThat(captured.get()).isNotNull();
        assertThat(captured.get())
                .isPresent()
                .get()
                .isInstanceOf(OpenSSLEngineOptions.class);
    }

    static boolean isOpenSsl35Available() {
        return OPENSSL_35_AVAILABLE;
    }

    @Path("/hello")
    public static class Resource {
        @GET
        public String hello() {
            return "hello-pqc";
        }
    }

    @RegisterRestClient(configKey = "pqc-openssl-cdi")
    public interface ExplicitOpenSslPqcClient {
        @GET
        @Path("/hello")
        String hello();
    }

    public interface ManualPqcClient extends Closeable {
        @GET
        @Path("/hello")
        String hello();
    }
}
