package io.quarkus.oidc.common.runtime;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.StringTokenizer;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import org.jboss.logging.Logger;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.ClientProxy;
import io.quarkus.credentials.runtime.CredentialsProviderFinder;
import io.quarkus.oidc.common.OidcEndpoint;
import io.quarkus.oidc.common.OidcEndpoint.Type;
import io.quarkus.oidc.common.OidcRequestContextProperties;
import io.quarkus.oidc.common.OidcRequestFilter;
import io.quarkus.oidc.common.OidcRequestFilter.OidcRequestFilterContext;
import io.quarkus.oidc.common.OidcResponseFilter;
import io.quarkus.oidc.common.runtime.OidcTlsSupport.TlsConfigSupport;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig.Credentials;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig.Credentials.Jwt.Source;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig.Credentials.Provider;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig.Credentials.Secret;
import io.quarkus.oidc.common.runtime.config.OidcCommonConfig;
import io.quarkus.proxy.ProxyConfiguration;
import io.quarkus.proxy.ProxyConfigurationRegistry;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.runtime.util.ClassPathUtils;
import io.quarkus.spiffe.client.SpiffeClient;
import io.quarkus.tls.runtime.config.TlsConfigUtils;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import io.smallrye.jwt.build.JwtSignatureBuilder;
import io.smallrye.jwt.util.KeyUtils;
import io.smallrye.jwt.util.ResourceUtils;
import io.smallrye.mutiny.Uni;
import io.vertx.core.MultiMap;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import io.vertx.core.net.ProxyOptions;
import io.vertx.mutiny.core.Vertx;
import io.vertx.mutiny.ext.web.client.HttpRequest;
import io.vertx.mutiny.ext.web.client.HttpResponse;

public class OidcCommonUtils {
    public static final Duration CONNECTION_BACKOFF_DURATION = Duration.ofSeconds(2);
    public static final String LOCATION_RESPONSE_HEADER = String.valueOf(HttpHeaders.LOCATION);
    public static final String COOKIE_REQUEST_HEADER = String.valueOf(HttpHeaders.COOKIE);

    static final byte AMP = '&';
    static final byte EQ = '=';
    static final String HTTP_SCHEME = "http";

    private static final Logger LOG = Logger.getLogger(OidcCommonUtils.class);
    private static final String AUTHORIZATION_HEADER = String.valueOf(HttpHeaders.AUTHORIZATION);
    private static final BlockingTaskRunner<Void> VOID_BLOCKING_TASK_RUNNER = new BlockingTaskRunner<>();

    private OidcCommonUtils() {

    }

    public static MultiMap maskAuthorizationHeader(MultiMap headers) {
        String authorizationHeader = headers.get(AUTHORIZATION_HEADER);
        if (authorizationHeader == null) {
            return headers;
        }

        StringBuilder maskedAuthorization = new StringBuilder();
        int idx = authorizationHeader.indexOf(' ');
        final String scheme = idx > 0 ? authorizationHeader.substring(0, idx) : null;
        // In the Quarkus OIDC to OIDC provider requests, if Authorization header is present,
        // it can only be a non-null scheme, either Basic or Bearer, if set by Quarkus OIDC.
        // In some cases, custom filters might add their own Authorization header to deal with the provider
        // specific authentication requirements for accessing typically public endpoints such as a discovery endpoint
        // and theoretically, they might set Authorization without a scheme - unlikely but we check it just in case.
        if (scheme != null) {
            maskedAuthorization.append(scheme).append(' ');
        }
        maskedAuthorization.append("...");

        MultiMap debugHeaders = MultiMap.caseInsensitiveMultiMap().addAll(headers);
        debugHeaders.set(AUTHORIZATION_HEADER, maskedAuthorization);
        return debugHeaders;
    }

    public static MultiMap maskFormData(MultiMap formParams) {

        MultiMap debugFormParams = MultiMap.caseInsensitiveMultiMap().addAll(formParams);
        if (formParams.contains(OidcConstants.CLIENT_SECRET)) {
            debugFormParams.set(OidcConstants.CLIENT_SECRET, "...");
        }
        if (formParams.contains(OidcConstants.CLIENT_ASSERTION)) {
            debugFormParams.set(OidcConstants.CLIENT_ASSERTION, "...");
        }
        if (formParams.contains(OidcConstants.JWT_BEARER_GRANT_ASSERTION)) {
            debugFormParams.set(OidcConstants.JWT_BEARER_GRANT_ASSERTION, "...");
        }
        if (formParams.contains(OidcConstants.EXCHANGE_GRANT_SUBJECT_TOKEN)) {
            debugFormParams.set(OidcConstants.EXCHANGE_GRANT_SUBJECT_TOKEN, "...");
        }
        if (formParams.contains(OidcConstants.PASSWORD_GRANT_PASSWORD)) {
            debugFormParams.set(OidcConstants.PASSWORD_GRANT_PASSWORD, "...");
        }
        if (formParams.contains(OidcConstants.CODE_FLOW_CODE)) {
            debugFormParams.set(OidcConstants.CODE_FLOW_CODE, "...");
        }
        if (formParams.contains(OidcConstants.PKCE_CODE_VERIFIER)) {
            debugFormParams.set(OidcConstants.PKCE_CODE_VERIFIER, "...");
        }
        if (formParams.contains(OidcConstants.REFRESH_TOKEN_VALUE)) {
            debugFormParams.set(OidcConstants.REFRESH_TOKEN_VALUE, "...");
        }
        return debugFormParams;
    }

    public static JsonObject maskJsonTokens(JsonObject jsonObject) {
        JsonObject maskedJson = jsonObject.copy();
        if (maskedJson.containsKey(OidcConstants.ACCESS_TOKEN_VALUE)) {
            maskedJson.put(OidcConstants.ACCESS_TOKEN_VALUE, "...");
        }
        if (maskedJson.containsKey(OidcConstants.REFRESH_TOKEN_VALUE)) {
            maskedJson.put(OidcConstants.REFRESH_TOKEN_VALUE, "...");
        }
        if (maskedJson.containsKey(OidcConstants.ID_TOKEN_VALUE)) {
            maskedJson.put(OidcConstants.ID_TOKEN_VALUE, "...");
        }
        return maskedJson;
    }

    public static void verifyEndpointUrl(String endpointUrl) {
        try {
            // Verify that endpoint url is a valid URL
            URI.create(endpointUrl).toURL();
        } catch (Throwable ex) {
            throw new ConfigurationException(
                    String.format("'%s' is invalid", endpointUrl), ex);
        }
    }

    public static void verifyCommonConfiguration(OidcClientCommonConfig oidcConfig, boolean clientIdOptional,
            boolean isServerConfig) {
        final String configPrefix = isServerConfig ? "quarkus.oidc." : "quarkus.oidc-client.";
        if (!clientIdOptional && !oidcConfig.clientId().isPresent()) {
            throw new ConfigurationException(
                    String.format("'%sclient-id' property must be configured", configPrefix));
        }

        Credentials creds = oidcConfig.credentials();
        if (creds.secret().isPresent() && creds.clientSecret().value().isPresent()) {
            throw new ConfigurationException(
                    String.format(
                            "'%1$scredentials.secret' and '%1$scredentials.client-secret' properties are mutually exclusive",
                            configPrefix));
        }
        boolean clientSecretConfigured = creds.secret().isPresent()
                || creds.clientSecret().value().isPresent()
                || creds.clientSecret().provider().key().isPresent();
        boolean jwtSecretConfigured = creds.jwt().secret().isPresent()
                || creds.jwt().secretProvider().key().isPresent();

        if (clientSecretConfigured && jwtSecretConfigured) {
            throw new ConfigurationException(
                    String.format(
                            "Only one of client secret or JWT secret authentication methods can be configured,"
                                    + " but '%1$scredentials' has both a client secret and a JWT secret property set",
                            configPrefix));
        }
        int jwtKeyPropsCount = (creds.jwt().key().isPresent() ? 1 : 0)
                + (creds.jwt().keyFile().isPresent() ? 1 : 0)
                + (creds.jwt().keyStoreFile().isPresent() ? 1 : 0);
        if (jwtKeyPropsCount > 1) {
            throw new ConfigurationException(
                    String.format(
                            "Only one of '%1$scredentials.jwt.key', '%1$scredentials.jwt.key-file'"
                                    + " or '%1$scredentials.jwt.key-store-file' can be configured",
                            configPrefix));
        }
        boolean jwtKeyConfigured = jwtKeyPropsCount == 1;
        boolean jwtBearerOrSpiffe = creds.jwt().source() == Source.BEARER
                || creds.jwt().source() == Source.SPIFFE_JWT;
        // OIDC client can send the JWT bearer or SPIFFE JWT-SVID token as a JWT bearer grant assertion instead of
        // using it as a client assertion, in which case the client can still be authenticated with a client secret
        boolean jwtBearerGrantAssertion = !isServerConfig && jwtBearerOrSpiffe && creds.jwt().assertion();

        if (jwtSecretConfigured && jwtKeyConfigured) {
            throw new ConfigurationException(
                    String.format(
                            "Only one of JWT secret or JWT private key authentication methods can be configured,"
                                    + " but '%1$scredentials.jwt' has both a JWT secret and a JWT key property set",
                            configPrefix));
        }
        if (clientSecretConfigured && jwtKeyConfigured) {
            throw new ConfigurationException(
                    String.format(
                            "Only one of client secret or JWT private key authentication methods can be configured,"
                                    + " but '%1$scredentials' has both a client secret and a JWT key property set",
                            configPrefix));
        }
        if (clientSecretConfigured && jwtBearerOrSpiffe && !jwtBearerGrantAssertion) {
            throw new ConfigurationException(
                    String.format(
                            "Only one of client secret or JWT bearer/SPIFFE authentication methods can be configured,"
                                    + " but '%1$scredentials' has both a client secret and '%1$scredentials.jwt.source=%2$s' set",
                            configPrefix, creds.jwt().source().toString().toLowerCase()));
        }
        if (jwtKeyConfigured && jwtBearerOrSpiffe) {
            throw new ConfigurationException(
                    String.format(
                            "Only one of JWT private key or JWT bearer/SPIFFE authentication methods can be configured,"
                                    + " but '%1$scredentials' has both a JWT key property and '%1$scredentials.jwt.source=%2$s' set",
                            configPrefix, creds.jwt().source().toString().toLowerCase()));
        }
        if (jwtSecretConfigured && jwtBearerOrSpiffe) {
            throw new ConfigurationException(
                    String.format(
                            "Only one of JWT secret or JWT bearer/SPIFFE authentication methods can be configured,"
                                    + " but '%1$scredentials' has both a JWT secret and '%1$scredentials.jwt.source=%2$s' set",
                            configPrefix, creds.jwt().source().toString().toLowerCase()));
        }

        Credentials.Jwt jwt = creds.jwt();
        if (jwt.source() == Source.BEARER) {
            if (isServerConfig && jwt.tokenPath().isEmpty()) {
                throw new ConfigurationException(
                        String.format("'%scredentials.jwt.token-path' must be set when the JWT source is 'bearer'",
                                configPrefix));
            }
        } else if (jwt.source() == Source.SPIFFE_JWT) {
            if (jwt.tokenPath().isEmpty() && Arc.container().select(SpiffeClient.class).isUnsatisfied()) {
                throw new ConfigurationException(String.format(
                        "'%1$scredentials.jwt.source' is set to 'spiffe-jwt', but no SPIFFE JWT-SVID provider is available."
                                + " Either set '%1$scredentials.jwt.token-path' to a file containing the JWT-SVID,"
                                + " or add the 'quarkus-spiffe-client' extension to fetch JWT-SVIDs"
                                + " from the SPIFFE Workload API",
                        configPrefix));
            }
        } else if (jwt.source() == Source.CLIENT && jwt.tokenPath().isPresent()) {
            throw new ConfigurationException(String.format(
                    "'%scredentials.jwt.token-path' can only be set when the JWT source is 'bearer' or 'spiffe-jwt'",
                    configPrefix));
        }
    }

    public static boolean isJwtPrivateKeyConfigured(Credentials.Jwt jwt) {
        return jwt.key().isPresent() || jwt.keyFile().isPresent() || jwt.keyStoreFile().isPresent();
    }

    public static boolean isJwtPublicKeyConfigured(Credentials.Jwt jwt) {
        return jwt.publicKey().isPresent() || jwt.publicKeyFile().isPresent();
    }

    public static String prependSlash(String path) {
        return !path.startsWith("/") ? "/" + path : path;
    }

    public static Buffer encodeForm(MultiMap form) {
        return encodeForm(form, Buffer.buffer());
    }

    public static Buffer encodeForm(MultiMap form, Buffer buffer) {
        for (Map.Entry<String, String> entry : form) {
            if (buffer.length() != 0) {
                buffer.appendByte(AMP);
            }
            buffer.appendString(entry.getKey());
            buffer.appendByte(EQ);
            buffer.appendString(urlEncode(entry.getValue()));
        }
        return buffer;
    }

    public static String urlEncode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    public static void setHttpClientOptions(OidcCommonConfig oidcConfig, HttpClientOptions options,
            PoolOptions poolOptions,
            TlsConfigSupport tlsSupport, ProxyConfigurationRegistry proxyConfigurationRegistry) {

        configureProxy(oidcConfig.proxy(), options, proxyConfigurationRegistry);

        OptionalInt maxPoolSize = oidcConfig.maxPoolSize();
        if (maxPoolSize.isPresent()) {
            poolOptions.setHttp1MaxSize(maxPoolSize.getAsInt());
        }

        options.setConnectTimeout((int) oidcConfig.connectionTimeout().toMillis());

        if (tlsSupport.useTlsRegistry()) {
            TlsConfigUtils.configure(options, tlsSupport.getTlsConfig());
            return;
        }

        if (tlsSupport.isGlobalTrustAll()) {
            options.setTrustAll(true);
            options.setVerifyHost(false);
        }
    }

    public static String getKeyStoreType(Optional<String> fileType, Path storePath) {
        if (fileType.isPresent()) {
            return fileType.get().toUpperCase();
        }
        return inferKeyStoreTypeFromFileExtension(storePath.toString());
    }

    private static String inferKeyStoreTypeFromFileExtension(String pathName) {
        if (pathName.endsWith(".p12") || pathName.endsWith(".pkcs12") || pathName.endsWith(".pfx")) {
            return "PKCS12";
        } else {
            // assume jks
            return "JKS";
        }
    }

    public static String getAuthServerUrl(OidcCommonConfig oidcConfig) {
        return removeLastPathSeparator(oidcConfig.authServerUrl().get());
    }

    private static String removeAudienceTrailingSlash(Credentials.Jwt jwtConfig, String value) {
        return !jwtConfig.keepAudienceTrailingSlash() ? removeLastPathSeparator(value) : value;
    }

    private static String removeLastPathSeparator(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public static String getOidcEndpointUrl(String authServerUrl, Optional<String> endpointPath) {
        if (endpointPath != null && endpointPath.isPresent()) {
            return isAbsoluteUrl(endpointPath) ? endpointPath.get() : authServerUrl + prependSlash(endpointPath.get());
        } else {
            return null;
        }
    }

    public static boolean isAbsoluteUrl(Optional<String> endpointUrl) {
        return endpointUrl.isPresent() && endpointUrl.get().startsWith(HTTP_SCHEME);
    }

    private static long getConnectionDelay(OidcCommonConfig oidcConfig) {
        return oidcConfig.connectionDelay().isPresent()
                ? oidcConfig.connectionDelay().get().getSeconds()
                : 0;
    }

    public static long getConnectionDelayInMillis(OidcCommonConfig oidcConfig) {
        final long connectionDelayInSecs = getConnectionDelay(oidcConfig);
        final long connectionRetryCount = connectionDelayInSecs > 1 ? connectionDelayInSecs / 2 : 1;
        if (connectionRetryCount > 1) {
            LOG.infof("Connecting to OpenId Connect Provider for up to %d times every 2 seconds", connectionRetryCount);
        }
        return connectionDelayInSecs * 1000;
    }

    /**
     * Applies the named proxy configuration, if any, to the client options: the proxy itself and the hosts excluded
     * from proxying.
     */
    public static void configureProxy(OidcCommonConfig.Proxy oidcProxyConfig, HttpClientOptions options,
            ProxyConfigurationRegistry proxyConfigurationRegistry) {
        Optional<ProxyConfiguration> proxyConfig = resolveProxyConfiguration(oidcProxyConfig, proxyConfigurationRegistry);
        if (proxyConfig.isPresent()) {
            options.setProxyOptions(toProxyOptions(proxyConfig.get()));
            if (proxyConfig.get().nonProxyHosts().isPresent()) {
                options.setNonProxyHosts(new ArrayList<>(proxyConfig.get().nonProxyHosts().get()));
            }
        }
    }

    /**
     * Resolves the proxy configuration referenced by name. An absent name and the special {@code none} name mean that
     * no proxy is used; an unknown name is a configuration error.
     */
    private static Optional<ProxyConfiguration> resolveProxyConfiguration(OidcCommonConfig.Proxy oidcProxyConfig,
            ProxyConfigurationRegistry proxyConfigurationRegistry) {
        if (oidcProxyConfig.proxyConfigurationName().isEmpty()) {
            return Optional.empty();
        }
        String proxyConfigurationName = oidcProxyConfig.proxyConfigurationName().get();
        if (ProxyConfigurationRegistry.NONE.equals(proxyConfigurationName)) {
            return Optional.empty();
        }
        Optional<ProxyConfiguration> maybeProxyConfig;
        try {
            maybeProxyConfig = proxyConfigurationRegistry.get(Optional.of(proxyConfigurationName));
        } catch (IllegalStateException e) {
            throw new ConfigurationException(
                    "Cannot find the Proxy registry configuration '%s'".formatted(proxyConfigurationName), e);
        }
        if (maybeProxyConfig.isEmpty()) {
            throw new ConfigurationException(
                    "Cannot find the Proxy registry configuration '%s'".formatted(proxyConfigurationName));
        }
        return Optional.of(maybeProxyConfig.get().assertHttpType());
    }

    private static ProxyOptions toProxyOptions(ProxyConfiguration proxyRegistryConfig) {
        final String hostProperty = proxyRegistryConfig.host();
        final int portProperty = proxyRegistryConfig.port();
        final Optional<String> usernameProperty = proxyRegistryConfig.username();
        final Optional<String> passwordProperty = proxyRegistryConfig.password();
        final Optional<Duration> proxyConnectTimeoutProperty = proxyRegistryConfig.proxyConnectTimeout();

        JsonObject jsonOptions = new JsonObject();
        // Vert.x Client currently does not expect a host having a scheme but keycloak-authorization expects scheme and host.
        // Having a dedicated scheme property is probably better, but since it is property is not taken into account in Vertx Client
        // it does not really make sense as it can send a misleading message that users can choose between `http` and `https`.
        String host = URI.create(hostProperty).getHost();
        if (host == null) {
            host = hostProperty;
        }
        jsonOptions.put("host", host);
        jsonOptions.put("port", portProperty);
        if (usernameProperty.isPresent()) {
            jsonOptions.put("username", usernameProperty.get());
        }
        if (passwordProperty.isPresent()) {
            jsonOptions.put("password", passwordProperty.get());
        }
        if (proxyConnectTimeoutProperty.isPresent()) {
            jsonOptions.put("connectTimeout", proxyConnectTimeoutProperty.get());
        }
        return new ProxyOptions(jsonOptions);
    }

    public static String formatConnectionErrorMessage(String authServerUrlString) {
        return String.format("OIDC server is not available at the '%s' URL. "
                + "Please make sure it is correct. Note it has to end with a realm value if you work with Keycloak, for example:"
                + " 'https://localhost:8180/auth/realms/quarkus'", authServerUrlString);
    }

    public static boolean isClientSecretBasicAuthRequired(Credentials creds) {
        return creds.secret().isPresent() ||
                ((creds.clientSecret().value().isPresent() || creds.clientSecret().provider().key().isPresent())
                        && isClientSecretBasicMethod(clientSecretMethod(creds)));
    }

    private static boolean isClientSecretBasicMethod(Secret.Method method) {
        return method == Secret.Method.BASIC || method == Secret.Method.BASIC_URL_ENCODED;
    }

    public static boolean isClientJwtAuthRequired(Credentials creds) {
        return creds.jwt().secret().isPresent()
                || creds.jwt().secretProvider().key().isPresent()
                || creds.jwt().key().isPresent()
                || creds.jwt().keyFile().isPresent()
                || creds.jwt().keyStoreFile().isPresent();
    }

    public static boolean isClientSecretPostAuthRequired(Credentials creds) {
        return (creds.clientSecret().value().isPresent() || creds.clientSecret().provider().key().isPresent())
                && clientSecretMethod(creds) == Secret.Method.POST;
    }

    public static boolean isClientSecretPostJwtAuthRequired(Credentials creds) {
        return clientSecretMethod(creds) == Secret.Method.POST_JWT;
    }

    public static void validateCredentialsForAllEndpoints(Credentials creds, boolean isServerConfig) {
        if (!creds.forAllEndpoints()) {
            return;
        }
        if (isClientSecretBasicAuthRequired(creds)) {
            return;
        }
        if (creds.jwt().source() == Source.BEARER && creds.jwt().tokenPath().isPresent()) {
            if (!isServerConfig && creds.jwt().assertion()) {
                // OIDC client sends the JWT bearer token as a JWT bearer grant assertion, not as a client credential
                throw new ConfigurationException(
                        "Client credentials cannot be sent to all OIDC endpoints because the JWT bearer token is used"
                                + " as the JWT bearer grant assertion, not as a client credential. Either configure"
                                + " the client secret with the 'client_secret_basic' method or use OidcRequestFilter"
                                + " to authenticate the requests");
            }
            return;
        }
        throw new ConfigurationException(
                "Client credentials cannot be sent to all OIDC endpoints because only "
                        + "'client_secret_basic' or JWT bearer ('jwt.source=bearer') authentication methods are supported");
    }

    public static boolean isJwtAssertion(Credentials creds) {
        return creds.jwt().assertion();
    }

    public static Uni<String> clientSecret(Credentials creds) {
        if (creds.secret().isPresent()) {
            return Uni.createFrom().item(creds.secret().get());
        }
        if (creds.clientSecret().value().isPresent()) {
            return Uni.createFrom().item(creds.clientSecret().value().get());
        }
        return fromCredentialsProvider(creds.clientSecret().provider());
    }

    public static Uni<String> jwtSecret(Credentials creds) {
        if (creds.jwt().secret().isPresent()) {
            return Uni.createFrom().item(creds.jwt().secret().get());
        }
        return fromCredentialsProvider(creds.jwt().secretProvider());
    }

    public static SecretKey generateSecretKey() throws Exception {
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(256);
        return keyGenerator.generateKey();
    }

    public static Secret.Method clientSecretMethod(Credentials creds) {
        return creds.clientSecret().method().orElseGet(() -> Secret.Method.BASIC);
    }

    private static Uni<String> fromCredentialsProvider(Provider provider) {
        if (provider.key().isEmpty()) {
            return Uni.createFrom().nullItem();
        }
        return CredentialsProviderFinder
                .find(provider.name().orElse(null))
                .getCredentialsAsync(provider.keyringName().orElse(null))
                .onItem().ifNotNull().transform(credentials -> credentials.get(provider.key().get()));
    }

    public static Uni<Key> clientJwtKey(Credentials creds) {
        if (creds.jwt().secret().isPresent() || creds.jwt().secretProvider().key().isPresent()) {
            return jwtSecret(creds).onItem().ifNotNull().transform(KeyUtils::createSecretKeyFromSecret);
        } else {
            Key key = null;
            try {
                if (creds.jwt().key().isPresent()) {
                    key = KeyUtils.tryAsPemSigningPrivateKey(creds.jwt().key().get(),
                            getSignatureAlgorithm(creds, SignatureAlgorithm.RS256));
                } else if (creds.jwt().keyFile().isPresent()) {
                    key = KeyUtils.readSigningKey(creds.jwt().keyFile().get(), creds.jwt().keyId().orElse(null),
                            getSignatureAlgorithm(creds, SignatureAlgorithm.RS256));
                } else if (creds.jwt().keyStoreFile().isPresent()) {
                    var keyStoreFile = creds.jwt().keyStoreFile().get();
                    KeyStore ks = KeyStore.getInstance(inferKeyStoreTypeFromFileExtension(keyStoreFile));
                    InputStream is = ResourceUtils.getResourceStream(keyStoreFile);

                    if (creds.jwt().keyStorePassword().isPresent()) {
                        ks.load(is, creds.jwt().keyStorePassword().get().toCharArray());
                    } else {
                        ks.load(is, null);
                    }

                    if (creds.jwt().keyPassword().isPresent()) {
                        key = ks.getKey(creds.jwt().keyId().get(), creds.jwt().keyPassword().get().toCharArray());
                    } else {
                        throw new ConfigurationException(
                                "When using a key store, the `quarkus.oidc-client.credentials.jwt.key-password` property must be set");
                    }
                }
            } catch (Exception ex) {
                throw new ConfigurationException("Key can not be loaded", ex);
            }
            if (key == null) {
                throw new ConfigurationException("Key is null");
            }
            return Uni.createFrom().item(key);
        }
    }

    public static String signJwtWithKey(OidcClientCommonConfig oidcConfig, String tokenRequestUri, Key key) {
        // 'jti' and 'iat' claims are created by default, 'iat' - is set to the current time
        JwtSignatureBuilder jwtSignatureBuilder = Jwt
                .claims(additionalClaims(oidcConfig.credentials().jwt().claims()))
                .issuer(oidcConfig.credentials().jwt().issuer().orElse(oidcConfig.clientId().get()))
                .subject(oidcConfig.credentials().jwt().subject().orElse(oidcConfig.clientId().get()))
                .audience(oidcConfig.credentials().jwt().audience().isPresent()
                        ? removeAudienceTrailingSlash(oidcConfig.credentials().jwt(),
                                oidcConfig.credentials().jwt().audience().get())
                        : tokenRequestUri)
                .expiresIn(oidcConfig.credentials().jwt().lifespan()).jws();
        if (oidcConfig.credentials().jwt().tokenKeyId().isPresent()) {
            jwtSignatureBuilder.keyId(oidcConfig.credentials().jwt().tokenKeyId().get());
        }
        SignatureAlgorithm signatureAlgorithm = getSignatureAlgorithm(oidcConfig.credentials(), null);
        if (signatureAlgorithm != null) {
            jwtSignatureBuilder.algorithm(signatureAlgorithm);
        }

        if (key instanceof SecretKey) {
            return jwtSignatureBuilder.sign((SecretKey) key);
        } else {
            return jwtSignatureBuilder.sign((PrivateKey) key);
        }
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Map<String, Object> additionalClaims(Map<String, String> claims) {
        return (Map) claims;
    }

    private static SignatureAlgorithm getSignatureAlgorithm(Credentials credentials, SignatureAlgorithm defaultAlgorithm) {
        if (credentials.jwt().signatureAlgorithm().isPresent()) {
            try {
                return SignatureAlgorithm.fromAlgorithm(credentials.jwt().signatureAlgorithm().get());
            } catch (Exception ex) {
                throw new ConfigurationException("Unsupported signature algorithm");
            }
        } else {
            return defaultAlgorithm;
        }
    }

    public static void verifyConfigurationId(String defaultId, String configKey, Optional<String> configId) {
        if (configKey.equals(defaultId)) {
            throw new ConfigurationException("configuration id '" + configKey + "' duplicates the default configuration id");
        }
        if (configId.isPresent() && !configKey.equals(configId.get())) {
            throw new ConfigurationException("Configuration has 2 different id values: '"
                    + configKey + "' and '" + configId.get() + "'");
        }

    }

    public static String initClientSecretBasicAuth(OidcClientCommonConfig oidcConfig, String clientSecret) {
        if (clientSecret != null && isClientSecretBasicAuthRequired(oidcConfig.credentials())) {
            return clientSecretBasicAuth(oidcConfig.credentials(), oidcConfig.clientId().get(), clientSecret);
        }
        return null;
    }

    static String clientSecretBasicAuth(Credentials creds, String clientId, String clientSecret) {
        return clientSecretMethod(creds) == Secret.Method.BASIC_URL_ENCODED
                ? basicSchemeUrlEncodedValue(clientId, clientSecret)
                : basicSchemeValue(clientId, clientSecret);
    }

    /**
     * The `Authorization` header value for the `basic-url-encoded` client secret method. The client id and secret are
     * encoded with the `application/x-www-form-urlencoded` algorithm first, as RFC 6749, section 2.3.1 requires.
     */
    public static String basicSchemeUrlEncodedValue(String clientId, String clientSecret) {
        return basicSchemeValue(urlEncode(clientId), urlEncode(clientSecret));
    }

    public static String basicSchemeValue(String name, String secret) {
        return OidcConstants.BASIC_SCHEME + " "
                + Base64.getEncoder().encodeToString((name + ":" + secret).getBytes(StandardCharsets.UTF_8));

    }

    public static Uni<Key> initClientJwtKey(OidcClientCommonConfig oidcConfig) {
        if (isClientJwtAuthRequired(oidcConfig.credentials())) {
            return clientJwtKey(oidcConfig.credentials());
        }
        return Uni.createFrom().nullItem();
    }

    public static Predicate<? super Throwable> oidcEndpointNotAvailable() {
        return t -> (t instanceof SocketException
                || (t instanceof OidcEndpointAccessException && ((OidcEndpointAccessException) t).getErrorStatus() == 404));
    }

    public static Predicate<? super Throwable> validOidcClientRedirect(String originalUri) {
        return t -> (t instanceof OidcClientRedirectException
                && isValidOidcClientRedirectRequest((OidcClientRedirectException) t, originalUri));
    }

    private static boolean isValidOidcClientRedirectRequest(OidcClientRedirectException ex,
            String originalUrl) {
        if (!originalUrl.equals(ex.getLocation())) {
            LOG.warnf("Redirect is only allowed to %s but redirect to %s is requested",
                    originalUrl, ex.getLocation());
            return false;
        }
        if (ex.getCookies().isEmpty()) {
            LOG.warnf("Redirect is requested to %s but no cookies are set", originalUrl);
            return false;
        }
        LOG.debugf("Single redirect to %s with cookies is approved", originalUrl);
        return true;
    }

    public static Uni<JsonObject> discoverMetadata(OidcWebClient client,
            Map<OidcEndpoint.Type, List<OidcRequestFilter>> requestFilters,
            OidcRequestContextProperties contextProperties, Map<OidcEndpoint.Type, List<OidcResponseFilter>> responseFilters,
            String discoveryUrl,
            long connectionDelayInMillisecs, Vertx vertx, boolean blockingDnsLookup) {

        final OidcRequestContextProperties requestProps = requestFilters.isEmpty() ? null
                : getDiscoveryRequestProps(contextProperties, discoveryUrl);

        return doDiscoverMetadata(client, requestFilters, contextProperties, responseFilters, discoveryUrl,
                connectionDelayInMillisecs, vertx, blockingDnsLookup, List.of())
                .onFailure(validOidcClientRedirect(discoveryUrl))
                .recoverWithUni(
                        new Function<Throwable, Uni<? extends JsonObject>>() {
                            @Override
                            public Uni<JsonObject> apply(Throwable t) {
                                OidcClientRedirectException ex = (OidcClientRedirectException) t;
                                return doDiscoverMetadata(client, requestFilters, requestProps, responseFilters,
                                        discoveryUrl, connectionDelayInMillisecs, vertx, blockingDnsLookup, ex.getCookies());
                            }
                        })
                .onFailure().transform(t -> {
                    LOG.warn("OIDC Server is not available:", t.getCause() != null ? t.getCause() : t);
                    // don't wrap it to avoid information leak
                    return new RuntimeException("OIDC Server is not available");
                });

    }

    public static Uni<JsonObject> doDiscoverMetadata(OidcWebClient client,
            Map<OidcEndpoint.Type, List<OidcRequestFilter>> requestFilters,
            OidcRequestContextProperties requestProps, Map<OidcEndpoint.Type, List<OidcResponseFilter>> responseFilters,
            String discoveryUrl,
            long connectionDelayInMillisecs, Vertx vertx, boolean blockingDnsLookup,
            List<String> cookies) {
        HttpRequest<Buffer> request = client.getAbs(discoveryUrl);
        if (!cookies.isEmpty()) {
            request.putHeader(COOKIE_REQUEST_HEADER, cookies);
        }
        return applyRequestFilters(requestFilters, OidcEndpoint.Type.DISCOVERY, request, requestProps, null)
                .chain(() -> sendRequest(vertx, request, blockingDnsLookup))
                .flatMap(resp -> filterHttpResponse(requestProps, resp, responseFilters, Type.DISCOVERY)
                        .map(buffer -> {
                            if (resp.statusCode() == 200) {
                                JsonObject discoveredJson = buffer.toJsonObject();
                                LOG.debugf("Discovered OIDC metadata: %s", discoveredJson);
                                return discoveredJson;
                            } else if (resp.statusCode() == 302) {
                                throw createOidcClientRedirectException(resp);
                            } else {
                                String errorMessage = buffer != null ? buffer.toString() : null;
                                if (errorMessage != null && !errorMessage.isEmpty()) {
                                    LOG.warnf("Discovery request %s has failed, status code: %d, error message: %s",
                                            discoveryUrl,
                                            resp.statusCode(), errorMessage);
                                } else {
                                    LOG.warnf("Discovery request %s has failed, status code: %d", discoveryUrl,
                                            resp.statusCode());
                                }
                                throw new OidcEndpointAccessException(resp.statusCode());
                            }
                        }))
                .onFailure(oidcEndpointNotAvailable())
                .retry()
                .withBackOff(CONNECTION_BACKOFF_DURATION, CONNECTION_BACKOFF_DURATION)
                .expireIn(connectionDelayInMillisecs);
    }

    public static OidcClientRedirectException createOidcClientRedirectException(HttpResponse<Buffer> resp) {
        LOG.debug("OIDC client redirect is requested");
        return new OidcClientRedirectException(resp.getHeader(LOCATION_RESPONSE_HEADER), resp.cookies());
    }

    private static OidcRequestContextProperties getDiscoveryRequestProps(
            OidcRequestContextProperties contextProperties, String discoveryUrl) {
        Map<String, Object> newProperties = contextProperties == null ? new HashMap<>()
                : new HashMap<>(contextProperties.getAll());
        newProperties.put(OidcRequestContextProperties.DISCOVERY_ENDPOINT, discoveryUrl);
        return new OidcRequestContextProperties(newProperties);
    }

    public static Uni<Buffer> filterHttpResponse(OidcRequestContextProperties requestProps,
            HttpResponse<Buffer> resp, Map<Type, List<OidcResponseFilter>> responseFilters, OidcEndpoint.Type type) {
        Buffer responseBody = resp.body();
        if (!responseFilters.isEmpty()) {
            var matchingResponseFilters = getMatchingOidcResponseFilters(responseFilters, type);
            if (!matchingResponseFilters.isEmpty()) {
                var context = new OidcResponseFilter.OidcResponseFilterContext(requestProps, resp.statusCode(), resp.headers(),
                        responseBody);
                return applyResponseFilters(matchingResponseFilters, 0, context)
                        .replaceWith(() -> getResponseBuffer(requestProps, responseBody));
            }
        }
        return Uni.createFrom().item(responseBody);
    }

    private static Uni<Void> applyResponseFilters(List<OidcResponseFilter> responseFilters, int index,
            OidcResponseFilter.OidcResponseFilterContext context) {
        if (responseFilters.size() == index) {
            return Uni.createFrom().voidItem();
        }

        return responseFilters.get(index).filter(context)
                .chain(() -> applyResponseFilters(responseFilters, index + 1, context));
    }

    public static Buffer getRequestBuffer(OidcRequestContextProperties requestProps, Buffer buffer) {
        if (requestProps == null) {
            return buffer;
        }
        Buffer updatedRequestBody = requestProps.get(OidcRequestContextProperties.REQUEST_BODY);
        return updatedRequestBody == null ? buffer : updatedRequestBody;
    }

    public static Buffer getResponseBuffer(OidcRequestContextProperties requestProps, Buffer buffer) {
        if (requestProps == null) {
            return buffer;
        }
        Buffer updatedResponseBody = requestProps.get(OidcRequestContextProperties.RESPONSE_BODY);
        return updatedResponseBody == null ? buffer : updatedResponseBody;
    }

    public static String getDiscoveryUri(String authServerUrl, String discoveryPath) {
        return authServerUrl + (discoveryPath != null ? prependSlash(discoveryPath) : OidcConstants.WELL_KNOWN_CONFIGURATION);
    }

    private static byte[] getFileContent(Path path) throws IOException {
        byte[] data;
        final InputStream resource = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(ClassPathUtils.toResourceName(path));
        if (resource != null) {
            try (InputStream is = resource) {
                data = doRead(is);
            }
        } else {
            try (InputStream is = Files.newInputStream(path)) {
                data = doRead(is);
            }
        }
        return data;
    }

    private static byte[] doRead(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int r;
        while ((r = is.read(buf)) > 0) {
            out.write(buf, 0, r);
        }
        return out.toByteArray();
    }

    public static Map<OidcEndpoint.Type, List<OidcRequestFilter>> getOidcRequestFilters(Predicate<Class<?>> appliesTo) {
        return getOidcFilters(OidcRequestFilter.class, appliesTo);
    }

    public static Map<OidcEndpoint.Type, List<OidcResponseFilter>> getOidcResponseFilters(Predicate<Class<?>> appliesTo) {
        return getOidcFilters(OidcResponseFilter.class, appliesTo);
    }

    public static Map<OidcEndpoint.Type, List<OidcRequestFilter>> getOidcRequestFilters() {
        return getOidcFilters(OidcRequestFilter.class, null);
    }

    public static Map<OidcEndpoint.Type, List<OidcResponseFilter>> getOidcResponseFilters() {
        return getOidcFilters(OidcResponseFilter.class, null);
    }

    private static <T> Map<OidcEndpoint.Type, List<T>> getOidcFilters(Class<T> filterClass, Predicate<Class<?>> appliesTo) {
        ArcContainer container = Arc.container();
        if (container != null) {
            Map<OidcEndpoint.Type, List<T>> map = new EnumMap<>(OidcEndpoint.Type.class);
            for (T filter : container.listAll(filterClass).stream().map(handle -> handle.get())
                    .collect(Collectors.toList())) {
                var actualBeanClass = ClientProxy.unwrap(filter).getClass();
                if (appliesTo == null || appliesTo.test(actualBeanClass)) {
                    OidcEndpoint endpoint = actualBeanClass.getAnnotation(OidcEndpoint.class);
                    if (endpoint != null) {
                        for (OidcEndpoint.Type type : endpoint.value()) {
                            map.computeIfAbsent(type, k -> new ArrayList<T>()).add(filter);
                        }
                    } else {
                        map.computeIfAbsent(OidcEndpoint.Type.ALL, k -> new ArrayList<T>()).add(filter);
                    }
                }
            }
            return map;
        }
        return Map.of();
    }

    public static Uni<HttpRequest<Buffer>> filterHttpRequest(OidcRequestContextProperties requestProps,
            HttpRequest<Buffer> request, Buffer body,
            Map<OidcEndpoint.Type, List<OidcRequestFilter>> requestFilters,
            OidcEndpoint.Type type) {
        return applyRequestFilters(requestFilters, type, request, requestProps, body).replaceWith(request);
    }

    private static Uni<Void> applyRequestFilters(Map<Type, List<OidcRequestFilter>> requestFilters,
            Type type, HttpRequest<Buffer> request, OidcRequestContextProperties requestProps, Buffer body) {
        if (!requestFilters.isEmpty()) {
            var context = new OidcRequestFilterContext(request, body, requestProps);
            var matchingRequestFilters = getMatchingOidcRequestFilters(requestFilters, type);
            if (!matchingRequestFilters.isEmpty()) {
                return applyRequestFilters(matchingRequestFilters, 0, context);
            }
        }
        return Uni.createFrom().voidItem();
    }

    private static Uni<Void> applyRequestFilters(List<OidcRequestFilter> requestFilters, int index,
            OidcRequestFilterContext context) {
        if (requestFilters.size() == index) {
            return Uni.createFrom().voidItem();
        }

        return requestFilters.get(index).filter(context)
                .chain(() -> applyRequestFilters(requestFilters, index + 1, context));
    }

    public static List<OidcRequestFilter> getMatchingOidcRequestFilters(Map<OidcEndpoint.Type, List<OidcRequestFilter>> filters,
            OidcEndpoint.Type type) {
        return getMatchingOidcFilters(filters, type);
    }

    public static List<OidcResponseFilter> getMatchingOidcResponseFilters(
            Map<OidcEndpoint.Type, List<OidcResponseFilter>> filters,
            OidcEndpoint.Type type) {
        return getMatchingOidcFilters(filters, type);
    }

    private static <T> List<T> getMatchingOidcFilters(Map<OidcEndpoint.Type, List<T>> filters,
            OidcEndpoint.Type type) {
        List<T> typeSpecific = filters.get(type);
        List<T> all = filters.get(OidcEndpoint.Type.ALL);
        if (typeSpecific == null && all == null) {
            return List.of();
        }
        if (typeSpecific != null && all == null) {
            return typeSpecific;
        } else if (typeSpecific == null && all != null) {
            return all;
        } else {
            List<T> combined = new ArrayList<>(typeSpecific.size() + all.size());
            combined.addAll(typeSpecific);
            combined.addAll(all);
            return combined;
        }
    }

    public static Uni<HttpResponse<Buffer>> sendRequest(io.vertx.core.Vertx vertx, HttpRequest<Buffer> request,
            boolean blockingDnsLookup) {
        if (blockingDnsLookup) {
            return sendRequest(new Vertx(vertx), request, true);
        } else {
            return request.send();
        }
    }

    public static Uni<HttpResponse<Buffer>> sendRequest(Vertx vertx, HttpRequest<Buffer> request, boolean blockingDnsLookup) {
        if (blockingDnsLookup) {
            return vertx.executeBlocking(new Callable<Void>() {
                @Override
                public Void call() {
                    try {
                        // cache DNS lookup
                        InetAddress.getByName(request.host());
                    } catch (UnknownHostException e) {
                        throw new RuntimeException(e);
                    }
                    return null;
                }
            }, false).flatMap(new Function<Void, Uni<? extends HttpResponse<Buffer>>>() {
                @Override
                public Uni<? extends HttpResponse<Buffer>> apply(Void unused) {
                    return request.send();
                }
            });
        } else {
            return request.send();
        }
    }

    public static JsonObject decodeJwtContent(String jwt) {
        String encodedContent = getJwtContentPart(jwt);
        if (encodedContent == null) {
            return null;
        }
        return decodeAsJsonObject(encodedContent);
    }

    public static String getJwtContentPart(String jwt) {
        StringTokenizer tokens = new StringTokenizer(jwt, ".");
        if (!tokens.hasMoreTokens()) {
            // An empty or delimiter-only token has no parts at all.
            return null;
        }
        // part 1: skip the token headers
        tokens.nextToken();
        if (!tokens.hasMoreTokens()) {
            return null;
        }
        // part 2: token content
        String encodedContent = tokens.nextToken();

        // let's check only 1 more signature part is available
        if (tokens.countTokens() != 1) {
            return null;
        }
        return encodedContent;
    }

    public static String base64UrlDecode(String encodedContent) {
        return new String(Base64.getUrlDecoder().decode(encodedContent), StandardCharsets.UTF_8);
    }

    public static String base64UrlEncode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static JsonObject decodeAsJsonObject(String encodedContent) {
        String json = null;
        try {
            json = base64UrlDecode(encodedContent);
        } catch (IllegalArgumentException ex) {
            LOG.debugf("Invalid Base64URL content: %s", encodedContent);
            return null;
        }

        try {
            return new JsonObject(json);
        } catch (DecodeException ex) {
            LOG.debugf("Invalid JSON content: %s", json);
            return null;
        }
    }

    public static Uni<Void> runBlocking(Runnable runnable) {
        return VOID_BLOCKING_TASK_RUNNER.runBlocking(() -> {
            runnable.run();
            return null;
        });
    }

    public static ClientAssertionProvider getClientAssertionProvider(io.vertx.core.Vertx vertx,
            Credentials credentialsConfig, Optional<String> authServerUrl) {
        var jwtConfig = credentialsConfig.jwt();
        // The default audiences configured for the SPIFFE client are only preferred when the JWT-SVID is a grant parameter,
        // such as the JWT bearer grant assertion or the token exchange grant subject token, and not a client assertion
        return getClientAssertionProvider(vertx, jwtConfig.source(), jwtConfig.tokenPath(), jwtConfig.audience(),
                authServerUrl, jwtConfig.assertion(), "credentials.jwt.");
    }

    /**
     * Get a provider of the JWT bearer or SPIFFE JWT-SVID tokens which are loaded from the file system or fetched from
     * the SPIFFE Workload API.
     *
     * @return provider, null if the source is {@link Source#CLIENT} or if the token path is not set for the
     *         {@link Source#BEARER} source
     */
    public static ClientAssertionProvider getClientAssertionProvider(io.vertx.core.Vertx vertx, Source source,
            Optional<Path> tokenPath, Optional<String> audience, Optional<String> authServerUrl,
            boolean spiffeDefaultAudiences, String propertyPrefix) {
        if (source != Source.CLIENT && tokenPath.isPresent()) {
            var clientAssertionProvider = new KubernetesServiceClientAssertionProvider(vertx, tokenPath.get(), source);
            if (clientAssertionProvider.getAvailableClientAssertion() == null) {
                LOG.warnf("Cannot find a valid %s token at path: %s, deferring token loading to request time",
                        getClientAssertionTokenType(source), tokenPath.get());
            }
            return clientAssertionProvider;
        } else if (source == Source.SPIFFE_JWT) {
            final String svidAudience;
            if (audience.isEmpty() && spiffeDefaultAudiences && SpiffeClientAssertionProvider.hasDefaultAudiences()) {
                // The JWT-SVID is a grant assertion or subject token, prefer the default audiences configured
                // for the SPIFFE client over the auth-server-url
                svidAudience = null;
            } else {
                svidAudience = audience.or(() -> authServerUrl).orElseThrow(
                        () -> new ConfigurationException(
                                "'" + propertyPrefix + "source' is set to 'spiffe-jwt', but no audience is available."
                                        + " Either set '" + propertyPrefix + "audience' or 'auth-server-url'"));
            }
            var clientAssertionProvider = SpiffeClientAssertionProvider.forAudience(vertx, svidAudience);
            if (clientAssertionProvider == null) {
                throw new ConfigurationException(
                        "'" + propertyPrefix + "source' is set to 'spiffe-jwt', but no SPIFFE JWT-SVID provider is available."
                                + " Either set '" + propertyPrefix + "token-path' to a file containing the JWT-SVID,"
                                + " or add the 'quarkus-spiffe-client' extension to fetch JWT-SVIDs"
                                + " from the SPIFFE Workload API");
            }
            return clientAssertionProvider;
        }
        return null;
    }

    public static Object getClientAssertionTokenType(Source source) {
        return switch (source) {
            case BEARER, CLIENT -> "JWT bearer";
            case SPIFFE_JWT -> "SPIFFE JWT-SVID";
        };
    }

}
