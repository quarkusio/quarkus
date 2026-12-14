package io.quarkus.grpc.runtime.supports;

import static io.grpc.internal.GrpcUtil.DEFAULT_MAX_MESSAGE_SIZE;
import static io.quarkus.grpc.runtime.supports.SSLConfigHelper.configureJksKeyCertOptions;
import static io.quarkus.grpc.runtime.supports.SSLConfigHelper.configureJksTrustOptions;
import static io.quarkus.grpc.runtime.supports.SSLConfigHelper.configurePemKeyCertOptions;
import static io.quarkus.grpc.runtime.supports.SSLConfigHelper.configurePemTrustOptions;
import static io.quarkus.grpc.runtime.supports.SSLConfigHelper.configurePfxKeyCertOptions;
import static io.quarkus.grpc.runtime.supports.SSLConfigHelper.configurePfxTrustOptions;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.enterprise.context.spi.CreationalContext;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.context.ManagedExecutor;
import org.jboss.logging.Logger;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ClientInterceptors;
import io.grpc.ManagedChannel;
import io.grpc.MethodDescriptor;
import io.quarkus.arc.BeanDestroyer;
import io.quarkus.grpc.api.ChannelBuilderCustomizer;
import io.quarkus.grpc.runtime.GrpcClientInterceptorContainer;
import io.quarkus.grpc.runtime.config.GrpcClientConfiguration;
import io.quarkus.grpc.runtime.config.GrpcConfiguration;
import io.quarkus.grpc.runtime.stork.StorkGrpcChannel;
import io.quarkus.grpc.runtime.stork.VertxStorkMeasuringGrpcInterceptor;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.util.ClassPathUtils;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.quarkus.tls.runtime.config.TlsConfigUtils;
import io.quarkus.value.registry.ValueRegistry;
import io.quarkus.vertx.core.runtime.config.VertxConfiguration;
import io.quarkus.vertx.http.HttpServer;
import io.smallrye.stork.Stork;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.net.SocketAddress;
import io.vertx.grpc.client.GrpcClient;
import io.vertx.grpc.client.GrpcClientOptions;
import io.vertx.grpcio.client.GrpcIoClient;
import io.vertx.grpcio.client.GrpcIoClientChannel;

@SuppressWarnings({ "OptionalIsPresent" })
@Singleton
public class Channels {

    private static final Logger LOGGER = Logger.getLogger(Channels.class.getName());

    private final GrpcConfiguration grpcConfig;
    private final GrpcClientInterceptorContainer interceptorContainer;
    @SuppressWarnings("rawtypes")
    private final Instance<ChannelBuilderCustomizer> channelBuilderCustomizerInstances;
    private final TlsConfigurationRegistry tlsConfigurationRegistry;
    private final ValueRegistry valueRegistry;
    private final VertxConfiguration vertxConfig;
    private final Vertx vertx;
    private final ManagedExecutor managedExecutor;

    @SuppressWarnings("rawtypes")
    Channels(GrpcConfiguration grpcConfig,
            GrpcClientInterceptorContainer interceptorContainer,
            @Any Instance<ChannelBuilderCustomizer> channelBuilderCustomizerInstances,
            TlsConfigurationRegistry tlsConfigurationRegistry,
            ValueRegistry valueRegistry,
            VertxConfiguration vertxConfig,
            Vertx vertx,
            ManagedExecutor managedExecutor) {
        this.grpcConfig = grpcConfig;
        this.interceptorContainer = interceptorContainer;
        this.channelBuilderCustomizerInstances = channelBuilderCustomizerInstances;
        this.tlsConfigurationRegistry = tlsConfigurationRegistry;
        this.valueRegistry = valueRegistry;
        this.vertxConfig = vertxConfig;
        this.vertx = vertx;
        this.managedExecutor = managedExecutor;
    }

    @SuppressWarnings("rawtypes")
    public Channel createChannel(String name, Set<String> perClientInterceptors) throws Exception {
        GrpcClientConfiguration clientConfig = grpcConfig.clients().get(name);

        String host = clientConfig.host();
        int port = clientConfig.port();
        if (LaunchMode.current() == LaunchMode.TEST) {
            if (clientConfig.testPort().isPresent()) {
                port = clientConfig.testPort().getAsInt();
            } else {
                boolean clientUsesTls = clientConfig.tlsConfigurationName().isPresent() || clientConfig.tls().enabled()
                        || (clientConfig.plainText().isPresent() && !clientConfig.plainText().get());
                HttpServer httpServer = valueRegistry.get(HttpServer.HTTP_SERVER);
                int actualPort = clientUsesTls ? httpServer.getSecurePort() : httpServer.getPort();
                if (actualPort > 0) {
                    port = actualPort;
                } else {
                    port = clientUsesTls ? 8444 : 8081;
                }
            }
        }

        String nameResolver = clientConfig.nameResolver();

        boolean stork = Stork.STORK.equalsIgnoreCase(nameResolver);
        boolean useDomainSocket = clientConfig.domainSocket().isPresent();
        if (useDomainSocket && stork) {
            throw new IllegalArgumentException(
                    "gRPC client '" + name + "' cannot use both domain-socket and Stork name resolver");
        }

        String[] resolverSplit = nameResolver.split(":");
        String resolver = resolverSplit[0];

        // Client-side interceptors
        if (stork) {
            perClientInterceptors = new HashSet<>(perClientInterceptors);
            perClientInterceptors.add(VertxStorkMeasuringGrpcInterceptor.class.getName());
        }

        @SuppressWarnings("rawtypes")
        List<ChannelBuilderCustomizer> channelBuilderCustomizers = channelBuilderCustomizerInstances
                .stream()
                .sorted(Comparator.<ChannelBuilderCustomizer, Integer> comparing(ChannelBuilderCustomizer::priority))
                .toList();

        // Look whether the client use plain text
        // If set -> use the configured value
        // Otherwise -> if tls is enabled ot tls-configuration-name is set -> true
        boolean plainText;
        if (clientConfig.plainText().isPresent()) {
            plainText = clientConfig.plainText().get();
        } else {
            plainText = !clientConfig.tls().enabled() && clientConfig.tlsConfigurationName().isEmpty();
        }

        HttpClientOptions options = new HttpClientOptions();
        options.setHttp2MultiplexImplementation(vertxConfig.useHttp2MultiplexImplementation());
        options.setHttp2ClearTextUpgrade(false); // this fixes i30379

        // Start with almost empty options and default max msg size ...
        GrpcClientOptions clientOptions = new GrpcClientOptions()
                .setMaxMessageSize(clientConfig.maxInboundMessageSize().orElse(DEFAULT_MAX_MESSAGE_SIZE));

        for (ChannelBuilderCustomizer customizer : channelBuilderCustomizers) {
            customizer.customize(name, clientConfig, clientOptions);
        }

        if (!plainText) {
            // always set ssl + alpn for plain-text=false
            options.setSsl(true);
            options.setUseAlpn(true);

            TlsConfiguration configuration = null;
            if (clientConfig.tlsConfigurationName().isPresent()) {
                Optional<TlsConfiguration> maybeConfiguration = tlsConfigurationRegistry
                        .get(clientConfig.tlsConfigurationName().get());
                if (!maybeConfiguration.isPresent()) {
                    throw new IllegalStateException("Unable to find the TLS configuration "
                            + clientConfig.tlsConfigurationName().get() + " for the gRPC client " + name + ".");
                }
                configuration = maybeConfiguration.get();
            } else if (tlsConfigurationRegistry.getDefault().isPresent()
                    && (tlsConfigurationRegistry.getDefault().get().getTrustStoreOptions() != null
                            || tlsConfigurationRegistry.getDefault().get().isTrustAll())) {
                configuration = tlsConfigurationRegistry.getDefault().get();
            }

            if (configuration != null) {
                TlsConfigUtils.configure(options, configuration);
            } else if (clientConfig.tls().enabled()) {
                GrpcClientConfiguration.TlsClientConfig tls = clientConfig.tls();
                options.setSsl(true).setTrustAll(tls.trustAll());

                configurePemTrustOptions(options, tls.trustCertificatePem());
                configureJksTrustOptions(options, tls.trustCertificateJks());
                configurePfxTrustOptions(options, tls.trustCertificateP12());

                configurePemKeyCertOptions(options, tls.keyCertificatePem());
                configureJksKeyCertOptions(options, tls.keyCertificateJks());
                configurePfxKeyCertOptions(options, tls.keyCertificateP12());
                options.setVerifyHost(tls.verifyHostname());
            }
        }

        options.setKeepAlive(clientConfig.keepAliveWithoutCalls());
        Optional<Duration> keepAliveTimeout = clientConfig.keepAliveTimeout();
        if (keepAliveTimeout.isPresent()) {
            int keepAliveTimeoutN = (int) keepAliveTimeout.get().toSeconds();
            options.setKeepAliveTimeout(keepAliveTimeoutN);
            options.setHttp2KeepAliveTimeout(keepAliveTimeoutN);
        }
        Optional<Duration> idleTimeout = clientConfig.idleTimeout();
        if (idleTimeout.isPresent()) {
            options.setIdleTimeout((int) idleTimeout.get().toMillis());
            options.setIdleTimeoutUnit(TimeUnit.MILLISECONDS);
        }

        // Use the convention defined by Quarkus Micrometer Vert.x metrics to create metrics prefixed with grpc.<name>.
        // See io.quarkus.micrometer.runtime.binder.vertx.VertxMeterBinderAdapter.extractPrefix and
        // io.quarkus.micrometer.runtime.binder.vertx.VertxMeterBinderAdapter.extractClientName
        options.setMetricsName("grpc|" + name);

        GrpcIoClient client = GrpcIoClient.client(
                vertx,
                clientOptions,
                options);

        Channel channel;
        String authority;
        if (stork) {
            channel = new StorkGrpcChannel(client, clientConfig.host(), clientConfig.stork(), managedExecutor);
            authority = host + ":" + port;
            LOGGER.debugf("Target for client '%s': %s (stork)", name, host);
        } else if (useDomainSocket) {
            String socketPath = clientConfig.domainSocket().get();
            authority = "localhost";
            channel = new GrpcIoClientChannel(client, new DomainSocketAddress(socketPath));
            LOGGER.debugf("Target for client '%s': unix:%s", name, socketPath);
        } else {
            channel = new GrpcIoClientChannel(client, SocketAddress.inetSocketAddress(port, host));
            authority = host + ":" + port;
            LOGGER.debugf("Target for client '%s': %s", name, authority);
        }

        List<ClientInterceptor> interceptors = new ArrayList<>();
        interceptors.addAll(interceptorContainer.getSortedPerServiceInterceptors(perClientInterceptors));
        interceptors.addAll(interceptorContainer.getSortedGlobalInterceptors());

        LOGGER.debug("Creating Vert.x gRPC channel ...");

        return new InternalGrpcChannel(client, channel, ClientInterceptors.intercept(channel, interceptors),
                authority);

    }

    private static Buffer bufferFor(Path path, String resourceName) throws IOException {
        try (InputStream stream = streamFor(path, resourceName)) {
            return Buffer.buffer(stream.readAllBytes());
        }
    }

    private static InputStream streamFor(Path path, String resourceName) {
        final InputStream resource = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(ClassPathUtils.toResourceName(path));
        if (resource != null) {
            return resource;
        } else {
            try {
                return Files.newInputStream(path);
            } catch (IOException e) {
                throw new UncheckedIOException("Unable to read " + resourceName + " from " + path, e);
            }
        }
    }

    public static class ChannelDestroyer implements BeanDestroyer<Channel> {

        @Override
        public void destroy(Channel instance, CreationalContext<Channel> creationalContext, Map<String, Object> params) {
            if (instance instanceof ManagedChannel channel) {
                LOGGER.info("Shutting down gRPC channel " + channel);
                channel.shutdownNow();
                try {
                    channel.awaitTermination(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    LOGGER.info("Unable to shutdown channel after 10 seconds");
                    Thread.currentThread().interrupt();
                }
            } else if (instance instanceof InternalGrpcChannel channel) {
                Channel original = channel.original;
                LOGGER.info("Shutting down Vert.x gRPC channel " + original);
                try {
                    if (original instanceof StorkGrpcChannel) {
                        ((StorkGrpcChannel) original).close();
                    }
                    channel.client.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
                } catch (ExecutionException | TimeoutException e) {
                    LOGGER.warn("Unable to shutdown channel after 10 seconds", e);
                } catch (InterruptedException e) {
                    LOGGER.info("Unable to shutdown channel after 10 seconds");
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private static class InternalGrpcChannel extends Channel {
        private final GrpcClient client;
        private final Channel original;
        private final Channel delegate;
        private final String authority;

        public InternalGrpcChannel(GrpcClient client, Channel original, Channel delegate,
                String authority) {
            this.client = client;
            this.original = original;
            this.delegate = delegate;
            this.authority = authority;
        }

        @Override
        public <RequestT, ResponseT> ClientCall<RequestT, ResponseT> newCall(
                MethodDescriptor<RequestT, ResponseT> methodDescriptor, CallOptions callOptions) {
            return delegate.newCall(methodDescriptor, callOptions);
        }

        @Override
        public String authority() {
            return authority;
        }
    }

    /**
     * gRPC over HTTP/2 requires the {@code :authority} pseudo-header, which Vert.x derives from
     * {@link SocketAddress#host()}. The standard {@code SocketAddress.domainSocketAddress()} returns
     * {@code null} for host, so we provide {@code "localhost"} to satisfy the gRPC protocol requirement.
     */
    private record DomainSocketAddress(String path) implements SocketAddress {

        @Override
        public String host() {
            return "localhost";
        }

        @Override
        public String hostName() {
            return "localhost";
        }

        @Override
        public int port() {
            return 0;
        }

        @Override
        public boolean isDomainSocket() {
            return true;
        }

        @Override
        public boolean isInetSocket() {
            return false;
        }

        @Override
        public String hostAddress() {
            return null;
        }

        @Override
        public String toString() {
            return path;
        }
    }
}
