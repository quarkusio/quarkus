package io.quarkus.rest.client.reactive.runtime;

import static io.quarkus.rest.client.reactive.runtime.Constants.DEFAULT_MAX_CHUNK_SIZE;

import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.RuntimeType;
import jakarta.ws.rs.core.Configuration;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.ParamConverterProvider;

import org.eclipse.microprofile.rest.client.RestClientBuilder;
import org.eclipse.microprofile.rest.client.RestClientDefinitionException;
import org.eclipse.microprofile.rest.client.ext.QueryParamStyle;
import org.eclipse.microprofile.rest.client.ext.ResponseExceptionMapper;
import org.jboss.resteasy.reactive.client.TlsConfig;
import org.jboss.resteasy.reactive.client.api.ClientLogger;
import org.jboss.resteasy.reactive.client.api.InvalidRestClientDefinitionException;
import org.jboss.resteasy.reactive.client.api.LoggingScope;
import org.jboss.resteasy.reactive.client.api.QuarkusRestClientProperties;
import org.jboss.resteasy.reactive.client.handlers.RedirectHandler;
import org.jboss.resteasy.reactive.client.impl.ClientBuilderImpl;
import org.jboss.resteasy.reactive.client.impl.ClientImpl;
import org.jboss.resteasy.reactive.client.impl.VertxRequestCustomizingClientBuilder;
import org.jboss.resteasy.reactive.client.impl.WebTargetImpl;
import org.jboss.resteasy.reactive.client.impl.multipart.PausableHttpPostRequestEncoder;
import org.jboss.resteasy.reactive.common.jaxrs.ConfigurationImpl;
import org.jboss.resteasy.reactive.common.jaxrs.MultiFormParamMode;
import org.jboss.resteasy.reactive.common.jaxrs.MultiQueryParamMode;
import org.jboss.resteasy.reactive.common.util.CaseInsensitiveMap;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.proxy.ProxyConfiguration;
import io.quarkus.proxy.ProxyConfigurationRegistry;
import io.quarkus.rest.client.reactive.ParamStyle;
import io.quarkus.rest.client.reactive.runtime.context.HttpClientOptionsContextResolver;
import io.quarkus.restclient.config.RestClientsConfig;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.vertx.core.runtime.config.VertxConfiguration;
import io.smallrye.config.Config;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.net.KeyCertOptions;
import io.vertx.core.net.ProxyType;
import io.vertx.core.net.SSLEngineOptions;
import io.vertx.core.net.SSLOptions;
import io.vertx.core.net.TrustOptions;

/**
 * Builder implementation for MicroProfile Rest Client
 */
public class RestClientBuilderImpl implements RestClientBuilder, VertxRequestCustomizingClientBuilder<RestClientBuilderImpl> {

    private static final String DEFAULT_MAPPER_DISABLED = "microprofile.rest.client.disable.default.mapper";
    private static final String TLS_TRUST_ALL = "quarkus.tls.trust-all";
    private static final String ENABLE_COMPRESSION = "quarkus.http.enable-compression";

    private final ClientBuilderImpl clientBuilder = (ClientBuilderImpl) new ClientBuilderImpl()
            .withConfig(new ConfigurationImpl(RuntimeType.CLIENT));
    private final List<ResponseExceptionMapper<?>> exceptionMappers = new ArrayList<>();
    // priorities given explicitly when registering an exception mapper, which take precedence over its getPriority()
    private final Map<ResponseExceptionMapper<?>, Integer> exceptionMapperPriorities = new IdentityHashMap<>();
    private final List<RedirectHandler> redirectHandlers = new ArrayList<>();
    private final List<ParamConverterProvider> paramConverterProviders = new ArrayList<>();

    private URI uri;
    private Boolean followRedirects;
    private ParamStyle queryParamStyle;
    private ParamStyle formParamStyle;
    private MultivaluedMap<String, Object> headers = new CaseInsensitiveMap<>();

    private String multipartPostEncoderMode;
    private String proxyHost;
    private Integer proxyPort;
    private String proxyUser;
    private String proxyPassword;
    private String nonProxyHosts;
    private Duration proxyConnectTimeout;
    private ProxyType proxyType;

    private ClientLogger clientLogger;
    private LoggingScope loggingScope;
    private Integer loggingBodyLimit;
    private Set<String> maskedHeaders;

    private Boolean trustAll;
    private String userAgent;
    private Boolean disableDefaultMapper;
    private Boolean enableCompression;
    private String domainSocketPath;
    private Consumer<HttpClientOptions> clientOptionsCustomizer;

    @Override
    public RestClientBuilderImpl baseUrl(URL url) {
        try {
            this.uri = url.toURI();
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Failed to convert REST client URL to URI", e);
        }
        return this;
    }

    @Override
    public RestClientBuilderImpl connectTimeout(long timeout, TimeUnit timeUnit) {
        clientBuilder.connectTimeout(timeout, timeUnit);
        return this;
    }

    @Override
    public RestClientBuilderImpl readTimeout(long timeout, TimeUnit timeUnit) {
        clientBuilder.readTimeout(timeout, timeUnit);
        return this;
    }

    public RestClientBuilderImpl tlsConfiguration(TlsConfiguration tlsConfiguration) {
        clientBuilder.tlsConfig(new TlsConfig() {
            @Override
            public KeyStore getKeyStore() {
                return tlsConfiguration.getKeyStore();
            }

            @Override
            public KeyCertOptions getKeyStoreOptions() {
                return tlsConfiguration.getKeyStoreOptions();
            }

            @Override
            public KeyStore getTrustStore() {
                return tlsConfiguration.getTrustStore();
            }

            @Override
            public TrustOptions getTrustStoreOptions() {
                return tlsConfiguration.getTrustStoreOptions();
            }

            @Override
            public SSLOptions getSSLOptions() {
                return tlsConfiguration.getClientSSLOptions();
            }

            @Override
            public Optional<SSLEngineOptions> getSslEngineOptions() {
                return tlsConfiguration.getSslEngineOptions();
            }

            @Override
            public SSLContext createSSLContext() throws Exception {
                return tlsConfiguration.createSSLContext();
            }

            @Override
            public Optional<String> getHostnameVerificationAlgorithm() {
                return tlsConfiguration.getHostnameVerificationAlgorithm();
            }

            @Override
            public boolean usesSni() {
                return tlsConfiguration.usesSni();
            }

            @Override
            public boolean isTrustAll() {
                return tlsConfiguration.isTrustAll();
            }

            @Override
            public Optional<String> getName() {
                return Optional.ofNullable(tlsConfiguration.getName());
            }
        });
        return this;
    }

    @Override
    public RestClientBuilderImpl sslContext(SSLContext sslContext) {
        clientBuilder.sslContext(sslContext);
        return this;
    }

    public RestClientBuilderImpl verifyHost(boolean verifyHost) {
        clientBuilder.verifyHost(verifyHost);
        return this;
    }

    @Override
    public RestClientBuilderImpl trustStore(KeyStore trustStore) {
        clientBuilder.trustStore(trustStore);
        return this;
    }

    public RestClientBuilderImpl trustStore(KeyStore trustStore, String trustStorePassword) {
        clientBuilder.trustStore(trustStore, trustStorePassword.toCharArray());
        return this;
    }

    @Override
    public RestClientBuilderImpl keyStore(KeyStore keyStore, String keystorePassword) {
        clientBuilder.keyStore(keyStore, keystorePassword);
        return this;
    }

    @Override
    public RestClientBuilderImpl hostnameVerifier(HostnameVerifier hostnameVerifier) {
        clientBuilder.hostnameVerifier(hostnameVerifier);
        return this;
    }

    @Override
    public RestClientBuilderImpl followRedirects(final boolean follow) {
        this.followRedirects = follow;
        return this;
    }

    @Override
    public RestClientBuilderImpl proxyAddress(final String proxyHost, final int proxyPort) {
        if (proxyHost == null) {
            throw new IllegalArgumentException("proxyHost must not be null");
        }
        if ((proxyPort <= 0 || proxyPort > 65535) && !proxyHost.equals("none")) {
            throw new IllegalArgumentException("Invalid port number");
        }
        this.proxyHost = proxyHost;
        this.proxyPort = proxyPort;

        return this;
    }

    public RestClientBuilderImpl proxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
        return this;
    }

    public RestClientBuilderImpl proxyUser(String proxyUser) {
        this.proxyUser = proxyUser;
        return this;
    }

    public RestClientBuilderImpl nonProxyHosts(String nonProxyHosts) {
        this.nonProxyHosts = nonProxyHosts;
        return this;
    }

    public RestClientBuilderImpl proxyConnectTimeout(Duration proxyConnectTimeout) {
        this.proxyConnectTimeout = proxyConnectTimeout;
        return this;
    }

    public RestClientBuilderImpl proxyType(io.quarkus.proxy.ProxyType proxyType) {
        this.proxyType = toVertxProxyType(proxyType);
        return this;
    }

    static ProxyType toVertxProxyType(io.quarkus.proxy.ProxyType type) {
        return switch (type) {
            case HTTP -> ProxyType.HTTP;
            case SOCKS4 -> ProxyType.SOCKS4;
            case SOCKS5 -> ProxyType.SOCKS5;
        };
    }

    public RestClientBuilderImpl multipartPostEncoderMode(String mode) {
        this.multipartPostEncoderMode = mode;
        return this;
    }

    public RestClientBuilderImpl clientLogger(ClientLogger clientLogger) {
        this.clientLogger = clientLogger;
        return this;
    }

    public RestClientBuilderImpl loggingScope(LoggingScope loggingScope) {
        this.loggingScope = loggingScope;
        return this;
    }

    public RestClientBuilderImpl loggingBodyLimit(Integer limit) {
        this.loggingBodyLimit = limit;
        return this;
    }

    public RestClientBuilderImpl loggingMaskedHeaders(Set<String> maskedHeaders) {
        this.maskedHeaders = maskedHeaders;
        return this;
    }

    public RestClientBuilderImpl trustAll(boolean trustAll) {
        this.trustAll = trustAll;
        return this;
    }

    public RestClientBuilderImpl userAgent(String userAgent) {
        this.userAgent = userAgent;
        return this;
    }

    public RestClientBuilderImpl disableDefaultMapper(Boolean disableDefaultMapper) {
        this.disableDefaultMapper = disableDefaultMapper;
        return this;
    }

    public RestClientBuilderImpl enableCompression(boolean enableCompression) {
        this.enableCompression = enableCompression;
        return this;
    }

    public RestClientBuilderImpl domainSocket(String path) {
        this.domainSocketPath = path;
        return this;
    }

    @Override
    public RestClientBuilderImpl httpClientOptions(Class<? extends HttpClientOptions> httpClientOptionsClass) {
        HttpClientOptions bean = BeanGrabber.getBeanIfDefined(httpClientOptionsClass);
        if (bean == null) {
            throw new IllegalArgumentException("Failed to instantiate the HTTP client options " + httpClientOptionsClass
                    + ". Make sure the bean is properly configured for CDI injection.");
        }

        return httpClientOptions(bean);
    }

    @Override
    public RestClientBuilderImpl httpClientOptions(HttpClientOptions httpClientOptions) {
        register(new HttpClientOptionsContextResolver(httpClientOptions));
        return this;
    }

    public RestClientBuilderImpl clientOptionsCustomizer(Consumer<HttpClientOptions> clientOptionsCustomizer) {
        clientBuilder.clientOptionsCustomizer(clientOptionsCustomizer);
        return this;
    }

    @Override
    public RestClientBuilderImpl httpClientOptionsCustomizer(Consumer<HttpClientOptions> httpClientOptionsCustomizer) {
        return clientOptionsCustomizer(httpClientOptionsCustomizer);
    }

    public RestClientBuilderImpl clientRequestCustomizer(Consumer<HttpClientRequest> clientRequestCustomizer) {
        clientBuilder.clientRequestCustomizer(clientRequestCustomizer);
        return this;
    }

    @Override
    public RestClientBuilderImpl httpClientRequestCustomizer(Consumer<HttpClientRequest> httpClientOptionsCustomizer) {
        return clientRequestCustomizer(httpClientOptionsCustomizer);
    }

    @Override
    public RestClientBuilderImpl executorService(ExecutorService executor) {
        throw new IllegalArgumentException("Specifying executor service is not supported. " +
                "The underlying call is non-blocking, " +
                "there is no reason to offload the call to a separate thread pool.");
    }

    @Override
    public Configuration getConfiguration() {
        return clientBuilder.getConfiguration();
    }

    @Override
    public RestClientBuilderImpl property(String name, Object value) {
        clientBuilder.property(name, value);
        return this;
    }

    @Override
    public RestClientBuilderImpl register(Class<?> componentClass) {
        Object bean = BeanGrabber.getBeanIfDefined(componentClass);
        if (bean != null) {
            registerMpSpecificProvider(bean, null);
            clientBuilder.register(bean);
        } else {
            registerMpSpecificProvider(componentClass, null);
            clientBuilder.register(componentClass);
        }
        return this;
    }

    @Override
    public RestClientBuilderImpl register(Class<?> componentClass, int priority) {
        register(componentClass, priority, priority);
        return this;
    }

    /**
     * @param exceptionMapperPriority the priority that orders the component among the
     *        {@link ResponseExceptionMapper}s, or {@code null} to use {@link ResponseExceptionMapper#getPriority()}
     */
    private void register(Class<?> componentClass, int priority, Integer exceptionMapperPriority) {
        InstanceHandle<?> instance = Arc.container().instance(componentClass);
        if (instance.isAvailable()) {
            registerMpSpecificProvider(instance.get(), exceptionMapperPriority);
            clientBuilder.register(instance.get(), priority);
        } else {
            registerMpSpecificProvider(componentClass, exceptionMapperPriority);
            clientBuilder.register(componentClass, priority);
        }
    }

    @Override
    public RestClientBuilderImpl register(Class<?> componentClass, Class<?>... contracts) {
        InstanceHandle<?> instance = Arc.container().instance(componentClass);
        if (instance.isAvailable()) {
            registerMpSpecificProvider(instance.get(), null);
            clientBuilder.register(instance.get(), contracts);
        } else {
            registerMpSpecificProvider(componentClass, null);
            clientBuilder.register(componentClass, contracts);
        }
        return this;
    }

    @Override
    public RestClientBuilderImpl register(Class<?> componentClass, Map<Class<?>, Integer> contracts) {
        InstanceHandle<?> instance = Arc.container().instance(componentClass);
        if (instance.isAvailable()) {
            registerMpSpecificProvider(instance.get(), exceptionMapperPriority(contracts));
            clientBuilder.register(instance.get(), contracts);
        } else {
            registerMpSpecificProvider(componentClass, exceptionMapperPriority(contracts));
            clientBuilder.register(componentClass, contracts);
        }
        return this;
    }

    @Override
    public RestClientBuilderImpl register(Object component) {
        registerMpSpecificProvider(component, null);
        clientBuilder.register(component);
        return this;
    }

    @Override
    public RestClientBuilderImpl register(Object component, int priority) {
        registerMpSpecificProvider(component, priority);
        clientBuilder.register(component, priority);
        return this;
    }

    @Override
    public RestClientBuilderImpl register(Object component, Class<?>... contracts) {
        registerMpSpecificProvider(component, null);
        clientBuilder.register(component, contracts);
        return this;
    }

    @Override
    public RestClientBuilderImpl register(Object component, Map<Class<?>, Integer> contracts) {
        registerMpSpecificProvider(component, exceptionMapperPriority(contracts));
        clientBuilder.register(component, contracts);
        return this;
    }

    @Override
    public RestClientBuilderImpl baseUri(URI uri) {
        this.uri = uri;
        return this;
    }

    private static Integer exceptionMapperPriority(Map<Class<?>, Integer> contracts) {
        return contracts == null ? null : contracts.get(ResponseExceptionMapper.class);
    }

    private void registerMpSpecificProvider(Class<?> componentClass, Integer exceptionMapperPriority) {
        if (ResponseExceptionMapper.class.isAssignableFrom(componentClass)
                || ParamConverterProvider.class.isAssignableFrom(componentClass)) {
            try {
                registerMpSpecificProvider(componentClass.getDeclaredConstructor().newInstance(), exceptionMapperPriority);
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException | NoSuchMethodException e) {
                throw new IllegalArgumentException("Failed to instantiate provider " + componentClass
                        + ". Does it have a public no-arg constructor?", e);
            }
        }
    }

    private void registerMpSpecificProvider(Object component, Integer exceptionMapperPriority) {
        if (component instanceof ResponseExceptionMapper<?> exceptionMapper) {
            exceptionMappers.add(exceptionMapper);
            if (exceptionMapperPriority != null) {
                exceptionMapperPriorities.put(exceptionMapper, exceptionMapperPriority);
            }
        }
        if (component instanceof ParamConverterProvider) {
            paramConverterProviders.add((ParamConverterProvider) component);
        }
    }

    @Override
    public RestClientBuilderImpl queryParamStyle(final QueryParamStyle style) {
        queryParamStyle = ParamStyle.from(style);
        return this;
    }

    public RestClientBuilderImpl queryParamStyle(final ParamStyle style) {
        queryParamStyle = style;
        return this;
    }

    public RestClientBuilderImpl formParamStyle(final ParamStyle style) {
        formParamStyle = style;
        return this;
    }

    @Override
    public RestClientBuilder header(final String name, final Object value) {
        headers.add(Objects.requireNonNull(name, "A header name is required."),
                Objects.requireNonNull(value, "Value for header is required."));
        return this;
    }

    @Override
    public <T> T build(Class<T> aClass) throws IllegalStateException, RestClientDefinitionException {
        ArcContainer arcContainer = Arc.container();
        if (arcContainer == null) {
            throw new IllegalStateException(
                    "The Reactive REST Client needs to be built within the context of a Quarkus application with a valid ArC (CDI) context running.");
        }

        Config config = Config.get();
        RestClientsConfig restClients = config.getConfigMapping(RestClientsConfig.class);

        // support overriding the URI from the override-uri property
        var overrideUrlKeyName = String.format("quarkus.rest-client.\"%s\".override-uri", aClass.getName());
        Optional<String> maybeOverrideUri = config.getOptionalValue(overrideUrlKeyName, String.class);
        if (maybeOverrideUri.isPresent()) {
            uri = URI.create(maybeOverrideUri.get());
        }

        if (uri == null) {
            if (domainSocketPath != null) {
                // the connection goes over the socket, so the URL only needs to provide a scheme and a Host header
                uri = RestClientCDIDelegateBuilder.DEFAULT_DOMAIN_SOCKET_URI;
            } else {
                // mandated by the spec
                throw new IllegalStateException("No URL specified. Cannot build a rest client without URL");
            }
        }

        RestClientListeners.get().forEach(listener -> listener.onNewClient(aClass, this));

        AnnotationRegisteredProviders annotationRegisteredProviders = arcContainer
                .instance(AnnotationRegisteredProviders.class).get();
        for (Map.Entry<Class<?>, Integer> provider : annotationRegisteredProviders.getProviders(aClass).entrySet()) {
            Class<?> providerClass = provider.getKey();
            Integer priority = provider.getValue();
            if (priority == null) {
                // a mapper registered without a priority (or a class missing from the index):
                // mappers are ordered by their getPriority(), and JAX-RS doesn't use the priority of a mapper
                register(providerClass, Priorities.USER, null);
            } else {
                register(providerClass, priority, priority);
            }
        }

        // the sort is stable, so mappers with the same priority keep their registration order
        exceptionMappers.sort(new Comparator<ResponseExceptionMapper<?>>() {
            @Override
            public int compare(ResponseExceptionMapper<?> first, ResponseExceptionMapper<?> second) {
                return Integer.compare(exceptionMapperPriorities.getOrDefault(first, first.getPriority()),
                        exceptionMapperPriorities.getOrDefault(second, second.getPriority()));
            }
        });
        redirectHandlers.sort(Comparator.comparingInt(RedirectHandler::getPriority));
        clientBuilder.register(new MicroProfileRestClientResponseFilter(exceptionMappers));
        clientBuilder.followRedirects(followRedirects != null ? followRedirects : restClients.followRedirects().orElse(false));

        RestClientsConfig.RestClientLoggingConfig configRootLogging = restClients.logging();

        LoggingScope effectiveLoggingScope = LoggingScope.NONE;
        if (getConfiguration().hasProperty(QuarkusRestClientProperties.LOGGING_SCOPE)) {
            effectiveLoggingScope = (LoggingScope) getConfiguration().getProperty(QuarkusRestClientProperties.LOGGING_SCOPE);
        } else if (loggingScope != null) { //scope, specified programmatically, takes precedence over global configuration
            effectiveLoggingScope = loggingScope;
        } else if (configRootLogging != null) {
            effectiveLoggingScope = configRootLogging.scope().map(LoggingScope::forName).orElse(LoggingScope.NONE);
        }
        clientBuilder.loggingScope(effectiveLoggingScope);

        Integer effectiveLoggingBodyLimit = 100;
        if (getConfiguration().hasProperty(QuarkusRestClientProperties.LOGGING_BODY_LIMIT)) {
            effectiveLoggingBodyLimit = (Integer) getConfiguration()
                    .getProperty(QuarkusRestClientProperties.LOGGING_BODY_LIMIT);
        } else if (loggingBodyLimit != null) { //bodyLimit, specified programmatically, takes precedence over global configuration
            effectiveLoggingBodyLimit = loggingBodyLimit;
        } else if (configRootLogging != null) {
            effectiveLoggingBodyLimit = configRootLogging.bodyLimit();
        }
        clientBuilder.loggingBodySize(effectiveLoggingBodyLimit);

        Set<String> effectiveMaskedHeaders = Collections.emptySet();
        if (getConfiguration().hasProperty(QuarkusRestClientProperties.LOGGING_MASKED_HEADERS)) {
            //noinspection unchecked
            effectiveMaskedHeaders = (Set<String>) getConfiguration()
                    .getProperty(QuarkusRestClientProperties.LOGGING_MASKED_HEADERS);
        } else if (maskedHeaders != null) { //maskedHeaders, specified programmatically, takes precedence over global configuration
            effectiveMaskedHeaders = maskedHeaders;
        } else if (configRootLogging != null) {
            effectiveMaskedHeaders = configRootLogging.maskedHeaders().orElse(Collections.emptySet());
        }
        clientBuilder.maskedHeaders(effectiveMaskedHeaders);

        if (clientLogger != null) {
            clientBuilder.clientLogger(clientLogger);
        } else {
            InstanceHandle<ClientLogger> clientLoggerInstance = arcContainer.instance(ClientLogger.class);
            if (clientLoggerInstance.isAvailable()) {
                clientBuilder.clientLogger(clientLoggerInstance.get());
            }
        }

        clientBuilder.multiQueryParamMode(toMultiQueryParamMode(queryParamStyle));
        clientBuilder.multiFormParamMode(toMultiFormParamMode(formParamStyle));
        clientBuilder.register(new DefaultClientHeadersRequestFilter(headers));

        Boolean effectiveTrustAll = trustAll;
        if (effectiveTrustAll == null) {
            effectiveTrustAll = config.getOptionalValue(TLS_TRUST_ALL, Boolean.class)
                    .orElse(false);
        }

        clientBuilder.trustAll(effectiveTrustAll);
        restClients.verifyHost().ifPresent(clientBuilder::verifyHost);

        String effectiveUserAgent = userAgent;
        if (effectiveUserAgent != null) {
            clientBuilder.setUserAgent(effectiveUserAgent);
        } else if (restClients.userAgent().isPresent()) { // if config set and client obtained programmatically
            clientBuilder.setUserAgent(restClients.userAgent().get());
        }

        Boolean effectiveDisableDefaultMapper = disableDefaultMapper;
        if (effectiveDisableDefaultMapper == null) {
            var configOpt = config.getOptionalValue(DEFAULT_MAPPER_DISABLED, Boolean.class);
            if (configOpt.isEmpty()) {
                // need to support the legacy way where the user does .property("microprofile.rest.client.disable.default.mapper", true)
                var defaultMapperDisabledFromProperty = getConfiguration().getProperty(DEFAULT_MAPPER_DISABLED);
                if (defaultMapperDisabledFromProperty instanceof Boolean b) {
                    effectiveDisableDefaultMapper = b;
                } else {
                    effectiveDisableDefaultMapper = false;
                }
            } else {
                effectiveDisableDefaultMapper = configOpt.get();
            }
        }

        if (!effectiveDisableDefaultMapper) {
            exceptionMappers.add(new DefaultMicroprofileRestClientExceptionMapper());
        }

        Integer maxChunkSize = (Integer) getConfiguration().getProperty(QuarkusRestClientProperties.MAX_CHUNK_SIZE);
        if (maxChunkSize != null) {
            clientBuilder.maxChunkSize(maxChunkSize);
        } else if (restClients.maxChunkSize().isPresent()) {
            clientBuilder.maxChunkSize(restClients.maxChunkSize().get().asIntValue());
        } else {
            clientBuilder.maxChunkSize(DEFAULT_MAX_CHUNK_SIZE);
        }

        if (getConfiguration().hasProperty(QuarkusRestClientProperties.HTTP2)) {
            clientBuilder.http2((Boolean) getConfiguration().getProperty(QuarkusRestClientProperties.HTTP2));
        } else if (restClients.http2()) {
            clientBuilder.http2(true);
        }

        clientBuilder.http2MultiplexImplementation(
                Config.get().getConfigMapping(VertxConfiguration.class).useHttp2MultiplexImplementation());

        if (getConfiguration().hasProperty(QuarkusRestClientProperties.HTTP3)) {
            clientBuilder.http3((Boolean) getConfiguration().getProperty(QuarkusRestClientProperties.HTTP3));
        } else if (restClients.http3()) {
            clientBuilder.http3(true);
        }

        if (getConfiguration().hasProperty(QuarkusRestClientProperties.HTTP2_UPGRADE_MAX_CONTENT_LENGTH)) {
            clientBuilder.http2UpgradeMaxContentLength(
                    (int) getConfiguration().getProperty(QuarkusRestClientProperties.HTTP2_UPGRADE_MAX_CONTENT_LENGTH));
        } else if (restClients.http2UpgradeMaxContentLength().isPresent()) {
            clientBuilder.http2UpgradeMaxContentLength(restClients.http2UpgradeMaxContentLength().get().asIntValue());
        }

        if (getConfiguration().hasProperty(QuarkusRestClientProperties.ALPN)) {
            clientBuilder.alpn((Boolean) getConfiguration().getProperty(QuarkusRestClientProperties.ALPN));
        } else if (restClients.alpn().isPresent()) {
            clientBuilder.alpn(restClients.alpn().get());
        }

        Boolean effectiveEnableCompression = enableCompression;
        if (effectiveEnableCompression == null) {
            if (restClients.enableResponseDecompression().isPresent()) {
                effectiveEnableCompression = restClients.enableResponseDecompression().get();
            }
        }
        if (effectiveEnableCompression == null) {
            var maybeGlobalEnableCompression = config.getOptionalValue(ENABLE_COMPRESSION, Boolean.class);
            if (maybeGlobalEnableCompression.isPresent()) {
                effectiveEnableCompression = maybeGlobalEnableCompression.get();
            }
        }
        if (effectiveEnableCompression != null) {
            clientBuilder.enableCompression(effectiveEnableCompression);
        }

        if (domainSocketPath != null) {
            clientBuilder.domainSocket(domainSocketPath);
        }

        if (proxyHost != null) {
            configureProxy(proxyHost, proxyPort, proxyUser, proxyPassword, nonProxyHosts, proxyConnectTimeout, proxyType);
        } else {
            /* Check the named proxy configuration on the rest-client extension level or fallback to global proxy settings */
            final ProxyConfigurationRegistry registry = Arc.container().select(ProxyConfigurationRegistry.class).get();
            registry.get(restClients.proxyConfigurationName())
                    .map(ProxyConfiguration::assertHttpType)
                    .ifPresent(proxyConfig -> {
                        configureProxy(
                                proxyConfig.host(),
                                proxyConfig.port(),
                                proxyConfig.username().orElse(null),
                                proxyConfig.password().orElse(null),
                                proxyConfig.nonProxyHosts().map(nph -> String.join("|", nph)).orElse(null),
                                proxyConfig.proxyConnectTimeout().orElse(null),
                                toVertxProxyType(proxyConfig.type()));
                    });
        }

        if (!clientBuilder.getConfiguration().hasProperty(QuarkusRestClientProperties.MULTIPART_ENCODER_MODE)) {
            PausableHttpPostRequestEncoder.EncoderMode multipartPostEncoderMode = null;
            if (this.multipartPostEncoderMode != null) {
                multipartPostEncoderMode = PausableHttpPostRequestEncoder.EncoderMode
                        .valueOf(this.multipartPostEncoderMode.toUpperCase(Locale.ROOT));
            } else if (restClients.multipartPostEncoderMode().isPresent()) {
                multipartPostEncoderMode = PausableHttpPostRequestEncoder.EncoderMode
                        .valueOf(restClients.multipartPostEncoderMode().get().toUpperCase(Locale.ROOT));
            }
            if (multipartPostEncoderMode != null) {
                clientBuilder.property(QuarkusRestClientProperties.MULTIPART_ENCODER_MODE, multipartPostEncoderMode);
            }
        }

        ClientImpl clientImpl = clientBuilder.build();
        TlsConfig tlsConfig = clientBuilder.getTlsConfig();
        if (tlsConfig != null && tlsConfig.getName().isPresent()) {
            RestClientRecorder.registerReloadableHttpClient(tlsConfig.getName().get(), clientImpl.getVertxHttpClient());
        }
        WebTargetImpl target = (WebTargetImpl) clientImpl.target(uri);
        target.setParamConverterProviders(paramConverterProviders);
        try {
            return target.proxy(aClass);
        } catch (InvalidRestClientDefinitionException e) {
            throw new RestClientDefinitionException(e);
        }
    }

    private void configureProxy(String proxyHost, Integer proxyPort, String proxyUser, String proxyPassword,
            String nonProxyHosts, Duration proxyConnectTimeout, io.vertx.core.net.ProxyType proxyType) {
        if (proxyHost != null) {
            clientBuilder.proxy(proxyHost, proxyPort);
            if (proxyUser != null && proxyPassword != null) {
                clientBuilder.proxyUser(proxyUser);
                clientBuilder.proxyPassword(proxyPassword);
            }

            if (nonProxyHosts != null) {
                clientBuilder.nonProxyHosts(nonProxyHosts);
            }

            if (proxyConnectTimeout != null) {
                clientBuilder.proxyConnectTimeout(proxyConnectTimeout);
            }
            if (proxyType != null) {
                clientBuilder.proxyType(proxyType);
            }
        }
    }

    private MultiQueryParamMode toMultiQueryParamMode(ParamStyle queryParamStyle) {
        if (queryParamStyle == null) {
            return null;
        }
        switch (queryParamStyle) {
            case MULTI_PAIRS:
                return MultiQueryParamMode.MULTI_PAIRS;
            case COMMA_SEPARATED:
                return MultiQueryParamMode.COMMA_SEPARATED;
            case ARRAY_PAIRS:
                return MultiQueryParamMode.ARRAY_PAIRS;
        }
        return null;
    }

    private MultiFormParamMode toMultiFormParamMode(ParamStyle formParamStyle) {
        if (formParamStyle == null) {
            return null;
        }
        return switch (formParamStyle) {
            case MULTI_PAIRS -> MultiFormParamMode.MULTI_PAIRS;
            case COMMA_SEPARATED -> MultiFormParamMode.COMMA_SEPARATED;
            case ARRAY_PAIRS -> MultiFormParamMode.ARRAY_PAIRS;
        };
    }

}
