package io.quarkus.keycloak.admin.rest.client.deployment.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.inject.Inject;
import jakarta.ws.rs.client.Client;

import org.jboss.resteasy.reactive.client.spi.ResteasyReactiveClientResponseFilter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.KeycloakBuilder;
import org.keycloak.representations.idm.RoleRepresentation;

import io.netty.handler.ssl.OpenSsl;
import io.quarkus.keycloak.admin.rest.client.runtime.KeycloakAdminRestClientProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.smallrye.certs.Format;
import io.smallrye.certs.junit5.Certificate;
import io.smallrye.certs.junit5.Certificates;
import io.vertx.core.Vertx;
import io.vertx.core.VertxException;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.net.JdkSSLEngineOptions;
import io.vertx.core.net.OpenSSLEngineOptions;
import io.vertx.core.net.PfxOptions;
import io.vertx.core.net.SSLEngineOptions;
import tools.jackson.databind.json.JsonMapper;

@Certificates(baseDir = "target/certs", certificates = @Certificate(name = "keycloak-ssl-engine-test", password = "password", formats = Format.PKCS12))
public class KeycloakAdminClientSslEngineTest {

    // Evaluated once at class-load time before QuarkusClassLoader restarts can unload OpenSSL JNI state.
    private static final boolean OPENSSL_AVAILABLE = OpenSsl.isAvailable();

    private static Vertx serverVertx;
    private static HttpServer httpsServer;
    private static int serverPort;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addAsResource(new File("target/certs/keycloak-ssl-engine-test-truststore.p12"),
                            "client-truststore.p12"))
            .overrideConfigKey("quarkus.keycloak.devservices.enabled", "false")
            .overrideConfigKey("quarkus.keycloak.admin-client.server-url", "https://localhost:1")
            .overrideConfigKey("quarkus.keycloak.admin-client.tls-configuration-name", "jdk-bucket")
            .overrideConfigKey("quarkus.tls.jdk-bucket.trust-store.p12.path", "client-truststore.p12")
            .overrideConfigKey("quarkus.tls.jdk-bucket.trust-store.p12.password", "password")
            .overrideConfigKey("quarkus.tls.jdk-bucket.ssl-engine", "jdkssl")
            .overrideConfigKey("quarkus.tls.openssl-bucket.trust-store.p12.path", "client-truststore.p12")
            .overrideConfigKey("quarkus.tls.openssl-bucket.trust-store.p12.password", "password")
            .overrideConfigKey("quarkus.tls.openssl-bucket.ssl-engine", "openssl")
            .overrideConfigKey("quarkus.tls.default-engine-bucket.trust-store.p12.path", "client-truststore.p12")
            .overrideConfigKey("quarkus.tls.default-engine-bucket.trust-store.p12.password", "password");

    @Inject
    TlsConfigurationRegistry registry;

    @BeforeAll
    static void startHttpsServer() throws Exception {
        serverVertx = Vertx.vertx();
        HttpServerOptions options = new HttpServerOptions()
                .setSsl(true)
                .setHost("localhost")
                .setKeyCertOptions(new PfxOptions()
                        .setPath("target/certs/keycloak-ssl-engine-test-keystore.p12")
                        .setPassword("password"));
        HttpServer server = serverVertx.createHttpServer(options);
        server.requestHandler(request -> {
            String path = request.path();
            if ("/hello".equals(path)) {
                request.response().setStatusCode(200).end("hello");
            } else if ("/realms/master/protocol/openid-connect/token".equals(path)) {
                request.response()
                        .setStatusCode(200)
                        .putHeader("Content-Type", "application/json")
                        .end("{\"access_token\":\"test-token\",\"token_type\":\"Bearer\",\"expires_in\":300}");
            } else if ("/admin/realms/master/roles".equals(path)) {
                request.response()
                        .setStatusCode(200)
                        .putHeader("Content-Type", "application/json")
                        .end("[{\"name\":\"admin\"}]");
            } else {
                request.response().setStatusCode(404).end();
            }
        });
        httpsServer = server.listen(0).toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        serverPort = httpsServer.actualPort();
    }

    @AfterAll
    static void stopHttpsServer() throws Exception {
        if (httpsServer != null) {
            httpsServer.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
        if (serverVertx != null) {
            serverVertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void providerPropagatesJdkSslEngineAndCompletesHandshake() {
        TlsConfiguration jdkTls = registry.get("jdk-bucket").orElseThrow();
        KeycloakAdminRestClientProvider provider = new KeycloakAdminRestClientProvider(jdkTls, new JsonMapper());

        try (Client client = provider.newRestEasyClient(null, null, false)) {
            Optional<SSLEngineOptions> engineOptions = executeHelloAndCaptureSslEngine(client);
            assertInstanceOf(JdkSSLEngineOptions.class, engineOptions.orElse(null));
        }
    }

    @Test
    void providerPropagatesOpenSslEngineSelection() {
        TlsConfiguration openSslTls = registry.get("openssl-bucket").orElseThrow();
        KeycloakAdminRestClientProvider provider = new KeycloakAdminRestClientProvider(openSslTls, new JsonMapper());

        if (OPENSSL_AVAILABLE) {
            try (Client client = provider.newRestEasyClient(null, null, false)) {
                Optional<SSLEngineOptions> engineOptions = executeHelloAndCaptureSslEngine(client);
                assertInstanceOf(OpenSSLEngineOptions.class, engineOptions.orElse(null));
            }
        } else {
            Throwable failure = null;
            Optional<SSLEngineOptions> configuredEngine = null;
            try (Client client = provider.newRestEasyClient(null, null, false)) {
                configuredEngine = executeHelloAndCaptureSslEngine(client);
            } catch (Throwable t) {
                failure = t;
            }
            assertOpenSslUnavailableException(failure, configuredEngine);
        }
    }

    @Test
    void providerLeavesUnsetSslEngineOptionsNullAndCompletesHandshake() {
        TlsConfiguration defaultTls = registry.get("default-engine-bucket").orElseThrow();
        KeycloakAdminRestClientProvider provider = new KeycloakAdminRestClientProvider(defaultTls, new JsonMapper());

        try (Client client = provider.newRestEasyClient(null, null, false)) {
            Optional<SSLEngineOptions> engineOptions = executeHelloAndCaptureSslEngine(client);
            assertEquals(Optional.empty(), engineOptions);
        }
    }

    private static Optional<SSLEngineOptions> executeHelloAndCaptureSslEngine(Client client) {
        AtomicReference<Optional<SSLEngineOptions>> capturedEngine = new AtomicReference<>();
        client.register((ResteasyReactiveClientResponseFilter) (requestContext, responseContext) -> {
            HttpClientOptions options = requestContext.unwrap(HttpClientOptions.class);
            assertNotNull(options);
            capturedEngine.set(Optional.ofNullable(options.getSslEngineOptions()));
        });

        String response = client.target("https://localhost:" + serverPort)
                .path("/hello")
                .request()
                .get(String.class);
        assertEquals("hello", response);
        assertNotNull(capturedEngine.get());
        return capturedEngine.get();
    }

    @Test
    void recorderConfiguredKeycloakProviderCompletesHttpsAdminRequest() {
        try (Keycloak keycloak = KeycloakBuilder.builder()
                .serverUrl("https://localhost:" + serverPort)
                .realm("master")
                .clientId("admin-cli")
                .username("admin")
                .password("admin")
                .build()) {
            List<RoleRepresentation> roles = keycloak.realm("master").roles().list();
            assertNotNull(roles);
            assertEquals(1, roles.size());
            assertEquals("admin", roles.get(0).getName());
        }
    }

    private static void assertOpenSslUnavailableException(Throwable failure,
            Optional<SSLEngineOptions> configuredEngine) {
        if (failure == null) {
            fail("Expected VertxException with 'OpenSSL is not available' when OpenSSL is explicitly selected "
                    + "on a platform without OpenSSL, but client construction succeeded with sslEngineOptions="
                    + configuredEngine);
        }
        Throwable current = failure;
        while (current != null) {
            if (current instanceof VertxException && current.getMessage() != null
                    && current.getMessage().contains("OpenSSL is not available")) {
                return;
            }
            current = current.getCause();
        }
        fail("Expected VertxException with 'OpenSSL is not available' in causal chain, got: " + failure, failure);
    }
}
