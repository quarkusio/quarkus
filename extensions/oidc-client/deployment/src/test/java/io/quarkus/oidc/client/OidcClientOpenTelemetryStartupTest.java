package io.quarkus.oidc.client;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;

@QuarkusTestResource(KeycloakRealmUserPasswordManager.class)
public class OidcClientOpenTelemetryStartupTest {

    private static final String DISCOVERY_PATH = "/.well-known/openid-configuration";
    private static final String JWKS_PATH = "/protocol/openid-connect/certs";
    private static final String TOKEN_PATH = "/protocol/openid-connect/token";
    private static final AttributeKey<String> HTTP_REQUEST_METHOD = AttributeKey.stringKey("http.request.method");
    private static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");
    private static final AttributeKey<Long> HTTP_RESPONSE_STATUS_CODE = AttributeKey.longKey("http.response.status_code");

    // OpenTelemetry is only added to this test's application, see the pom.xml
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(SpanExporterProducer.class))
            .setForcedDependencies(List.of(
                    Dependency.of("io.quarkus", "quarkus-opentelemetry-deployment", Version.getVersion())))
            .withConfiguration("""
                    quarkus.oidc.auth-server-url=${keycloak.url}/realms/quarkus
                    quarkus.oidc-client.auth-server-url=${keycloak.url}/realms/quarkus
                    quarkus.oidc-client.client-id=quarkus-app
                    quarkus.oidc-client.credentials.secret=secret
                    quarkus.oidc-client.grant.type=password
                    quarkus.oidc-client.grant-options.password.username=alice
                    quarkus.oidc-client.grant-options.password.password=alice
                    """)
            // spans are exported to the InMemorySpanExporter bean only
            .overrideConfigKey("quarkus.otel.exporter.otlp.enabled", "false")
            .overrideConfigKey("quarkus.otel.bsp.schedule.delay", "50ms");

    @Inject
    InMemorySpanExporter spanExporter;

    @Inject
    OidcClient oidcClient;

    @ConfigProperty(name = "quarkus.oidc.auth-server-url")
    String authServerUrl;

    @Test
    void oidcProviderRequestsAreTraced() {
        // while the application starts, both extensions discover the provider metadata and the OIDC extension gets the keys
        await().atMost(5, SECONDS).untilAsserted(() -> assertThat(exportedSpans()).containsExactlyInAnyOrder(
                "CLIENT GET " + authServerUrl + DISCOVERY_PATH + " 200",
                "CLIENT GET " + authServerUrl + DISCOVERY_PATH + " 200",
                "CLIENT GET " + authServerUrl + JWKS_PATH + " 200"));

        // the OIDC client created while the application starts gets tokens from the provider
        Tokens tokens = oidcClient.getTokens().await().atMost(Duration.ofSeconds(10));
        assertThat(tokens.getAccessToken()).isNotBlank();
        await().atMost(5, SECONDS).untilAsserted(() -> assertThat(exportedSpans()).hasSize(4)
                .contains("CLIENT POST " + authServerUrl + TOKEN_PATH + " 200"));
    }

    private List<String> exportedSpans() {
        return spanExporter.getFinishedSpanItems().stream()
                .map(span -> span.getKind() + " " + span.getAttributes().get(HTTP_REQUEST_METHOD) + " "
                        + span.getAttributes().get(URL_FULL) + " "
                        + span.getAttributes().get(HTTP_RESPONSE_STATUS_CODE))
                .toList();
    }

    @Singleton
    public static class SpanExporterProducer {

        @Produces
        @Singleton
        InMemorySpanExporter spanExporter() {
            return InMemorySpanExporter.create();
        }
    }
}
