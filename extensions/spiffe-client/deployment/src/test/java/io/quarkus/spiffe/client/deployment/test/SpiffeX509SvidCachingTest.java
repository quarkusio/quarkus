package io.quarkus.spiffe.client.deployment.test;

import static io.quarkus.spiffe.client.deployment.test.SpiffeX509TestResource.DEFAULT_SPIFFE_ID;
import static io.quarkus.spiffe.client.deployment.test.SpiffeX509TestResource.MODE_PATH;
import static io.quarkus.spiffe.client.deployment.test.SpiffeX509TestResource.X509_SVID_REQUESTS_PATH;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.spiffe.client.SpiffeClient;
import io.quarkus.spiffe.svid.x509.WorkloadCertificateDocument;
import io.quarkus.spiffe.svid.x509.X509SvidClient;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpMethod;

@QuarkusTestResource(SpiffeX509TestResource.class)
class SpiffeX509SvidCachingTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @RegisterExtension
    static final QuarkusExtensionTest CONFIG = new QuarkusExtensionTest()
            .overrideRuntimeConfigKey("quarkus.spiffe-client.endpoint-socket", "${x509.quarkus.spiffe-client.endpoint-socket}");

    @Inject
    X509SvidClient x509SvidClient;

    @Inject
    SpiffeClient spiffeClient;

    @Inject
    Vertx vertx;

    @ConfigProperty(name = "spiffe.x509.test.admin-url")
    String adminUrl;

    @AfterEach
    void healthyWorkloadApiAgain() throws Exception {
        admin(HttpMethod.POST, MODE_PATH, "HEALTHY");
    }

    @Test
    void x509SvidIsRequestedOnceAndThenReturnedFromMemory() throws Exception {
        int requests = x509SvidRequests();
        WorkloadCertificateDocument first = x509SvidClient.getWorkloadCertificate().await().atMost(TIMEOUT);
        assertThat(first.subject()).isEqualTo(DEFAULT_SPIFFE_ID);

        assertThat(x509SvidClient.getWorkloadCertificate().await().atMost(TIMEOUT)).isSameAs(first);
        // the same client
        assertThat(spiffeClient.getWorkloadCertificate().await().atMost(TIMEOUT)).isSameAs(first);
        // the first call requested the X.509-SVID, unless an earlier test of this class did
        assertThat(x509SvidRequests()).isBetween(requests, requests + 1);
    }

    @Test
    void keptX509SvidIsReturnedWhileTheWorkloadApiIsDown() throws Exception {
        WorkloadCertificateDocument first = x509SvidClient.getWorkloadCertificate().await().atMost(TIMEOUT);
        admin(HttpMethod.POST, MODE_PATH, "GRPC_DOWN");

        assertThat(x509SvidClient.getWorkloadCertificate().await().atMost(TIMEOUT)).isSameAs(first);
    }

    private int x509SvidRequests() throws Exception {
        return Integer.parseInt(admin(HttpMethod.GET, X509_SVID_REQUESTS_PATH, null));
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
