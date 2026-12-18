package io.quarkus.spiffe.client.deployment.test;

import static io.quarkus.spiffe.client.deployment.test.SpiffeX509TestResource.DEFAULT_SPIFFE_ID;
import static io.quarkus.spiffe.client.deployment.test.SpiffeX509TestResource.MODE_PATH;
import static io.quarkus.spiffe.client.deployment.test.SpiffeX509TestResource.STALLED_REQUESTS_PATH;
import static io.quarkus.spiffe.client.deployment.test.SpiffeX509TestResource.X509_SVID_TTL_PATH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;

import org.awaitility.core.ConditionFactory;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logmanager.formatters.PatternFormatter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.spiffe.client.SpiffeAuthorizationException;
import io.quarkus.spiffe.client.SpiffeConnectionException;
import io.quarkus.spiffe.svid.x509.WorkloadCertificateDocument;
import io.quarkus.spiffe.svid.x509.X509SvidClient;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpMethod;

@QuarkusTestResource(SpiffeX509TestResource.class)
class SpiffeX509SvidReloadTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String LOG_CATEGORY = "io.quarkus.spiffe.client.runtime.internal.CachedSvid";
    private static final Formatter LOG_FORMATTER = new PatternFormatter("%s");

    @RegisterExtension
    static final QuarkusExtensionTest CONFIG = new QuarkusExtensionTest()
            .overrideRuntimeConfigKey("quarkus.spiffe-client.endpoint-socket", "${x509.quarkus.spiffe-client.endpoint-socket}")
            .overrideRuntimeConfigKey("quarkus.spiffe-client.svid-reload-interval", "1s")
            // long enough that a call does not fail when the machine stalls for a moment
            .overrideRuntimeConfigKey("quarkus.spiffe-client.request-timeout", "5s");

    @Inject
    X509SvidClient x509SvidClient;

    @Inject
    Vertx vertx;

    @ConfigProperty(name = "spiffe.x509.test.admin-url")
    String adminUrl;

    // Each test asserts the messages it causes, so a test also passes when it runs alone. The test methods of a class
    // share one instance, so the list is cleared before each test.
    private final List<String> logMessages = new CopyOnWriteArrayList<>();
    private final Handler logHandler = new Handler() {
        @Override
        public void publish(LogRecord record) {
            // a failed reload attaches the failure to the record
            logMessages.add(LOG_FORMATTER.formatMessage(record)
                    + (record.getThrown() == null ? "" : " " + record.getThrown().getMessage()));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeEach
    void captureLog() {
        logMessages.clear();
        Logger.getLogger(LOG_CATEGORY).addHandler(logHandler);
    }

    @AfterEach
    void healthyWorkloadApiAgain() throws Exception {
        // first, so that a failure below does not leave the handler behind
        Logger.getLogger(LOG_CATEGORY).removeHandler(logHandler);
        admin(X509_SVID_TTL_PATH, "P1D");
        admin(MODE_PATH, "HEALTHY");
        // the next test starts with an X.509-SVID that does not expire while it runs
        eventually().ignoreExceptions().untilAsserted(() -> assertThat(lifetime(x509Svid())).isGreaterThan(TIMEOUT));
    }

    @Test
    void rotatedX509SvidReplacesTheKeptOne() {
        // the fake Workload API issues a new leaf certificate on every request
        X509Certificate first = leaf(x509Svid());

        eventually().until(() -> !leaf(x509Svid()).equals(first));
    }

    @Test
    void keptX509SvidIsReturnedWhileTheReloadFails() throws Exception {
        x509Svid();
        admin(MODE_PATH, "GRPC_DOWN");
        eventually().until(() -> failedReloads() >= 1);
        WorkloadCertificateDocument kept = x509Svid();
        long failedSoFar = failedReloads();

        eventually().until(() -> failedReloads() >= failedSoFar + 2);
        assertThat(x509Svid()).isSameAs(kept);

        admin(MODE_PATH, "HEALTHY");
        // the reload goes on after the failures
        eventually().until(() -> x509Svid() != kept);
    }

    @Test
    void deniedWorkloadLosesItsX509Svid() throws Exception {
        x509Svid();
        admin(MODE_PATH, "PERMISSION_DENIED");

        // a reload dropped the X.509-SVID, so the call requests it and is denied as well
        eventually().untilAsserted(() -> assertThatThrownBy(this::x509Svid)
                .hasCauseInstanceOf(SpiffeAuthorizationException.class));
        assertThat(logMessages)
                .anyMatch(message -> message.contains("denied the X.509-SVID to this workload"));

        admin(MODE_PATH, "HEALTHY");
        assertThat(x509Svid().subject()).isEqualTo(DEFAULT_SPIFFE_ID);
    }

    @Test
    void workloadApiThatDoesNotAnswerDoesNotStopTheReload() throws Exception {
        x509Svid();
        // the Workload API accepts the requests and never answers them
        admin(MODE_PATH, "STALLED");
        // a reload gives up after the request timeout
        eventually().until(() -> logMessages.stream()
                .anyMatch(message -> message.contains("did not answer the X.509-SVID request within PT5S")));
        WorkloadCertificateDocument kept = x509Svid();

        admin(MODE_PATH, "HEALTHY");
        eventually().until(() -> x509Svid() != kept);
        // the client cancelled the requests that it gave up, so no stream stays open
        eventually().until(() -> "0".equals(admin(HttpMethod.GET, STALLED_REQUESTS_PATH, null)));
    }

    @Test
    void expiredX509SvidIsRequestedAgain() throws Exception {
        admin(X509_SVID_TTL_PATH, "PT3S");
        // a reload brings an X.509-SVID that is valid for three seconds
        eventually().untilAsserted(() -> assertThat(lifetime(x509Svid())).isLessThanOrEqualTo(Duration.ofSeconds(3)));
        admin(MODE_PATH, "GRPC_DOWN");

        // No reload succeeds, so the kept X.509-SVID expires. The call then requests a new one and fails, because the
        // Workload API is down.
        eventually().untilAsserted(() -> assertThatThrownBy(this::x509Svid)
                .hasCauseInstanceOf(SpiffeConnectionException.class));

        admin(X509_SVID_TTL_PATH, "P1D");
        admin(MODE_PATH, "HEALTHY");
        assertThat(lifetime(x509Svid())).isGreaterThan(TIMEOUT);
    }

    private WorkloadCertificateDocument x509Svid() {
        return x509SvidClient.getWorkloadCertificate().await().atMost(TIMEOUT);
    }

    private long failedReloads() {
        return logMessages.stream().filter(message -> message.contains("Failed to reload the X.509-SVID")).count();
    }

    private static X509Certificate leaf(WorkloadCertificateDocument document) {
        return document.certificateChain().chain().get(0);
    }

    private static Duration lifetime(WorkloadCertificateDocument document) {
        X509Certificate leaf = leaf(document);
        return Duration.between(leaf.getNotBefore().toInstant(), leaf.getNotAfter().toInstant());
    }

    private static ConditionFactory eventually() {
        return await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(100));
    }

    private void admin(String path, String body) throws Exception {
        admin(HttpMethod.POST, path, body);
    }

    private String admin(HttpMethod method, String path, String body) throws Exception {
        URI uri = URI.create(adminUrl);
        HttpClient client = vertx.createHttpClient();
        try {
            return client.request(method, uri.getPort(), uri.getHost(), path)
                    .compose(request -> body == null ? request.send() : request.send(Buffer.buffer(body)))
                    .compose(response -> {
                        assertThat(response.statusCode()).isEqualTo(200);
                        return response.body();
                    })
                    .await(TIMEOUT)
                    .toString();
        } finally {
            client.close().await(TIMEOUT);
        }
    }
}
