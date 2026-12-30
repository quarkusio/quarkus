package io.quarkus.vertx.http.runtime.options;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.netty.handler.codec.compression.DeflateOptions;
import io.netty.handler.codec.compression.GzipOptions;
import io.netty.handler.codec.compression.StandardCompressionOptions;
import io.netty.handler.codec.compression.ZstdOptions;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.configuration.MemorySize;
import io.quarkus.vertx.http.runtime.ProxyConfig;
import io.quarkus.vertx.http.runtime.ProxyConfig.ProxyProtocolListener;
import io.quarkus.vertx.http.runtime.ServerLimitsConfig;
import io.quarkus.vertx.http.runtime.TrafficShapingConfig;
import io.quarkus.vertx.http.runtime.VertxHttpBuildTimeConfig;
import io.quarkus.vertx.http.runtime.VertxHttpConfig;
import io.quarkus.vertx.http.runtime.VertxHttpConfig.InsecureRequests;
import io.quarkus.vertx.http.runtime.WebsocketServerConfig;
import io.quarkus.vertx.http.runtime.management.ManagementConfig;
import io.quarkus.vertx.http.runtime.management.ManagementInterfaceBuildTimeConfig;
import io.vertx.core.http.ClientAuth;
import io.vertx.core.http.Http2Settings;
import io.vertx.core.http.HttpServerConfig;

class HttpServerOptionsUtilsTest {

    private static void applyCommonOptions(HttpServerConfig config, VertxHttpBuildTimeConfig buildTimeConfig,
            VertxHttpConfig httpConfig, List<String> websocketSubProtocols, String host,
            boolean useHttp2MultiplexImplementation) {
        HttpServerOptionsUtils.applyCommonOptions(config, buildTimeConfig, httpConfig, websocketSubProtocols, host,
                ProxyProtocolListener.HTTP, useHttp2MultiplexImplementation);
    }

    @Test
    void applyCommonOptionsNewApiWithGzipCompressor() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(true, Optional.of(List.of("gzip")), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();

        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig()).isNotNull();
        assertThat(config.getCompressionConfig().isCompressionEnabled()).isTrue();
    }

    @Test
    void applyCommonOptionsNewApiWithSnappyCompressor() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(true, Optional.of(List.of("snappy")),
                OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();

        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig()).isNotNull();
        assertThat(config.getCompressionConfig().isCompressionEnabled()).isTrue();
        assertThat(config.getCompressionConfig().getCompressors()).hasSize(1);
    }

    @Test
    void applyCommonOptionsWithZstdDefaultLevel() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(true, Optional.of(List.of("zstd")), OptionalInt.empty());

        applyCommonOptions(config, buildTimeConfig, minimalHttpConfig(), Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig().isCompressionEnabled()).isTrue();
        assertThat(config.getCompressionConfig().getCompressors()).singleElement()
                .isInstanceOfSatisfying(ZstdOptions.class,
                        options -> assertThat(options.compressionLevel())
                                .isEqualTo(StandardCompressionOptions.zstd().compressionLevel()));
    }

    @Test
    void applyCommonOptionsWithZstdCustomLevel() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(true, Optional.of(List.of("ZSTD")), OptionalInt.of(7));

        applyCommonOptions(config, buildTimeConfig, minimalHttpConfig(), Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig().getCompressors()).singleElement()
                .isInstanceOfSatisfying(ZstdOptions.class, options -> assertThat(options.compressionLevel()).isEqualTo(7));
    }

    @Test
    void skipsZstdWhenCompressionIsDisabled() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.of(List.of("zstd", "gzip")),
                OptionalInt.empty());

        applyCommonOptions(config, buildTimeConfig, minimalHttpConfig(), Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig().isCompressionEnabled()).isFalse();
        assertThat(config.getCompressionConfig().getCompressors()).doesNotHaveAnyElementsOfTypes(ZstdOptions.class);
    }

    @Test
    void keepsRequestDecompressionEnabledWhenOnlyZstdIsListed() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.of(List.of("zstd")), OptionalInt.empty());
        when(buildTimeConfig.enableDecompression()).thenReturn(true);

        applyCommonOptions(config, buildTimeConfig, minimalHttpConfig(), Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig().isCompressionEnabled()).isFalse();
        assertThat(config.getCompressionConfig().isDecompressionEnabled()).isTrue();
        assertThat(config.getCompressionConfig().getCompressors()).isNotEmpty()
                .doesNotHaveAnyElementsOfTypes(ZstdOptions.class);
    }

    @Test
    void applyCommonOptionsWithAbsentCompressors() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(true, Optional.empty(), OptionalInt.empty());

        applyCommonOptions(config, buildTimeConfig, minimalHttpConfig(), Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig().getCompressors())
                .extracting(Object::getClass).containsExactlyInAnyOrder(GzipOptions.class, DeflateOptions.class);
    }

    @Test
    void applyCommonOptionsNewApiCompressionDisabled() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();

        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost", true);

        assertThat(config.getCompressionConfig().isCompressionEnabled()).isFalse();
    }

    @Test
    void applyCommonOptionsNewApiHttp2SettingsApplied() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig(true);

        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost", true);

        assertThat(config.getHttp2Config()).isNotNull();
        assertThat(config.getHttp2Config().getInitialSettings()).isNotNull();
        assertThat(config.getHttp2Config().getInitialSettings().isPushEnabled()).isTrue();
        assertThat(config.getHttp2Config().getMultiplexImplementation()).isTrue();
    }

    @Test
    void applyCommonOptionsHttp2MultiplexImplementationDisabled() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig(true);

        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost", false);

        assertThat(config.getHttp2Config()).isNotNull();
        assertThat(config.getHttp2Config().getMultiplexImplementation()).isFalse();
    }

    @Test
    void applyCommonOptionsNewApiSetsServerLimits() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();

        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost", true);

        assertThat(config.getHttp1Config().getMaxHeaderSize()).isEqualTo(20480);
        assertThat(config.getHttp1Config().getMaxChunkSize()).isEqualTo(8192);
        assertThat(config.getFormDecoderConfig().getMaxAttributeSize()).isEqualTo(2048);
        assertThat(config.getFormDecoderConfig().getMaxFields()).isEqualTo(256);
        assertThat(config.getHttp1Config().getMaxInitialLineLength()).isEqualTo(4096);
    }

    @Test
    void applyCommonOptionsNewApiSetsWebsocketSubProtocols() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        List<String> subProtocols = List.of("graphql-ws", "subscriptions-transport-ws");

        applyCommonOptions(config, buildTimeConfig, httpConfig, subProtocols, "localhost", true);

        assertThat(config.getWebSocketConfig().getSubProtocols()).containsExactlyElementsOf(subProtocols);
    }

    @Test
    void applyCommonOptionsNewApiTrafficShapingEnabled() {
        HttpServerConfig config = new HttpServerConfig();
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();

        TrafficShapingConfig trafficShaping = mock(TrafficShapingConfig.class);
        when(trafficShaping.enabled()).thenReturn(true);
        when(trafficShaping.checkInterval()).thenReturn(Optional.of(Duration.ofSeconds(10)));
        when(trafficShaping.maxDelay()).thenReturn(Optional.of(Duration.ofSeconds(15)));
        when(trafficShaping.inboundGlobalBandwidth()).thenReturn(Optional.empty());
        when(trafficShaping.outboundGlobalBandwidth()).thenReturn(Optional.empty());
        when(trafficShaping.peakOutboundGlobalBandwidth()).thenReturn(Optional.empty());
        when(httpConfig.trafficShaping()).thenReturn(trafficShaping);

        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost", true);

        assertThat(config.getTcpConfig().getTrafficShapingOptions()).isNotNull();
    }

    @Test
    void createHttpServerConfigSetsHost() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.hostEnabled()).thenReturn(true);
        when(httpConfig.determinePort(LaunchMode.NORMAL)).thenReturn(8080);

        HttpServerConfig config = HttpServerOptionsUtils.createHttpServerConfig(
                buildTimeConfig, httpConfig, LaunchMode.NORMAL, Collections.emptyList(), true);

        assertThat(config).isNotNull();
        assertThat(config.getTcpHost()).isEqualTo("localhost");
    }

    @Test
    void createHttpAndSslServerConfigsUseDifferentHosts() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.host()).thenReturn("127.0.0.1");
        when(httpConfig.sslHost()).thenReturn(Optional.of("0.0.0.0"));
        when(httpConfig.determineSslHost()).thenReturn("0.0.0.0");

        HttpServerConfig httpServerConfig = new HttpServerConfig();
        applyCommonOptions(httpServerConfig, buildTimeConfig, httpConfig, Collections.emptyList(),
                httpConfig.host(), true);
        assertThat(httpServerConfig.getTcpHost()).isEqualTo("127.0.0.1");

        HttpServerConfig httpsServerConfig = new HttpServerConfig();
        applyCommonOptions(httpsServerConfig, buildTimeConfig, httpConfig, Collections.emptyList(),
                httpConfig.determineSslHost(), true);
        assertThat(httpsServerConfig.getTcpHost()).isEqualTo("0.0.0.0");
    }

    @Test
    void createSslServerConfigFallsBackToHostWhenSslHostNotSet() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.sslHost()).thenReturn(Optional.empty());
        when(httpConfig.determineSslHost()).thenReturn("localhost");

        HttpServerConfig config = new HttpServerConfig();
        applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(),
                httpConfig.determineSslHost(), true);

        assertThat(config.getTcpHost()).isEqualTo("localhost");
    }

    @Test
    void createHttpServerConfigSetsPort() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.hostEnabled()).thenReturn(true);
        when(httpConfig.determinePort(LaunchMode.NORMAL)).thenReturn(8080);

        HttpServerConfig config = HttpServerOptionsUtils.createHttpServerConfig(
                buildTimeConfig, httpConfig, LaunchMode.NORMAL, Collections.emptyList(), true);

        assertThat(config).isNotNull();
        assertThat(config.getTcpPort()).isEqualTo(8080);
    }

    @Test
    void createHttpServerConfigReturnsNullWhenHostDisabled() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.hostEnabled()).thenReturn(false);

        HttpServerConfig config = HttpServerOptionsUtils.createHttpServerConfig(
                buildTimeConfig, httpConfig, LaunchMode.NORMAL, Collections.emptyList(), true);

        assertThat(config).isNull();
    }

    @Test
    void getInsecureRequestStrategyReturnsDisabledWhenTlsClientAuthRequired() {
        VertxHttpConfig httpConfig = mock(VertxHttpConfig.class);
        VertxHttpBuildTimeConfig buildTimeConfig = mock(VertxHttpBuildTimeConfig.class);
        when(httpConfig.insecureRequests()).thenReturn(Optional.empty());

        try (MockedStatic<HttpServerTlsConfig> mocked = Mockito.mockStatic(HttpServerTlsConfig.class)) {
            mocked.when(() -> HttpServerTlsConfig.getTlsClientAuth(httpConfig, buildTimeConfig, LaunchMode.NORMAL))
                    .thenReturn(ClientAuth.REQUIRED);

            InsecureRequests result = HttpServerOptionsUtils.getInsecureRequestStrategy(httpConfig, buildTimeConfig,
                    LaunchMode.NORMAL);

            assertThat(result).isEqualTo(InsecureRequests.DISABLED);
        }
    }

    @Test
    void getInsecureRequestStrategyReturnsRedirectWhenConfigSaysRedirect() {
        VertxHttpConfig httpConfig = mock(VertxHttpConfig.class);
        VertxHttpBuildTimeConfig buildTimeConfig = mock(VertxHttpBuildTimeConfig.class);
        when(httpConfig.insecureRequests()).thenReturn(Optional.of(InsecureRequests.REDIRECT));

        try (MockedStatic<HttpServerTlsConfig> mocked = Mockito.mockStatic(HttpServerTlsConfig.class)) {
            mocked.when(() -> HttpServerTlsConfig.getTlsClientAuth(httpConfig, buildTimeConfig, LaunchMode.NORMAL))
                    .thenReturn(ClientAuth.NONE);

            InsecureRequests result = HttpServerOptionsUtils.getInsecureRequestStrategy(httpConfig, buildTimeConfig,
                    LaunchMode.NORMAL);

            assertThat(result).isEqualTo(InsecureRequests.REDIRECT);
        }
    }

    @Test
    void getInsecureRequestStrategyReturnsDisabledWhenConfigSaysDisabled() {
        VertxHttpConfig httpConfig = mock(VertxHttpConfig.class);
        VertxHttpBuildTimeConfig buildTimeConfig = mock(VertxHttpBuildTimeConfig.class);
        when(httpConfig.insecureRequests()).thenReturn(Optional.of(InsecureRequests.DISABLED));

        try (MockedStatic<HttpServerTlsConfig> mocked = Mockito.mockStatic(HttpServerTlsConfig.class)) {
            mocked.when(() -> HttpServerTlsConfig.getTlsClientAuth(httpConfig, buildTimeConfig, LaunchMode.NORMAL))
                    .thenReturn(ClientAuth.NONE);

            InsecureRequests result = HttpServerOptionsUtils.getInsecureRequestStrategy(httpConfig, buildTimeConfig,
                    LaunchMode.NORMAL);

            assertThat(result).isEqualTo(InsecureRequests.DISABLED);
        }
    }

    @Test
    void getInsecureRequestStrategyReturnsEnabledWhenConfigSaysEnabled() {
        VertxHttpConfig httpConfig = mock(VertxHttpConfig.class);
        VertxHttpBuildTimeConfig buildTimeConfig = mock(VertxHttpBuildTimeConfig.class);
        when(httpConfig.insecureRequests()).thenReturn(Optional.of(InsecureRequests.ENABLED));

        try (MockedStatic<HttpServerTlsConfig> mocked = Mockito.mockStatic(HttpServerTlsConfig.class)) {
            mocked.when(() -> HttpServerTlsConfig.getTlsClientAuth(httpConfig, buildTimeConfig, LaunchMode.NORMAL))
                    .thenReturn(ClientAuth.NONE);

            InsecureRequests result = HttpServerOptionsUtils.getInsecureRequestStrategy(httpConfig, buildTimeConfig,
                    LaunchMode.NORMAL);

            assertThat(result).isEqualTo(InsecureRequests.ENABLED);
        }
    }

    @Test
    void getInsecureRequestStrategyDefaultsToEnabledWhenNoClientAuthRequired() {
        VertxHttpConfig httpConfig = mock(VertxHttpConfig.class);
        VertxHttpBuildTimeConfig buildTimeConfig = mock(VertxHttpBuildTimeConfig.class);
        when(httpConfig.insecureRequests()).thenReturn(Optional.empty());

        try (MockedStatic<HttpServerTlsConfig> mocked = Mockito.mockStatic(HttpServerTlsConfig.class)) {
            mocked.when(() -> HttpServerTlsConfig.getTlsClientAuth(httpConfig, buildTimeConfig, LaunchMode.NORMAL))
                    .thenReturn(ClientAuth.NONE);

            InsecureRequests result = HttpServerOptionsUtils.getInsecureRequestStrategy(httpConfig, buildTimeConfig,
                    LaunchMode.NORMAL);

            assertThat(result).isEqualTo(InsecureRequests.ENABLED);
        }
    }

    @Test
    void getFileContentFromFilesystem(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("test-file.txt");
        byte[] expected = "hello from filesystem".getBytes();
        Files.write(file, expected);

        byte[] result = HttpServerOptionsUtils.getFileContent(file);

        assertThat(result).isEqualTo(expected);
    }

    @Test
    void getFileContentFromClasspath() throws IOException {
        // META-INF/MANIFEST.MF is a resource commonly available on the classpath
        Path path = Path.of("META-INF/MANIFEST.MF");

        byte[] result = HttpServerOptionsUtils.getFileContent(path);

        assertThat(result).isNotNull();
        assertThat(result.length).isGreaterThan(0);
    }

    private VertxHttpBuildTimeConfig buildTimeConfig(boolean enableCompression,
            Optional<List<String>> compressors,
            OptionalInt compressionLevel) {
        VertxHttpBuildTimeConfig config = mock(VertxHttpBuildTimeConfig.class);
        when(config.enableCompression()).thenReturn(enableCompression);
        when(config.enableDecompression()).thenReturn(false);
        when(config.compressors()).thenReturn(compressors);
        when(config.compressionLevel()).thenReturn(compressionLevel);
        return config;
    }

    @Test
    void proxyProtocolIsUsedOnEveryListenerByDefault() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.proxy().useProxyProtocol()).thenReturn(true);
        when(httpConfig.proxy().proxyProtocolListeners()).thenReturn(EnumSet.allOf(ProxyProtocolListener.class));

        for (ProxyProtocolListener listener : ProxyProtocolListener.values()) {
            HttpServerConfig config = new HttpServerConfig();
            HttpServerOptionsUtils.applyCommonOptions(config, buildTimeConfig, httpConfig, Collections.emptyList(),
                    "localhost", listener, true);
            assertThat(config.getTcpConfig().isUseProxyProtocol()).as(listener.name()).isTrue();
        }
    }

    @Test
    void proxyProtocolCanBeLimitedToTheHttpsListener() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.proxy().useProxyProtocol()).thenReturn(true);
        when(httpConfig.proxy().proxyProtocolListeners()).thenReturn(EnumSet.of(ProxyProtocolListener.HTTPS));

        HttpServerConfig http = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptions(http, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost",
                ProxyProtocolListener.HTTP, true);
        HttpServerConfig https = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptions(https, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost",
                ProxyProtocolListener.HTTPS, true);
        HttpServerConfig domainSocket = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptions(domainSocket, buildTimeConfig, httpConfig, Collections.emptyList(),
                "localhost", ProxyProtocolListener.DOMAIN_SOCKET, true);

        assertThat(http.getTcpConfig().isUseProxyProtocol()).isFalse();
        assertThat(https.getTcpConfig().isUseProxyProtocol()).isTrue();
        assertThat(domainSocket.getTcpConfig().isUseProxyProtocol()).isFalse();
    }

    @Test
    void proxyProtocolListenersAreIgnoredWhenTheProtocolIsDisabled() {
        VertxHttpBuildTimeConfig buildTimeConfig = buildTimeConfig(false, Optional.empty(), OptionalInt.empty());
        VertxHttpConfig httpConfig = minimalHttpConfig();
        when(httpConfig.proxy().useProxyProtocol()).thenReturn(false);
        when(httpConfig.proxy().proxyProtocolListeners()).thenReturn(EnumSet.allOf(ProxyProtocolListener.class));

        HttpServerConfig https = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptions(https, buildTimeConfig, httpConfig, Collections.emptyList(), "localhost",
                ProxyProtocolListener.HTTPS, true);
        assertThat(https.getTcpConfig().isUseProxyProtocol()).isFalse();
    }

    @Test
    void managementProxyProtocolIsUsedOnEveryListenerByDefault() {
        ManagementInterfaceBuildTimeConfig buildTimeConfig = minimalManagementBuildTimeConfig();
        ManagementConfig managementConfig = minimalManagementConfig();
        when(managementConfig.proxy().useProxyProtocol()).thenReturn(true);
        when(managementConfig.proxy().proxyProtocolListeners()).thenReturn(EnumSet.allOf(ProxyProtocolListener.class));

        for (ProxyProtocolListener listener : ProxyProtocolListener.values()) {
            HttpServerConfig config = new HttpServerConfig();
            HttpServerOptionsUtils.applyCommonOptionsForManagementInterface(config, buildTimeConfig, managementConfig,
                    Collections.emptyList(), listener);
            assertThat(config.getTcpConfig().isUseProxyProtocol()).as(listener.name()).isTrue();
        }
    }

    @Test
    void managementProxyProtocolCanBeLimitedToTheHttpsListener() {
        ManagementInterfaceBuildTimeConfig buildTimeConfig = minimalManagementBuildTimeConfig();
        ManagementConfig managementConfig = minimalManagementConfig();
        when(managementConfig.proxy().useProxyProtocol()).thenReturn(true);
        when(managementConfig.proxy().proxyProtocolListeners()).thenReturn(EnumSet.of(ProxyProtocolListener.HTTPS));

        HttpServerConfig http = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptionsForManagementInterface(http, buildTimeConfig, managementConfig,
                Collections.emptyList(), ProxyProtocolListener.HTTP);
        HttpServerConfig https = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptionsForManagementInterface(https, buildTimeConfig, managementConfig,
                Collections.emptyList(), ProxyProtocolListener.HTTPS);
        HttpServerConfig domainSocket = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptionsForManagementInterface(domainSocket, buildTimeConfig, managementConfig,
                Collections.emptyList(), ProxyProtocolListener.DOMAIN_SOCKET);

        assertThat(http.getTcpConfig().isUseProxyProtocol()).isFalse();
        assertThat(https.getTcpConfig().isUseProxyProtocol()).isTrue();
        assertThat(domainSocket.getTcpConfig().isUseProxyProtocol()).isFalse();
    }

    @Test
    void managementProxyProtocolListenersAreIgnoredWhenTheProtocolIsDisabled() {
        ManagementInterfaceBuildTimeConfig buildTimeConfig = minimalManagementBuildTimeConfig();
        ManagementConfig managementConfig = minimalManagementConfig();
        when(managementConfig.proxy().useProxyProtocol()).thenReturn(false);
        when(managementConfig.proxy().proxyProtocolListeners()).thenReturn(EnumSet.allOf(ProxyProtocolListener.class));

        HttpServerConfig https = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptionsForManagementInterface(https, buildTimeConfig, managementConfig,
                Collections.emptyList(), ProxyProtocolListener.HTTPS);
        assertThat(https.getTcpConfig().isUseProxyProtocol()).isFalse();
    }

    @Test
    void managementHttp2LimitsAreApplied() {
        ManagementInterfaceBuildTimeConfig buildTimeConfig = minimalManagementBuildTimeConfig();
        ManagementConfig managementConfig = minimalManagementConfig();
        ServerLimitsConfig limits = managementConfig.limits();
        when(limits.headerTableSize()).thenReturn(OptionalLong.of(1024));
        when(limits.maxConcurrentStreams()).thenReturn(42L);
        when(limits.maxFrameSize()).thenReturn(OptionalInt.of(32768));
        when(limits.maxHeaderListSize()).thenReturn(OptionalLong.of(4096));
        when(limits.rstFloodMaxRstFramePerWindow()).thenReturn(OptionalInt.of(50));
        when(limits.rstFloodWindowDuration()).thenReturn(Optional.of(Duration.ofSeconds(10)));

        HttpServerConfig config = new HttpServerConfig();
        HttpServerOptionsUtils.applyCommonOptionsForManagementInterface(config, buildTimeConfig, managementConfig,
                Collections.emptyList(), ProxyProtocolListener.HTTPS);

        Http2Settings settings = config.getHttp2Config().getInitialSettings();
        assertThat(settings.getHeaderTableSize()).isEqualTo(1024);
        assertThat(settings.getMaxConcurrentStreams()).isEqualTo(42);
        assertThat(settings.getMaxFrameSize()).isEqualTo(32768);
        assertThat(settings.getMaxHeaderListSize()).isEqualTo(4096);
        assertThat(config.getHttp2Config().getRstFloodMaxRstFramePerWindow()).isEqualTo(50);
        assertThat(config.getHttp2Config().getRstFloodWindowDuration()).isEqualTo(Duration.ofSeconds(10));
    }

    private ManagementInterfaceBuildTimeConfig minimalManagementBuildTimeConfig() {
        ManagementInterfaceBuildTimeConfig config = mock(ManagementInterfaceBuildTimeConfig.class);
        when(config.enableCompression()).thenReturn(false);
        when(config.enableDecompression()).thenReturn(false);
        when(config.compressionLevel()).thenReturn(OptionalInt.empty());
        return config;
    }

    private ManagementConfig minimalManagementConfig() {
        ManagementConfig config = mock(ManagementConfig.class);

        when(config.host()).thenReturn("localhost");
        when(config.idleTimeout()).thenReturn(Duration.ofMinutes(30));
        when(config.acceptBacklog()).thenReturn(-1);
        when(config.handle100ContinueAutomatically()).thenReturn(false);
        when(config.useSemicolonAsQueryParamDelimiter()).thenReturn(false);
        when(config.compressionContentSizeThreshold()).thenReturn(0);
        when(config.logActivity()).thenReturn(false);
        when(config.proxyProtocolTimeout()).thenReturn(Duration.ofSeconds(10));
        when(config.tcpUserTimeout()).thenReturn(Duration.ZERO);
        when(config.soLinger()).thenReturn(-1);
        when(config.tcpKeepAlive()).thenReturn(false);
        when(config.reuseAddress()).thenReturn(true);
        when(config.trafficClass()).thenReturn(-1);
        when(config.sendBufferSize()).thenReturn(OptionalInt.empty());
        when(config.receiveBufferSize()).thenReturn(OptionalInt.empty());
        when(config.readIdleTimeout()).thenReturn(Duration.ZERO);
        when(config.writeIdleTimeout()).thenReturn(Duration.ZERO);

        ServerLimitsConfig limits = mock(ServerLimitsConfig.class);
        when(limits.maxHeaderSize()).thenReturn(MemorySize.of("20k"));
        when(limits.maxChunkSize()).thenReturn(MemorySize.of("8k"));
        when(limits.maxInitialLineLength()).thenReturn(4096);
        when(limits.maxFormAttributeSize()).thenReturn(MemorySize.of("2k"));
        when(limits.maxFormFields()).thenReturn(256);
        when(limits.maxFormBufferedBytes()).thenReturn(MemorySize.of("1k"));
        when(limits.maxQueryParameters()).thenReturn(1024);
        when(config.limits()).thenReturn(limits);

        ProxyConfig proxy = mock(ProxyConfig.class);
        when(proxy.useProxyProtocol()).thenReturn(false);
        when(config.proxy()).thenReturn(proxy);

        WebsocketServerConfig ws = mock(WebsocketServerConfig.class);
        when(ws.maxFrameSize()).thenReturn(Optional.empty());
        when(ws.maxMessageSize()).thenReturn(Optional.empty());
        when(ws.perFrameCompression()).thenReturn(true);
        when(ws.perMessageCompression()).thenReturn(true);
        when(ws.compressionLevel()).thenReturn(6);
        when(ws.allowServerNoContext()).thenReturn(false);
        when(ws.preferredClientNoContext()).thenReturn(false);
        when(ws.closingTimeout()).thenReturn(10);
        when(ws.acceptUnmaskedFrames()).thenReturn(false);
        when(config.websocketServer()).thenReturn(ws);

        return config;
    }

    private VertxHttpConfig minimalHttpConfig() {
        return minimalHttpConfig(true);
    }

    private VertxHttpConfig minimalHttpConfig(boolean http2Enabled) {
        VertxHttpConfig config = mock(VertxHttpConfig.class);

        when(config.host()).thenReturn("localhost");
        when(config.hostEnabled()).thenReturn(true);
        when(config.determinePort(Mockito.any())).thenReturn(8080);
        when(config.idleTimeout()).thenReturn(Duration.ofMinutes(30));
        when(config.http2()).thenReturn(http2Enabled);
        when(config.http2PushEnabled()).thenReturn(true);
        when(config.http2ConnectionWindowSize()).thenReturn(OptionalInt.empty());
        when(config.initialWindowSize()).thenReturn(OptionalInt.empty());
        when(config.soReusePort()).thenReturn(false);
        when(config.tcpQuickAck()).thenReturn(false);
        when(config.tcpCork()).thenReturn(false);
        when(config.tcpFastOpen()).thenReturn(false);
        when(config.acceptBacklog()).thenReturn(-1);
        when(config.handle100ContinueAutomatically()).thenReturn(false);

        ServerLimitsConfig limits = mock(ServerLimitsConfig.class);
        when(limits.maxHeaderSize()).thenReturn(MemorySize.of("20k"));
        when(limits.maxChunkSize()).thenReturn(MemorySize.of("8k"));
        when(limits.maxFormAttributeSize()).thenReturn(MemorySize.of("2k"));
        when(limits.maxFormFields()).thenReturn(256);
        when(limits.maxFormBufferedBytes()).thenReturn(MemorySize.of("1k"));
        when(limits.maxInitialLineLength()).thenReturn(4096);
        when(limits.maxQueryParameters()).thenReturn(1024);
        when(limits.headerTableSize()).thenReturn(OptionalLong.empty());
        when(limits.maxConcurrentStreams()).thenReturn(128L);
        when(limits.maxFrameSize()).thenReturn(OptionalInt.empty());
        when(limits.maxHeaderListSize()).thenReturn(OptionalLong.empty());
        when(limits.rstFloodMaxRstFramePerWindow()).thenReturn(OptionalInt.empty());
        when(limits.rstFloodWindowDuration()).thenReturn(Optional.empty());
        when(config.limits()).thenReturn(limits);

        TrafficShapingConfig trafficShaping = mock(TrafficShapingConfig.class);
        when(trafficShaping.enabled()).thenReturn(false);
        when(config.trafficShaping()).thenReturn(trafficShaping);

        ProxyConfig proxy = mock(ProxyConfig.class);
        when(proxy.useProxyProtocol()).thenReturn(false);
        when(config.proxy()).thenReturn(proxy);

        when(config.tcpUserTimeout()).thenReturn(Duration.ZERO);
        when(config.soLinger()).thenReturn(-1);
        when(config.sendBufferSize()).thenReturn(OptionalInt.empty());
        when(config.receiveBufferSize()).thenReturn(OptionalInt.empty());
        when(config.readIdleTimeout()).thenReturn(Duration.ZERO);
        when(config.writeIdleTimeout()).thenReturn(Duration.ZERO);
        when(config.compressionContentSizeThreshold()).thenReturn(0);
        when(config.proxyProtocolTimeout()).thenReturn(Duration.ofSeconds(10));
        when(config.http2MaxSmallContinuationFrames()).thenReturn(OptionalInt.empty());
        when(config.decoderInitialBufferSize()).thenReturn(128);
        when(config.tcpKeepAlive()).thenReturn(false);
        when(config.logActivity()).thenReturn(false);
        when(config.activityLogDataFormat()).thenReturn(VertxHttpConfig.ActivityLogDataFormat.HEX_DUMP);
        when(config.reuseAddress()).thenReturn(true);
        when(config.trafficClass()).thenReturn(-1);

        WebsocketServerConfig ws = mock(WebsocketServerConfig.class);
        when(ws.maxFrameSize()).thenReturn(Optional.empty());
        when(ws.maxMessageSize()).thenReturn(Optional.empty());
        when(ws.perFrameCompression()).thenReturn(true);
        when(ws.perMessageCompression()).thenReturn(true);
        when(ws.compressionLevel()).thenReturn(6);
        when(ws.allowServerNoContext()).thenReturn(false);
        when(ws.preferredClientNoContext()).thenReturn(false);
        when(ws.closingTimeout()).thenReturn(10);
        when(ws.acceptUnmaskedFrames()).thenReturn(false);
        when(config.websocketServer()).thenReturn(ws);

        return config;
    }
}
