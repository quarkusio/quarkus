package io.quarkus.rest.client.reactive.tls;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.Closeable;
import java.io.File;
import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.RestClientBuilder;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.eclipse.microprofile.rest.client.spi.RestClientBuilderListener;
import org.jboss.resteasy.reactive.client.impl.VertxRequestCustomizingClientBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.netty.handler.ssl.OpenSsl;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.smallrye.certs.Format;
import io.smallrye.certs.junit5.Certificate;
import io.smallrye.certs.junit5.Certificates;
import io.vertx.core.VertxException;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.net.JdkSSLEngineOptions;
import io.vertx.core.net.OpenSSLEngineOptions;
import io.vertx.core.net.SSLEngineOptions;

@Certificates(baseDir = "target/certs", certificates = @Certificate(name = "ssl-engine-test", password = "password", formats = Format.PKCS12))
public class SslEnginePropagationTest {

    // Evaluated once at class-load time before QuarkusClassLoader restarts can unload OpenSSL JNI state.
    private static final boolean OPENSSL_AVAILABLE = OpenSsl.isAvailable();

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Resource.class, JdkSslCdiClient.class, OpenSslCdiClient.class,
                            DefaultEngineCdiClient.class, ManualClient.class, CapturingRestClientBuilderListener.class)
                    .addAsServiceProvider(RestClientBuilderListener.class, CapturingRestClientBuilderListener.class)
                    .addAsResource(new File("target/certs/ssl-engine-test-keystore.p12"), "server-keystore.p12")
                    .addAsResource(new File("target/certs/ssl-engine-test-truststore.p12"), "client-truststore.p12"))
            .overrideConfigKey("quarkus.tls.key-store.p12.path", "server-keystore.p12")
            .overrideConfigKey("quarkus.tls.key-store.p12.password", "password")
            .overrideConfigKey("quarkus.tls.jdk-bucket.trust-store.p12.path", "client-truststore.p12")
            .overrideConfigKey("quarkus.tls.jdk-bucket.trust-store.p12.password", "password")
            .overrideConfigKey("quarkus.tls.jdk-bucket.ssl-engine", "jdkssl")
            .overrideConfigKey("quarkus.tls.openssl-bucket.trust-store.p12.path", "client-truststore.p12")
            .overrideConfigKey("quarkus.tls.openssl-bucket.trust-store.p12.password", "password")
            .overrideConfigKey("quarkus.tls.openssl-bucket.ssl-engine", "openssl")
            .overrideConfigKey("quarkus.tls.default-engine-bucket.trust-store.p12.path", "client-truststore.p12")
            .overrideConfigKey("quarkus.tls.default-engine-bucket.trust-store.p12.password", "password")
            .overrideConfigKey("quarkus.rest-client.jdk-cdi.url", "quarkus://vertx-https")
            .overrideConfigKey("quarkus.rest-client.jdk-cdi.tls-configuration-name", "jdk-bucket")
            .overrideConfigKey("quarkus.rest-client.openssl-cdi.url", "quarkus://vertx-https")
            .overrideConfigKey("quarkus.rest-client.openssl-cdi.tls-configuration-name", "openssl-bucket")
            .overrideConfigKey("quarkus.rest-client.default-cdi.url", "quarkus://vertx-https")
            .overrideConfigKey("quarkus.rest-client.default-cdi.tls-configuration-name", "default-engine-bucket");

    @TestHTTPResource(tls = true)
    URL httpsUrl;

    @Inject
    TlsConfigurationRegistry registry;

    @BeforeEach
    void resetCaptured() {
        CapturingRestClientBuilderListener.CAPTURED_SSL_ENGINES.clear();
    }

    @Test
    void cdiExplicitOpenSslEngineSelected() {
        InstanceHandle<OpenSslCdiClient> handle = Arc.container().instance(OpenSslCdiClient.class, RestClient.LITERAL);
        Throwable failure = null;
        if (OPENSSL_AVAILABLE) {
            assertThat(handle.get().hello()).isEqualTo("hello");
        } else {
            try {
                handle.get().hello();
            } catch (Throwable t) {
                failure = t;
            }
        }

        assertThat(CapturingRestClientBuilderListener.CAPTURED_SSL_ENGINES).hasSize(1);
        assertThat(CapturingRestClientBuilderListener.CAPTURED_SSL_ENGINES.get(0))
                .isPresent()
                .get()
                .isInstanceOf(OpenSSLEngineOptions.class);

        if (!OPENSSL_AVAILABLE) {
            assertThat(failure).satisfies(SslEnginePropagationTest::assertOpenSslUnavailableException);
        }
    }

    @Test
    void cdiExplicitJdkSslEngineSelected() {
        InstanceHandle<JdkSslCdiClient> handle = Arc.container().instance(JdkSslCdiClient.class, RestClient.LITERAL);
        assertThat(handle.get().hello()).isEqualTo("hello");
        assertThat(CapturingRestClientBuilderListener.CAPTURED_SSL_ENGINES).hasSize(1);
        assertThat(CapturingRestClientBuilderListener.CAPTURED_SSL_ENGINES.get(0))
                .isPresent()
                .get()
                .isInstanceOf(JdkSSLEngineOptions.class);
    }

    @Test
    void cdiUnsetSslEngineLeavesEngineOptionsUnset() {
        InstanceHandle<DefaultEngineCdiClient> handle = Arc.container()
                .instance(DefaultEngineCdiClient.class, RestClient.LITERAL);
        assertThat(handle.get().hello()).isEqualTo("hello");
        assertThat(CapturingRestClientBuilderListener.CAPTURED_SSL_ENGINES).hasSize(1);
        assertThat(CapturingRestClientBuilderListener.CAPTURED_SSL_ENGINES.get(0)).isEmpty();
    }

    @Test
    void programmaticExplicitOpenSslEngineSelected() throws Exception {
        TlsConfiguration openSslTls = registry.get("openssl-bucket").orElseThrow();
        AtomicReference<Optional<SSLEngineOptions>> captured = new AtomicReference<>();

        Throwable failure = null;
        if (OPENSSL_AVAILABLE) {
            try (ManualClient client = QuarkusRestClientBuilder.newBuilder()
                    .baseUrl(httpsUrl)
                    .tlsConfiguration(openSslTls)
                    .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                    .build(ManualClient.class)) {
                assertThat(client.hello()).isEqualTo("hello");
            }
        } else {
            try (ManualClient ignored = QuarkusRestClientBuilder.newBuilder()
                    .baseUrl(httpsUrl)
                    .tlsConfiguration(openSslTls)
                    .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                    .build(ManualClient.class)) {
                // Expected to fail below during client construction when OpenSSL is unavailable.
            } catch (Throwable t) {
                failure = t;
            }
        }

        assertThat(captured.get()).isNotNull();
        assertThat(captured.get())
                .isPresent()
                .get()
                .isInstanceOf(OpenSSLEngineOptions.class);

        if (!OPENSSL_AVAILABLE) {
            assertThat(failure).satisfies(SslEnginePropagationTest::assertOpenSslUnavailableException);
        }
    }

    @Test
    void programmaticExplicitJdkSslEngineSelected() throws Exception {
        TlsConfiguration jdkTls = registry.get("jdk-bucket").orElseThrow();
        AtomicReference<Optional<SSLEngineOptions>> captured = new AtomicReference<>();

        try (ManualClient client = QuarkusRestClientBuilder.newBuilder()
                .baseUrl(httpsUrl)
                .tlsConfiguration(jdkTls)
                .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                .build(ManualClient.class)) {
            assertThat(client.hello()).isEqualTo("hello");
        }

        assertThat(captured.get()).isNotNull();
        assertThat(captured.get())
                .isPresent()
                .get()
                .isInstanceOf(JdkSSLEngineOptions.class);
    }

    @Test
    void programmaticUnsetSslEngineLeavesEngineOptionsUnset() throws Exception {
        TlsConfiguration defaultEngineTls = registry.get("default-engine-bucket").orElseThrow();
        AtomicReference<Optional<SSLEngineOptions>> captured = new AtomicReference<>();

        try (ManualClient client = QuarkusRestClientBuilder.newBuilder()
                .baseUrl(httpsUrl)
                .tlsConfiguration(defaultEngineTls)
                .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                .build(ManualClient.class)) {
            assertThat(client.hello()).isEqualTo("hello");
        }

        assertThat(captured.get()).isNotNull();
        assertThat(captured.get()).isEmpty();
    }

    @Test
    void programmaticUnsetSslEnginePreservesPreconfiguredHttpClientOptions() throws Exception {
        TlsConfiguration defaultEngineTls = registry.get("default-engine-bucket").orElseThrow();
        SSLEngineOptions preconfiguredEngine = new JdkSSLEngineOptions();
        HttpClientOptions preconfiguredOptions = new HttpClientOptions()
                .setSslEngineOptions(preconfiguredEngine);
        AtomicReference<Optional<SSLEngineOptions>> captured = new AtomicReference<>();

        try (ManualClient client = QuarkusRestClientBuilder.newBuilder()
                .baseUrl(httpsUrl)
                .httpClientOptions(preconfiguredOptions)
                .tlsConfiguration(defaultEngineTls)
                .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                .build(ManualClient.class)) {
            assertThat(client.hello()).isEqualTo("hello");
        }

        assertThat(captured.get()).isNotNull();
        assertThat(captured.get()).containsSame(preconfiguredEngine);
    }

    @Test
    void programmaticExplicitSslEngineOverridesPreconfiguredHttpClientOptions() throws Exception {
        TlsConfiguration openSslTls = registry.get("openssl-bucket").orElseThrow();
        HttpClientOptions preconfiguredOptions = new HttpClientOptions()
                .setSslEngineOptions(new JdkSSLEngineOptions());
        AtomicReference<Optional<SSLEngineOptions>> captured = new AtomicReference<>();

        Throwable failure = null;
        if (OPENSSL_AVAILABLE) {
            try (ManualClient client = QuarkusRestClientBuilder.newBuilder()
                    .baseUrl(httpsUrl)
                    .httpClientOptions(preconfiguredOptions)
                    .tlsConfiguration(openSslTls)
                    .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                    .build(ManualClient.class)) {
                assertThat(client.hello()).isEqualTo("hello");
            }
        } else {
            try (ManualClient ignored = QuarkusRestClientBuilder.newBuilder()
                    .baseUrl(httpsUrl)
                    .httpClientOptions(preconfiguredOptions)
                    .tlsConfiguration(openSslTls)
                    .httpClientOptionsCustomizer(options -> captured.set(Optional.ofNullable(options.getSslEngineOptions())))
                    .build(ManualClient.class)) {
                // Expected to fail below during client construction when OpenSSL is unavailable.
            } catch (Throwable t) {
                failure = t;
            }
        }

        assertThat(captured.get()).isNotNull();
        assertThat(captured.get())
                .isPresent()
                .get()
                .isInstanceOf(OpenSSLEngineOptions.class);

        if (!OPENSSL_AVAILABLE) {
            assertThat(failure).satisfies(SslEnginePropagationTest::assertOpenSslUnavailableException);
        }
    }

    private static void assertOpenSslUnavailableException(Throwable failure) {
        assertThat(failure).isNotNull();
        Throwable current = failure;
        while (current != null) {
            if (current instanceof VertxException && current.getMessage() != null
                    && current.getMessage().contains("OpenSSL is not available")) {
                return;
            }
            current = current.getCause();
        }
        throw new AssertionError("Expected VertxException with 'OpenSSL is not available' in causal chain", failure);
    }

    @Path("/hello")
    public static class Resource {
        @GET
        public String hello() {
            return "hello";
        }
    }

    @ApplicationScoped
    @RegisterRestClient(configKey = "jdk-cdi")
    public interface JdkSslCdiClient {
        @GET
        @Path("/hello")
        String hello();
    }

    @ApplicationScoped
    @RegisterRestClient(configKey = "openssl-cdi")
    public interface OpenSslCdiClient {
        @GET
        @Path("/hello")
        String hello();
    }

    @ApplicationScoped
    @RegisterRestClient(configKey = "default-cdi")
    public interface DefaultEngineCdiClient {
        @GET
        @Path("/hello")
        String hello();
    }

    public interface ManualClient extends Closeable {
        @GET
        @Path("/hello")
        String hello();
    }

    public static class CapturingRestClientBuilderListener implements RestClientBuilderListener {
        static final List<Optional<SSLEngineOptions>> CAPTURED_SSL_ENGINES = new CopyOnWriteArrayList<>();

        @Override
        public void onNewBuilder(RestClientBuilder builder) {
            if (builder instanceof VertxRequestCustomizingClientBuilder<?> customizerBuilder) {
                customizerBuilder.httpClientOptionsCustomizer(
                        options -> CAPTURED_SSL_ENGINES.add(Optional.ofNullable(options.getSslEngineOptions())));
            }
        }
    }
}
