package io.quarkus.oidc.client.runtime;

import static io.quarkus.oidc.common.runtime.OidcCommonUtils.getClientAssertionProvider;

import java.io.IOException;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.microprofile.jwt.Claims;
import org.jboss.logging.Logger;

import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.OidcClientException;
import io.quarkus.oidc.client.Tokens;
import io.quarkus.oidc.client.runtime.OidcClientRecorder.OidcConfigurationMetadata;
import io.quarkus.oidc.common.OidcEndpoint;
import io.quarkus.oidc.common.OidcRequestContextProperties;
import io.quarkus.oidc.common.OidcRequestFilter;
import io.quarkus.oidc.common.OidcResponseFilter;
import io.quarkus.oidc.common.runtime.ClientAssertionProvider;
import io.quarkus.oidc.common.runtime.OidcCommonUtils;
import io.quarkus.oidc.common.runtime.OidcConstants;
import io.quarkus.oidc.common.runtime.OidcWebClient;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig.Credentials.Jwt.Source;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.smallrye.mutiny.Uni;
import io.vertx.core.MultiMap;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import io.vertx.mutiny.ext.web.client.HttpRequest;
import io.vertx.mutiny.ext.web.client.HttpResponse;

public class OidcClientImpl implements OidcClient {

    private enum Operation {
        GET("Get"),
        REFRESH("Refresh"),
        REVOKE("Revoke");

        String op;

        Operation(String op) {
            this.op = op;
        }

        String operation() {
            return op;
        }
    }

    private static final Logger LOG = Logger.getLogger(OidcClientImpl.class);
    private static final String CLIENT_ID_ATTRIBUTE = "client-id";
    private static final String DEFAULT_OIDC_CLIENT_ID = "Default";
    private static final String AUTHORIZATION_HEADER = String.valueOf(HttpHeaders.AUTHORIZATION);

    private final OidcWebClient client;
    private final OidcConfigurationMetadata metadata;
    private final MultiMap tokenGrantParams;
    private final MultiMap commonRefreshGrantParams;
    private final String grantType;
    private final Key clientJwtKey;
    private final boolean jwtClientAssertionProvided;
    private final OidcClientConfig oidcConfig;
    private final Map<OidcEndpoint.Type, List<OidcRequestFilter>> requestFilters;
    private final Map<OidcEndpoint.Type, List<OidcResponseFilter>> responseFilters;
    private final ClientAssertionProvider clientAssertionProvider;
    // The JWT bearer or SPIFFE JWT-SVID token sent as a grant parameter, such as the JWT bearer grant assertion
    // or the token exchange grant subject token
    private final GrantParameterToken grantParameterToken;
    private volatile boolean closed;
    private volatile String clientSecret;
    private volatile String clientSecretBasicAuthScheme;

    private OidcClientImpl(OidcWebClient client, OidcConfigurationMetadata metadata, String grantType,
            MultiMap tokenGrantParams, MultiMap commonRefreshGrantParams, OidcClientConfig oidcClientConfig,
            Map<OidcEndpoint.Type, List<OidcRequestFilter>> requestFilters,
            Map<OidcEndpoint.Type, List<OidcResponseFilter>> responseFilters, Vertx vertx,
            ClientCredentials clientCredentials, GrantParameterToken grantParameterToken) {
        this.client = client;
        this.metadata = metadata;
        this.tokenGrantParams = tokenGrantParams;
        this.commonRefreshGrantParams = commonRefreshGrantParams;
        this.grantType = grantType;
        this.oidcConfig = oidcClientConfig;
        this.requestFilters = requestFilters;
        this.responseFilters = responseFilters;
        this.clientSecretBasicAuthScheme = clientCredentials.clientSecretBasicAuthScheme;
        this.jwtClientAssertionProvided = clientCredentials.jwtClientAssertionProvided;
        this.clientJwtKey = jwtClientAssertionProvided ? null : clientCredentials.clientJwtKey;
        this.clientSecret = clientCredentials.clientSecret;
        this.clientAssertionProvider = clientCredentials.clientAssertionProvider;
        this.grantParameterToken = grantParameterToken;
    }

    @Override
    public Uni<Tokens> getTokens(Map<String, String> additionalGrantParameters) {
        checkClosed();
        if (tokenGrantParams == null) {
            throw new OidcClientException(
                    "Only 'refresh_token' grant is supported, please call OidcClient#refreshTokens method instead");
        }
        return getJsonResponse(OidcEndpoint.Type.TOKEN, tokenGrantParams, additionalGrantParameters, Operation.GET);
    }

    @Override
    public Uni<Tokens> refreshTokens(String refreshToken, Map<String, String> additionalGrantParameters) {
        checkClosed();
        if (refreshToken == null) {
            throw new OidcClientException("Refresh token is null");
        }
        MultiMap refreshGrantParams = copyMultiMap(commonRefreshGrantParams);
        refreshGrantParams.add(OidcConstants.REFRESH_TOKEN_VALUE, refreshToken);
        return getJsonResponse(OidcEndpoint.Type.TOKEN, refreshGrantParams, additionalGrantParameters, Operation.REFRESH);
    }

    @Override
    public Uni<Boolean> revokeAccessToken(String accessToken, Map<String, String> additionalParameters) {
        checkClosed();
        if (accessToken == null) {
            throw new OidcClientException("Access token is null");
        }
        OidcRequestContextProperties requestProps = getRequestProps(null);

        if (metadata.tokenRevokeUri() != null) {
            MultiMap tokenRevokeParams = MultiMap.caseInsensitiveMultiMap();
            tokenRevokeParams.set(OidcConstants.REVOCATION_TOKEN, accessToken);
            return withAsyncCredentials(Operation.REVOKE).flatMap(asyncCredentials -> postRequest(requestProps,
                    OidcEndpoint.Type.TOKEN_REVOCATION,
                    client.postAbs(metadata.tokenRevokeUri()), tokenRevokeParams, additionalParameters, Operation.REVOKE,
                    asyncCredentials)
                    .flatMap(resp -> toRevokeResponse(requestProps, resp)));
        } else {
            LOG.debugf("%s OidcClient can not revoke the access token because the revocation endpoint URL is not set");
            return Uni.createFrom().item(false);
        }

    }

    private OidcRequestContextProperties getRequestProps(String grantType) {
        if (requestFilters.isEmpty() && responseFilters.isEmpty()) {
            return null;
        }
        Map<String, Object> props = new HashMap<>();
        props.put(CLIENT_ID_ATTRIBUTE, oidcConfig.id().orElse(DEFAULT_OIDC_CLIENT_ID));
        if (grantType != null) {
            props.put(OidcConstants.GRANT_TYPE, grantType);
        }
        return new OidcRequestContextProperties(props);
    }

    private Uni<Boolean> toRevokeResponse(OidcRequestContextProperties requestProps, HttpResponse<Buffer> resp) {
        // Per RFC7009, 200 is returned if a token has been revoked successfully or if the client submitted an
        // invalid token, https://datatracker.ietf.org/doc/html/rfc7009#section-2.2.
        // 503 is at least theoretically possible if the OIDC server declines and suggests to Retry-After some period of time.
        // However this period of time can be set to unpredictable value.
        return OidcCommonUtils.filterHttpResponse(requestProps, resp, responseFilters, OidcEndpoint.Type.TOKEN_REVOCATION)
                .replaceWith(resp.statusCode() != 503);
    }

    private Uni<Tokens> getJsonResponse(
            OidcEndpoint.Type endpointType, MultiMap formBody,
            Map<String, String> additionalGrantParameters,
            Operation op) {
        //Uni needs to be lazy by default, we don't send the request unless
        //something has subscribed to it. This is important for the CAS state
        //management in TokensHelper
        String currentGrantType = isRefresh(op) ? OidcConstants.REFRESH_TOKEN_GRANT : grantType;
        final OidcRequestContextProperties requestProps = getRequestProps(currentGrantType);
        return Uni.createFrom().deferred(new Supplier<Uni<? extends Tokens>>() {
            @Override
            public Uni<Tokens> get() {
                return withAsyncCredentials(op)
                        .flatMap(asyncCredentials -> postRequest(requestProps, endpointType,
                                client.postAbs(metadata.tokenRequestUri()), formBody, additionalGrantParameters, op,
                                asyncCredentials))
                        .flatMap(resp -> emitGrantTokens(requestProps, resp, op));
            }
        });
    }

    private record PreparedPostRequest(Uni<HttpResponse<Buffer>> postRequest, CredentialsToRetry credentialsToRetry) {
        enum CredentialsToRetry {
            CLIENT_SECRET,
            CLIENT_SECRET_BASIC_AUTH_SCHEME
        }
    }

    private PreparedPostRequest preparePostRequest(
            OidcRequestContextProperties requestProps,
            OidcEndpoint.Type endpointType, HttpRequest<Buffer> request,
            MultiMap formBody,
            Map<String, String> additionalGrantParameters,
            Operation op, AsyncCredentials asyncCredentials) {
        PreparedPostRequest.CredentialsToRetry credentialsToRetry = null;
        MultiMap body = formBody;
        request.putHeader(HttpHeaders.CONTENT_TYPE.toString(),
                HttpHeaders.APPLICATION_X_WWW_FORM_URLENCODED.toString());
        if (oidcConfig.headers() != null) {
            for (Map.Entry<String, String> headerEntry : oidcConfig.headers().entrySet()) {
                request.putHeader(headerEntry.getKey(), headerEntry.getValue());
            }
        }
        if (clientSecretBasicAuthScheme != null) {
            request.putHeader(AUTHORIZATION_HEADER, clientSecretBasicAuthScheme);
            if (hasClientSecretProvider()) {
                credentialsToRetry = PreparedPostRequest.CredentialsToRetry.CLIENT_SECRET_BASIC_AUTH_SCHEME;
            }
        } else if (jwtClientAssertionProvided) {
            // The provided JWT bearer or SPIFFE token is a client assertion which is used to authenticate the client.
            body = !isRefresh(op) ? copyMultiMap(body) : body;

            setProvidedToken(body, OidcConstants.CLIENT_ASSERTION, additionalGrantParameters,
                    asyncCredentials.clientAssertion, op);
            body.set(OidcConstants.CLIENT_ASSERTION_TYPE,
                    clientAssertionProvider != null ? clientAssertionProvider.getClientAssertionType()
                            : OidcConstants.JWT_BEARER_CLIENT_ASSERTION_TYPE);
        } else if (clientJwtKey != null) {
            // if it is a refresh then a map has already been copied
            body = !isRefresh(op) ? copyMultiMap(body) : body;
            String jwt = OidcCommonUtils.signJwtWithKey(oidcConfig, metadata.tokenRequestUri(), clientJwtKey);

            if (OidcCommonUtils.isClientSecretPostJwtAuthRequired(oidcConfig.credentials())) {
                body.add(OidcConstants.CLIENT_ID, oidcConfig.clientId().get());
                body.add(OidcConstants.CLIENT_SECRET, jwt);
            } else if (OidcCommonUtils.isJwtAssertion(oidcConfig.credentials())) {
                // The generated JWT token is a JWT bearer grant assertion which is exchanged for a new token.

                // TODO: Currently, refreshing the tokens is not supported when the JWT bearer grant assertion is used
                verifyJwtBearerGrantType(body);
                body.add(OidcConstants.JWT_BEARER_GRANT_ASSERTION, jwt);
            } else {
                // The generated JWT token is a client assertion which is used to authenticate the client.
                body.add(OidcConstants.CLIENT_ASSERTION_TYPE, OidcConstants.JWT_BEARER_CLIENT_ASSERTION_TYPE);
                body.add(OidcConstants.CLIENT_ASSERTION, jwt);
            }
        } else if (OidcCommonUtils.isClientSecretPostAuthRequired(oidcConfig.credentials())) {
            body = !isRefresh(op) ? copyMultiMap(body) : body;
            body.set(OidcConstants.CLIENT_ID, oidcConfig.clientId().get());
            body.set(OidcConstants.CLIENT_SECRET, clientSecret);
            if (hasClientSecretProvider()) {
                credentialsToRetry = PreparedPostRequest.CredentialsToRetry.CLIENT_SECRET;
            }
        } else if (grantParameterToken == null) {
            // Currently, the client_id is not sent when a JWT token is sent as a grant parameter token
            body = !isRefresh(op) ? copyMultiMap(body) : body;
            body = copyMultiMap(body).set(OidcConstants.CLIENT_ID, oidcConfig.clientId().get());
        }
        if (grantParameterToken != null && op == Operation.GET) {
            // The provided JWT bearer or SPIFFE token is sent as a grant parameter, such as the JWT bearer grant assertion
            // or the token exchange grant subject token.
            // Currently, the only request which accepts the grant parameter token is the Operation.GET token grant request,
            // no evidence that either refresh or revoke token requests need it.
            body = copyMultiMap(body);
            setProvidedToken(body, grantParameterToken.param(), additionalGrantParameters,
                    asyncCredentials.grantParameterToken, op);
        }
        if (!additionalGrantParameters.isEmpty()) {
            body = copyMultiMap(body);
            for (Map.Entry<String, String> entry : additionalGrantParameters.entrySet()) {
                body.add(entry.getKey(), entry.getValue());
            }
        }
        if (LOG.isDebugEnabled()) {
            String logMessage = """
                    %s token: url : %s, headers: %s, request params: %s
                    """.formatted(op.operation(), request.uri(),
                    OidcCommonUtils.maskAuthorizationHeader(request.headers()),
                    OidcCommonUtils.maskFormData(body));
            LOG.debug(logMessage);
        }
        // Retry up to three times with a one-second delay between the retries if the connection is closed
        Buffer buffer = OidcCommonUtils.encodeForm(body);
        Uni<HttpRequest<Buffer>> filteredRequest = filterHttpRequest(requestProps, endpointType, request, buffer);
        Uni<HttpResponse<Buffer>> response = filteredRequest
                .flatMap(httpRequest -> httpRequest.sendBuffer(OidcCommonUtils.getRequestBuffer(requestProps, buffer)))
                .onFailure(SocketException.class)
                .retry()
                .atMost(oidcConfig.connectionRetryCount())
                .onFailure().transform(t -> {
                    LOG.warn("OIDC Server is not available:", t.getCause() != null ? t.getCause() : t);
                    // don't wrap it to avoid information leak
                    return new OidcClientException("OIDC Server is not available");
                });
        return new PreparedPostRequest(response, credentialsToRetry);
    }

    private void setProvidedToken(MultiMap body, String tokenParam,
            Map<String, String> additionalGrantParameters, String token, Operation op) {
        // the token provided as an additional grant parameter takes precedence
        if (additionalGrantParameters.get(tokenParam) == null) {
            if (token == null) {
                String errorMessage = String.format(
                        "%s OidcClient can not complete the %s grant request because the %s is missing",
                        oidcConfig.id().get(), (isRefresh(op) ? OidcConstants.REFRESH_TOKEN_GRANT : grantType),
                        tokenParam);
                LOG.error(errorMessage);
                throw new OidcClientException(errorMessage);
            }
            body.set(tokenParam, token);
        }
    }

    private void verifyJwtBearerGrantType(MultiMap body) {
        if (!OidcConstants.JWT_BEARER_GRANT_TYPE.equals(body.get(OidcConstants.GRANT_TYPE))) {
            String errorMessage = String.format(
                    "%s OidcClient wants to use JWT bearer grant assertion but has a wrong grant type %s configured."
                            + " You must set 'quarkus.oidc-client.grant.type' property to 'jwt'.",
                    oidcConfig.id().get(), body.get(OidcConstants.GRANT_TYPE));
            LOG.error(errorMessage);
            throw new OidcClientException(errorMessage);
        }
    }

    private boolean hasClientSecretProvider() {
        return oidcConfig.credentials().clientSecret().provider().key().isPresent();
    }

    private Uni<HttpResponse<Buffer>> postRequest(
            OidcRequestContextProperties requestProps,
            OidcEndpoint.Type endpointType, HttpRequest<Buffer> request,
            MultiMap formBody,
            Map<String, String> additionalGrantParameters,
            Operation op, AsyncCredentials asyncCredentials) {

        final MultiMap newFormBody;
        boolean hasClientSecretProvider = hasClientSecretProvider();
        if (hasClientSecretProvider) {
            newFormBody = copyMultiMap(formBody);
        } else {
            newFormBody = formBody;
        }

        var preparedRequest = preparePostRequest(requestProps, endpointType, request, newFormBody, additionalGrantParameters,
                op, asyncCredentials);
        if (hasClientSecretProvider && preparedRequest.credentialsToRetry != null) {
            return preparedRequest.postRequest.flatMap(httpResponse -> {
                if (httpResponse.statusCode() == 401) {
                    // here we need to deal with error responses (like unauthorized_client) possibly caused by
                    // invalid credentialsToRetry; if credentialsToRetry provider updated credentialsToRetry, we should retry
                    var credentialsRefresh = switch (preparedRequest.credentialsToRetry) {
                        case CLIENT_SECRET -> OidcCommonUtils.clientSecret(oidcConfig.credentials())
                                .map(newClientSecret -> {
                                    if (newClientSecret != null && !newClientSecret.equals(clientSecret)) {
                                        this.clientSecret = newClientSecret;
                                        return true;
                                    }
                                    return false;
                                });
                        case CLIENT_SECRET_BASIC_AUTH_SCHEME -> OidcCommonUtils.clientSecret(oidcConfig.credentials())
                                .map(newClientSecret -> {
                                    var newClientSecretBasicAuthScheme = OidcCommonUtils.initClientSecretBasicAuth(oidcConfig,
                                            newClientSecret);
                                    if (newClientSecretBasicAuthScheme != null
                                            && !newClientSecretBasicAuthScheme.equals(clientSecretBasicAuthScheme)) {
                                        this.clientSecret = newClientSecret;
                                        this.clientSecretBasicAuthScheme = newClientSecretBasicAuthScheme;
                                        return true;
                                    }
                                    return false;
                                });
                    };

                    return credentialsRefresh.flatMap(credentialsRefreshed -> {
                        if (Boolean.TRUE.equals(credentialsRefreshed)) {
                            LOG.debug("HTTP request failed with response status code 401 and the CredentialsProvider"
                                    + " provided new credentials, retrying the request with new credentials");
                            return preparePostRequest(requestProps, endpointType, request, formBody,
                                    additionalGrantParameters, op, asyncCredentials).postRequest;
                        }
                        return Uni.createFrom().item(httpResponse);
                    });
                }
                return Uni.createFrom().item(httpResponse);
            });
        }
        return preparedRequest.postRequest;
    }

    private Uni<Tokens> emitGrantTokens(OidcRequestContextProperties requestProps, HttpResponse<Buffer> resp, Operation op) {
        return OidcCommonUtils.filterHttpResponse(requestProps, resp, responseFilters, OidcEndpoint.Type.TOKEN)
                .flatMap(buffer -> {
                    if (resp.statusCode() == 200) {
                        LOG.debugf("%s OidcClient has %s the tokens", oidcConfig.id().get(),
                                (isRefresh(op) ? "refreshed" : "acquired"));
                        JsonObject json = buffer.toJsonObject();
                        // access token
                        final String accessToken = json.getString(oidcConfig.grant().accessTokenProperty());
                        final Long accessTokenExpiresAt = getAccessTokenExpiresAtValue(accessToken,
                                json.getValue(oidcConfig.grant().expiresInProperty()));

                        final String refreshToken = json.getString(oidcConfig.grant().refreshTokenProperty());
                        final Long refreshTokenExpiresAt = getExpiresAtValue(refreshToken,
                                json.getValue(oidcConfig.grant().refreshExpiresInProperty()), false);

                        var tokens = new Tokens(accessToken, accessTokenExpiresAt,
                                oidcConfig.refreshTokenTimeSkew().orElse(null), refreshToken,
                                refreshTokenExpiresAt, json, oidcConfig.clientId().orElse(DEFAULT_OIDC_CLIENT_ID));
                        return Uni.createFrom().item(tokens);
                    } else {
                        String errorMessage = buffer.toString();
                        LOG.debugf("%s OidcClient has failed to complete the %s grant request:  status: %d, error message: %s",
                                oidcConfig.id().get(), (isRefresh(op) ? OidcConstants.REFRESH_TOKEN_GRANT : grantType),
                                resp.statusCode(),
                                errorMessage);
                        return Uni.createFrom().failure(new OidcClientException(errorMessage));
                    }
                });
    }

    private Long getAccessTokenExpiresAtValue(String token, Object expiresInValue) {
        Long expiresAt = getExpiresAtValue(token, expiresInValue, true);
        if (expiresAt == null && oidcConfig.accessTokenExpiresIn().isPresent()) {
            final long now = System.currentTimeMillis() / 1000;
            expiresAt = now + oidcConfig.accessTokenExpiresIn().get().toSeconds();
        }
        if (expiresAt != null && oidcConfig.accessTokenExpirySkew().isPresent()) {
            expiresAt += oidcConfig.accessTokenExpirySkew().get().getSeconds();
        }
        return expiresAt;
    }

    private Long getExpiresAtValue(String token, Object expiresInValue, boolean accessToken) {
        if (expiresInValue != null) {
            long tokenExpiresIn = expiresInValue instanceof Number ? ((Number) expiresInValue).longValue()
                    : Long.parseLong(expiresInValue.toString());
            return oidcConfig.absoluteExpiresIn() ? tokenExpiresIn
                    : Instant.now().getEpochSecond() + tokenExpiresIn;
        }
        if (token == null) {
            return null;
        }
        Long expiresAt = getExpiresJwtClaim(token, accessToken);
        if (expiresAt == null) {
            LOG.debugf("%s OidcClient could not determine %s token expiry: '%s' property was not found in the" +
                    " token response, and the expiry could not be extracted from the token itself",
                    oidcConfig.id().get(),
                    accessToken ? "access" : "refresh",
                    accessToken ? oidcConfig.grant().expiresInProperty() : oidcConfig.grant().refreshExpiresInProperty());
        }
        return expiresAt;
    }

    private static Long getExpiresJwtClaim(String token, boolean accessToken) {
        JsonObject claims = decodeJwtToken(token, accessToken);
        if (claims != null) {
            try {
                return claims.getLong(Claims.exp.name());
            } catch (IllegalArgumentException ex) {
                LOG.debug("JWT expiry claim can not be converted to Long");
            }
        }
        return null;
    }

    private static JsonObject decodeJwtToken(String token, boolean accessToken) {
        String[] parts = token.split("\\.");
        if (parts.length == 3) {
            try {
                return new JsonObject(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ex) {
                LOG.debug("JWT token can not be decoded using the Base64Url encoding scheme");
            } catch (DecodeException ex) {
                LOG.debug("JWT token can not be decoded");
            }
        } else {
            LOG.debugf("%s token is not formatted as the encoded JWT token", accessToken ? "Access" : "Refresh");
        }
        return null;
    }

    private static MultiMap copyMultiMap(MultiMap oldMap) {
        MultiMap newMap = MultiMap.caseInsensitiveMultiMap();
        newMap.addAll(oldMap);
        return newMap;
    }

    @Override
    public void close() throws IOException {
        if (!closed) {
            client.close();
            if (clientAssertionProvider != null) {
                clientAssertionProvider.close();
            }
            if (grantParameterToken != null && grantParameterToken.provider() != null) {
                grantParameterToken.provider().close();
            }
            closed = true;
        }
    }

    private void checkClosed() {
        if (closed) {
            throw new IllegalStateException("OidcClient " + oidcConfig.id().get() + " is closed");
        }
    }

    private Uni<HttpRequest<Buffer>> filterHttpRequest(
            OidcRequestContextProperties requestProps,
            OidcEndpoint.Type endpointType, HttpRequest<Buffer> request, Buffer body) {
        return OidcCommonUtils.filterHttpRequest(requestProps, request, body, requestFilters, endpointType);
    }

    private Uni<AsyncCredentials> withAsyncCredentials(Operation op) {
        if (clientAssertionProvider != null) {
            // The client is authenticated with the provided JWT bearer or SPIFFE client assertion
            return clientAssertionProvider.getClientAssertion().map(assertion -> new AsyncCredentials(assertion, null));
        }
        if (grantParameterToken != null && grantParameterToken.provider() != null && op == Operation.GET) {
            // The provided JWT bearer or SPIFFE token is a grant parameter token, it is only sent with the token grant request
            return grantParameterToken.provider().getClientAssertion().map(token -> new AsyncCredentials(null, token));
        }
        return AsyncCredentials.UNI_WITH_EMPTY_CREDENTIALS;
    }

    OidcClientConfig getConfig() {
        return oidcConfig;
    }

    OidcWebClient getWebClient() {
        return client;
    }

    static boolean isRefresh(Operation op) {
        return op == Operation.REFRESH;
    }

    static Uni<OidcClient> of(OidcWebClient client,
            Function<ClientCredentials, Uni<OidcConfigurationMetadata>> metadataResolver, String grantType,
            MultiMap tokenGrantParams, MultiMap commonRefreshGrantParams, OidcClientConfig oidcClientConfig,
            Map<OidcEndpoint.Type, List<OidcRequestFilter>> requestFilters,
            Map<OidcEndpoint.Type, List<OidcResponseFilter>> responseFilters, Vertx vertx) {
        final boolean jwtClientAssertionProvided;
        final ClientAssertionProvider clientAssertionProvider;
        final GrantParameterToken grantParameterToken;
        if (oidcClientConfig.credentials().jwt().source() == Source.CLIENT) {
            // No JWT bearer or SPIFFE token is provided, the client JWT, if required, is generated from the client key
            jwtClientAssertionProvided = false;
            clientAssertionProvider = null;
            if (OidcClientUtils.isSubjectTokenProvided(oidcClientConfig)) {
                // The provided JWT bearer or SPIFFE token is a token exchange grant subject token, not a client credential
                grantParameterToken = new GrantParameterToken(OidcConstants.EXCHANGE_GRANT_SUBJECT_TOKEN,
                        OidcClientUtils.getSubjectTokenProvider(client, oidcClientConfig, vertx));
            } else {
                grantParameterToken = null;
            }
        } else if (OidcClientUtils.isSubjectTokenProvided(oidcClientConfig)) {
            // Another JWT bearer or SPIFFE token is provided to authenticate the client as a client assertion,
            // loading both the client assertion and the subject token for the same token grant request is not supported
            client.close();
            throw new ConfigurationException(String.format(
                    "%s OidcClient can not use the JWT bearer or SPIFFE token configured with the 'credentials.jwt'"
                            + " properties when the token exchange grant subject token is loaded by Quarkus."
                            + " You must authenticate the client with a client secret.",
                    oidcClientConfig.id().get()));
        } else if (OidcCommonUtils.isJwtAssertion(oidcClientConfig.credentials())) {
            // The provided JWT bearer or SPIFFE token is a JWT bearer grant assertion, not a client credential,
            // the client itself can be authenticated with a client secret
            if (!OidcConstants.JWT_BEARER_GRANT_TYPE.equals(grantType)) {
                client.close();
                throw new ConfigurationException(String.format(
                        "%s OidcClient wants to use JWT bearer grant assertion but has a wrong grant type %s configured."
                                + " You must set 'quarkus.oidc-client.grant.type' property to 'jwt'.",
                        oidcClientConfig.id().get(), grantType));
            }
            jwtClientAssertionProvided = false;
            clientAssertionProvider = null;
            grantParameterToken = new GrantParameterToken(OidcConstants.JWT_BEARER_GRANT_ASSERTION,
                    getClientAssertionProvider(vertx, oidcClientConfig.credentials(), oidcClientConfig.authServerUrl()));
        } else {
            // The provided JWT bearer or SPIFFE token is a client assertion used to authenticate the client
            jwtClientAssertionProvided = true;
            clientAssertionProvider = getClientAssertionProvider(vertx, oidcClientConfig.credentials(),
                    oidcClientConfig.authServerUrl());
            grantParameterToken = null;
        }
        return OidcCommonUtils.clientSecret(oidcClientConfig.credentials())
                .onItem().ifNotNull()
                .transform(clientSecret -> new ClientCredentials(null, clientSecret,
                        OidcCommonUtils.initClientSecretBasicAuth(oidcClientConfig, clientSecret),
                        jwtClientAssertionProvided, clientAssertionProvider))
                .onItem().ifNull()
                .switchTo(() -> OidcCommonUtils.initClientJwtKey(oidcClientConfig)
                        .map(key -> new ClientCredentials(key, null, null, jwtClientAssertionProvided,
                                clientAssertionProvider)))
                .<OidcClient> flatMap(clientCredentials -> metadataResolver.apply(clientCredentials)
                        .map(metadata -> {
                            if (metadata == null || metadata.tokenRequestUri() == null) {
                                throw new ConfigurationException(
                                        "OpenId Connect Provider token endpoint URL is not configured and can not be discovered");
                            }
                            return new OidcClientImpl(client, metadata, grantType,
                                    tokenGrantParams,
                                    commonRefreshGrantParams, oidcClientConfig, requestFilters, responseFilters, vertx,
                                    clientCredentials, grantParameterToken);
                        }))
                .onFailure().invoke(t -> {
                    LOG.error("Failed to create OidcClientImpl", t);
                    if (t instanceof ConfigurationException) {
                        client.close();
                    }
                });
    }

    record ClientCredentials(Key clientJwtKey, String clientSecret, String clientSecretBasicAuthScheme,
            boolean jwtClientAssertionProvided, ClientAssertionProvider clientAssertionProvider) {
    }

    // TODO: consider renaming ClientAssertionProvider to reflect that the JWT bearer or SPIFFE token can be provided
    // both for the client authentication and as a grant parameter token
    /**
     * JWT bearer or SPIFFE JWT-SVID token sent as a grant parameter.
     *
     * @param param name of the grant parameter, for example, the JWT bearer grant `assertion`
     *        or the token exchange grant `subject_token`
     * @param provider provider of the token, null if the token is not available
     */
    record GrantParameterToken(String param, ClientAssertionProvider provider) {
    }

    record AsyncCredentials(String clientAssertion, String grantParameterToken) {
        private static final Uni<AsyncCredentials> UNI_WITH_EMPTY_CREDENTIALS = Uni.createFrom()
                .item(new AsyncCredentials(null, null));
    }

}
