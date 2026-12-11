package io.quarkus.oidc.client.registration;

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

public class OidcClientRegistrationOpenTelemetryStartupTest {

    private static final String DISCOVERY_PATH = "/.well-known/openid-configuration";
    private static final String REGISTRATION_PATH = "/clients-registrations/openid-connect";
    private static final String CLIENT_NAME = "Startup Client";
    private static final AttributeKey<String> HTTP_REQUEST_METHOD = AttributeKey.stringKey("http.request.method");
    private static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");
    private static final AttributeKey<Long> HTTP_RESPONSE_STATUS_CODE = AttributeKey.longKey("http.response.status_code");

    // OpenTelemetry is only added to this test's application, see the pom.xml
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(SpanExporterProducer.class))
            .setForcedDependencies(List.of(
                    Dependency.of("io.quarkus", "quarkus-opentelemetry-deployment", Version.getVersion())))
            // the client is registered with the Keycloak Dev Service while the application starts
            .withConfiguration("""
                    quarkus.oidc-client-registration.metadata.client-name=%s
                    """.formatted(CLIENT_NAME))
            // spans are exported to the InMemorySpanExporter bean only
            .overrideConfigKey("quarkus.otel.exporter.otlp.enabled", "false")
            .overrideConfigKey("quarkus.otel.bsp.schedule.delay", "50ms");

    @Inject
    InMemorySpanExporter spanExporter;

    @Inject
    OidcClientRegistration clientRegistration;

    @ConfigProperty(name = "quarkus.oidc-client-registration.auth-server-url")
    String authServerUrl;

    @Test
    void oidcProviderRequestsAtStartupAreTraced() {
        // while the application starts, the extension discovers the registration endpoint and registers the client
        await().atMost(5, SECONDS).untilAsserted(() -> assertThat(exportedSpans()).containsExactlyInAnyOrder(
                "CLIENT GET " + authServerUrl + DISCOVERY_PATH + " 200",
                "CLIENT POST " + authServerUrl + REGISTRATION_PATH + " 201"));

        // the client registered while the application starts is available
        RegisteredClient registeredClient = clientRegistration.registeredClient().await().atMost(Duration.ofSeconds(10));
        assertThat(registeredClient.metadata().getClientId()).isNotBlank();
        assertThat(registeredClient.metadata().getClientName()).isEqualTo(CLIENT_NAME);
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
