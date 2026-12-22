package org.jboss.resteasy.reactive.client.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.security.KeyStore;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLContext;

import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ContextResolver;

import org.jboss.resteasy.reactive.client.TlsConfig;
import org.junit.jupiter.api.Test;

import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.net.JdkSSLEngineOptions;
import io.vertx.core.net.KeyCertOptions;
import io.vertx.core.net.SSLEngineOptions;
import io.vertx.core.net.SSLOptions;
import io.vertx.core.net.TrustOptions;

public class ClientBuilderTest {

    @Test
    void configurationCopiedOnBuild() {
        ClientBuilder builder = ClientBuilder.newBuilder();

        Client firstClient = builder.build();
        firstClient.property("foo", "bar");
        firstClient.register(Always500.class);

        Client secondClient = builder.build();

        try (firstClient; secondClient) {
            // Should not be the same instance
            assertNotSame(firstClient.getConfiguration(), secondClient.getConfiguration());

            // Should not be affected by changes to firstClient's Configuration
            assertNull(secondClient.getConfiguration().getProperty("foo"));
            assertFalse(secondClient.getConfiguration().getClasses().contains(Always500.class));
        }
    }

    @Test
    void inheritedDefaultGetSslEngineOptionsLeavesUnsetAndPreservesPreconfiguredEngine() {
        TlsConfig legacyTlsConfig = new LegacyTlsConfig();
        assertEquals(Optional.empty(), legacyTlsConfig.getSslEngineOptions());

        AtomicReference<HttpClientOptions> capturedDefault = new AtomicReference<>();
        ClientBuilderImpl defaultBuilder = new ClientBuilderImpl();
        defaultBuilder.tlsConfig(legacyTlsConfig);
        defaultBuilder.clientOptionsCustomizer(capturedDefault::set);
        try (Client client = defaultBuilder.build()) {
            HttpClientOptions options = capturedDefault.get();
            assertNotNull(options);
            assertTrue(options.isSsl());
            assertNull(options.getSslEngineOptions());
        }

        SSLEngineOptions preconfiguredEngine = new JdkSSLEngineOptions();
        HttpClientOptions preconfiguredOptions = new HttpClientOptions()
                .setSslEngineOptions(preconfiguredEngine);
        AtomicReference<HttpClientOptions> capturedPreconfigured = new AtomicReference<>();
        ClientBuilderImpl preconfiguredBuilder = new ClientBuilderImpl();
        preconfiguredBuilder.register(new ContextResolver<HttpClientOptions>() {
            @Override
            public HttpClientOptions getContext(Class<?> type) {
                return HttpClientOptions.class.equals(type) ? preconfiguredOptions : null;
            }
        });
        preconfiguredBuilder.tlsConfig(legacyTlsConfig);
        preconfiguredBuilder.clientOptionsCustomizer(capturedPreconfigured::set);
        try (Client client = preconfiguredBuilder.build()) {
            HttpClientOptions options = capturedPreconfigured.get();
            assertNotNull(options);
            assertTrue(options.isSsl());
            assertSame(preconfiguredEngine, options.getSslEngineOptions());
        }
    }

    public static class Always500 implements ClientRequestFilter {

        @Override
        public void filter(ClientRequestContext requestContext) throws IOException {
            requestContext.abortWith(Response.serverError().build());
        }
    }

    private static final class LegacyTlsConfig implements TlsConfig {

        // Intentionally omit getSslEngineOptions() override to verify the default interface method.
        @Override
        public KeyStore getKeyStore() {
            return null;
        }

        @Override
        public KeyCertOptions getKeyStoreOptions() {
            return null;
        }

        @Override
        public KeyStore getTrustStore() {
            return null;
        }

        @Override
        public TrustOptions getTrustStoreOptions() {
            return null;
        }

        @Override
        public SSLOptions getSSLOptions() {
            return null;
        }

        @Override
        public SSLContext createSSLContext() {
            return null;
        }

        @Override
        public Optional<String> getHostnameVerificationAlgorithm() {
            return Optional.empty();
        }

        @Override
        public boolean usesSni() {
            return false;
        }

        @Override
        public boolean isTrustAll() {
            return false;
        }

        @Override
        public Optional<String> getName() {
            return Optional.empty();
        }
    }
}
