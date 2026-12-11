package io.quarkus.spiffe.client.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.spiffe.svid.x509.X509Svid;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.ClientAuth;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.NetClient;
import io.vertx.core.net.NetClientOptions;
import io.vertx.core.net.NetSocket;

@QuarkusTestResource(SpiffeX509TestResource.class)
public class SpiffeX509SvidRefreshTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final String LOG_CATEGORY = "io.quarkus.spiffe.client.runtime.internal.tls";

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addClass(TlsConfigurations.class))
            .setForcedDependencies(
                    List.of(Dependency.of("io.quarkus", "quarkus-tls-registry-deployment", Version.getVersion())))
            .overrideRuntimeConfigKey("quarkus.spiffe-client.endpoint-socket",
                    "${x509.quarkus.spiffe-client.endpoint-socket}")
            .overrideRuntimeConfigKey("quarkus.spiffe-client.x509-svid.refresh-period", "1s")
            // the unchanged SVID is only visible in the trace log
            .overrideConfigKey("quarkus.log.category.\"io.quarkus.spiffe.client.runtime.internal.tls\".min-level", "TRACE")
            .overrideRuntimeConfigKey("quarkus.log.category.\"io.quarkus.spiffe.client.runtime.internal.tls\".level",
                    "TRACE");

    @X509Svid(tls = "spiffe-refresh")
    static class TlsConfigurations {
    }

    @Inject
    TlsConfigurationRegistry registry;

    @Inject
    Vertx vertx;

    @ConfigProperty(name = "spiffe.x509.test.admin-url")
    String adminUrl;

    private TlsConfiguration configuration;
    private HttpServer server;
    // each test asserts the messages it causes, so a test also passes when it runs alone
    private final List<String> logMessages = new CopyOnWriteArrayList<>();
    private final Handler logHandler = new Handler() {
        @Override
        public void publish(LogRecord record) {
            logMessages.add(record.getMessage());
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeEach
    void startServer() throws Exception {
        Logger.getLogger(LOG_CATEGORY).addHandler(logHandler);
        configuration = registry.get("spiffe-refresh").orElseThrow();
        server = vertx.createHttpServer(new HttpServerOptions()
                .setSsl(true)
                .setKeyCertOptions(configuration.getKeyStoreOptions())
                .setTrustOptions(configuration.getTrustStoreOptions())
                .setClientAuth(ClientAuth.REQUIRED))
                .requestHandler(SpiffeX509SvidRefreshTest::respondWithPeerCertificateSerial);
        server.listen(0, "localhost").await(TIMEOUT);
    }

    @AfterEach
    void healthyAgentAgain() throws Exception {
        admin(SpiffeX509TestResource.X509_SVID_TTL_PATH, "P1D");
        admin(SpiffeX509TestResource.X509_SVID_REUSE_PATH, "false");
        admin(SpiffeX509TestResource.MODE_PATH, "HEALTHY");
        await().atMost(TIMEOUT).ignoreExceptions()
                .untilAsserted(() -> assertThat(lifetime(presentedCertificate())).isGreaterThan(TIMEOUT));
        server.close().await(TIMEOUT);
        Logger.getLogger(LOG_CATEGORY).removeHandler(logHandler);
    }

    @Test
    void rotatedSvidIsPickedUp() throws Exception {
        // the fake Workload API issues a new leaf on every fetch, so a refresh period later the server presents another one
        X509Certificate first = presentedCertificate();
        await().atMost(TIMEOUT).ignoreExceptions()
                .untilAsserted(() -> assertThat(presentedCertificate()).isNotEqualTo(first));
    }

    @Test
    void unchangedSvidIsKept() throws Exception {
        admin(SpiffeX509TestResource.X509_SVID_REUSE_PATH, "true");
        // once the reused SVID is current, the refreshes keep presenting it
        await().pollDelay(Duration.ofMillis(1500)).atMost(TIMEOUT).until(() -> true);
        X509Certificate reused = presentedCertificate();
        await().during(Duration.ofMillis(2500)).atMost(TIMEOUT).ignoreExceptions()
                .until(() -> presentedCertificate().equals(reused));
        assertThat(logMessages).anyMatch(m -> m.contains("is unchanged"));
    }

    @Test
    void expiredSvidIsDroppedUntilAReplacementArrives() throws Exception {
        admin(SpiffeX509TestResource.X509_SVID_TTL_PATH, "PT3S");
        // the next refresh brings a three-second SVID, and the refresh period of one second exceeds a quarter of it
        await().atMost(TIMEOUT).ignoreExceptions().untilAsserted(
                () -> assertThat(lifetime(presentedCertificate())).isLessThanOrEqualTo(Duration.ofSeconds(3)));
        admin(SpiffeX509TestResource.MODE_PATH, "GRPC_DOWN");
        // no replacement can be fetched: once the SVID expired, the handshake has no certificate and no trust bundle
        await().atMost(TIMEOUT).until(() -> !handshakeWorks());
        admin(SpiffeX509TestResource.X509_SVID_TTL_PATH, "P1D");
        admin(SpiffeX509TestResource.MODE_PATH, "HEALTHY");
        await().atMost(TIMEOUT).ignoreExceptions()
                .untilAsserted(() -> assertThat(lifetime(presentedCertificate())).isGreaterThan(TIMEOUT));
        assertThat(logMessages).anyMatch(m -> m.contains("exceeds a quarter of the SVID lifetime"));
        assertThat(logMessages).anyMatch(m -> m.contains("expired at"));
    }

    @Test
    void deniedWorkloadStopsUsingItsSvid() throws Exception {
        presentedCertificate();
        admin(SpiffeX509TestResource.MODE_PATH, "PERMISSION_DENIED");
        await().atMost(TIMEOUT).until(() -> !handshakeWorks());
        admin(SpiffeX509TestResource.MODE_PATH, "HEALTHY");
        await().atMost(TIMEOUT).until(this::handshakeWorks);
        assertThat(logMessages).anyMatch(m -> m.contains("no longer issues an X.509-SVID"));
        assertThat(logMessages).anyMatch(m -> m.contains("works again"));
    }

    @Test
    void serverValidatesTheCurrentSvidOfTheClientOnEveryConnection() throws Exception {
        // without keep-alive every request opens a connection, and the client keeps its TLS sessions
        HttpClient client = vertx.createHttpClient(new HttpClientOptions()
                .setSsl(true)
                .setKeepAlive(false)
                .setKeyCertOptions(configuration.getKeyStoreOptions())
                .setTrustOptions(configuration.getTrustStoreOptions()));
        try {
            String firstSerial = get(client, server);
            X509Certificate current = presentedCertificate();
            await().atMost(TIMEOUT).ignoreExceptions()
                    .untilAsserted(() -> assertThat(presentedCertificate()).isNotEqualTo(current));
            // a resumed session would show the server the client certificate of the first connection, whatever
            // happened to it since; the server issues no session ticket, so the client presents its rotated SVID
            assertThat(get(client, server)).isNotEqualTo(firstSerial);
        } finally {
            client.close().await(TIMEOUT);
        }
    }

    @Test
    void clientRejectsAResumedSessionOnceTheServerSvidExpired() throws Exception {
        admin(SpiffeX509TestResource.X509_SVID_TTL_PATH, "PT4S");
        await().atMost(TIMEOUT).ignoreExceptions().untilAsserted(
                () -> assertThat(lifetime(presentedCertificate())).isLessThanOrEqualTo(Duration.ofSeconds(4)));
        // a server that authenticates no client issues session tickets, as a server without this extension does
        HttpServer ticketServer = vertx.createHttpServer(new HttpServerOptions()
                .setSsl(true)
                .setKeyCertOptions(configuration.getKeyStoreOptions()))
                .requestHandler(request -> request.response().end("resumable"));
        ticketServer.listen(0, "localhost").await(TIMEOUT);
        HttpClient client = vertx.createHttpClient(new HttpClientOptions()
                .setSsl(true)
                .setKeepAlive(false)
                .setKeyCertOptions(configuration.getKeyStoreOptions())
                .setTrustOptions(configuration.getTrustStoreOptions()));
        try {
            assertThat(get(client, ticketServer)).isEqualTo("resumable");
            // the SVID that the server presented in the first handshake expires, the server rotates to a valid one
            await().pollDelay(Duration.ofSeconds(5)).atMost(TIMEOUT).until(() -> true);
            assertThatThrownBy(() -> get(client, ticketServer))
                    .hasStackTraceContaining("does not chain to the trust bundle");
            // the client dropped the session, so this is a full handshake that validates the rotated SVID
            assertThat(get(client, ticketServer)).isEqualTo("resumable");
        } finally {
            client.close().await(TIMEOUT);
            ticketServer.close().await(TIMEOUT);
        }
    }

    private static void respondWithPeerCertificateSerial(HttpServerRequest request) {
        try {
            X509Certificate peer = (X509Certificate) request.connection().peerCertificates().getFirst();
            request.response().end(peer.getSerialNumber().toString());
        } catch (Exception e) {
            request.response().setStatusCode(500).end(e.toString());
        }
    }

    private String get(HttpClient client, HttpServer server) throws Exception {
        return client.request(HttpMethod.GET, server.actualPort(), "localhost", "/")
                .compose(HttpClientRequest::send)
                .compose(response -> {
                    assertThat(response.statusCode()).isEqualTo(200);
                    return response.body();
                })
                .await(TIMEOUT)
                .toString();
    }

    // a fresh client per handshake, so no TLS session is resumed and the server has to present its current certificate
    private X509Certificate presentedCertificate() throws Exception {
        NetClient client = vertx.createNetClient(new NetClientOptions()
                .setSsl(true)
                .setHostnameVerificationAlgorithm("HTTPS") // the SPIFFE trust manager replaces it, the SVID has no DNS name
                .setKeyCertOptions(configuration.getKeyStoreOptions())
                .setTrustOptions(configuration.getTrustStoreOptions()));
        try {
            NetSocket socket = client.connect(server.actualPort(), "localhost")
                    .await(TIMEOUT);
            try {
                return (X509Certificate) socket.peerCertificates().getFirst();
            } finally {
                socket.close();
            }
        } finally {
            client.close().await(TIMEOUT);
        }
    }

    private boolean handshakeWorks() {
        try {
            presentedCertificate();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static Duration lifetime(X509Certificate certificate) {
        return Duration.between(certificate.getNotBefore().toInstant(), certificate.getNotAfter().toInstant());
    }

    private void admin(String path, String body) throws Exception {
        URI uri = URI.create(adminUrl);
        HttpClient client = vertx.createHttpClient();
        try {
            int status = client.request(HttpMethod.POST, uri.getPort(), uri.getHost(), path)
                    .compose(request -> request.send(Buffer.buffer(body)))
                    .await(TIMEOUT)
                    .statusCode();
            assertThat(status).isEqualTo(200);
        } finally {
            client.close().await(TIMEOUT);
        }
    }
}
