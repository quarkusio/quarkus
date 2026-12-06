package io.quarkus.oidc.runtime;

import static io.quarkus.oidc.common.runtime.OidcCommonUtils.base64UrlDecode;
import static io.quarkus.oidc.common.runtime.OidcCommonUtils.decodeAsJsonObject;
import static io.quarkus.oidc.common.runtime.OidcConstants.TOKEN_SCOPE;
import static io.quarkus.vertx.http.runtime.security.HttpSecurityUtils.getRoutingContextAttribute;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.StringTokenizer;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import jakarta.json.JsonException;

import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jboss.logging.Logger;

import io.quarkus.oidc.AccessTokenCredential;
import io.quarkus.oidc.AuthorizationCodeFlow;
import io.quarkus.oidc.AuthorizationCodeTokens;
import io.quarkus.oidc.BearerTokenAuthentication;
import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.OidcConfigurationMetadata;
import io.quarkus.oidc.OidcProviderClient;
import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.oidc.RefreshToken;
import io.quarkus.oidc.TenantFeature;
import io.quarkus.oidc.TokenIntrospection;
import io.quarkus.oidc.TokenStateManager;
import io.quarkus.oidc.UserInfo;
import io.quarkus.oidc.common.OidcEndpoint;
import io.quarkus.oidc.common.OidcRequestFilter;
import io.quarkus.oidc.common.OidcResponseFilter;
import io.quarkus.oidc.common.runtime.OidcCommonUtils;
import io.quarkus.oidc.common.runtime.OidcConstants;
import io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType;
import io.quarkus.oidc.runtime.OidcTenantConfig.Authentication;
import io.quarkus.oidc.runtime.OidcTenantConfig.Logout.ClearSiteData;
import io.quarkus.oidc.runtime.OidcTenantConfig.Roles;
import io.quarkus.oidc.runtime.OidcTenantConfig.Token;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.credential.TokenCredential;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.TokenAuthenticationRequest;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity.Builder;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.smallrye.jwe.JweDecrypter;
import io.smallrye.jwe.JweEncrypter;
import io.smallrye.jwe.JweException;
import io.smallrye.jwk.AsymmetricJsonWebKey;
import io.smallrye.jwk.JsonWebKey;
import io.smallrye.jwt.algorithm.ContentEncryptionAlgorithm;
import io.smallrye.jwt.algorithm.KeyEncryptionAlgorithm;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import io.smallrye.jwt.common.JwtClaims;
import io.smallrye.jwt.util.KeyUtils;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.subscription.UniEmitter;
import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.http.Cookie;
import io.vertx.core.http.CookieSameSite;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.impl.CookieImpl;
import io.vertx.core.http.impl.ServerCookie;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.RoutingContext;

public final class OidcUtils {
    private static final Logger LOG = Logger.getLogger(OidcUtils.class);

    public static final String STATE_COOKIE_RESTORE_PATH = "restore-path";
    public static final String CONFIG_METADATA_ATTRIBUTE = "configuration-metadata";
    public static final String USER_INFO_ATTRIBUTE = "userinfo";
    public static final String INTROSPECTION_ATTRIBUTE = "introspection";
    public static final String TENANT_ID_ATTRIBUTE = "tenant-id";
    public static final String TENANT_ID_SET_BY_ANNOTATION = "tenant-id-set-by-annotation";
    public static final String TENANT_ID_SET_BY_SESSION_COOKIE = "tenant-id-set-by-session-cookie";
    public static final String TENANT_ID_SET_BY_STATE_COOKIE = "tenant-id-set-by-state-cookie";
    public static final String DEFAULT_TENANT_ID = "Default";
    public static final String SESSION_COOKIE_NAME = "q_session";
    public static final String SESSION_COOKIE_CHUNK_START = "chunk_";
    public static final String SESSION_COOKIE_CHUNK = "_" + SESSION_COOKIE_CHUNK_START;
    public static final String ACCESS_TOKEN_COOKIE_SUFFIX = "_at";
    public static final String REFRESH_TOKEN_COOKIE_SUFFIX = "_rt";
    public static final String SESSION_AT_COOKIE_NAME = SESSION_COOKIE_NAME + ACCESS_TOKEN_COOKIE_SUFFIX;
    public static final String SESSION_RT_COOKIE_NAME = SESSION_COOKIE_NAME + REFRESH_TOKEN_COOKIE_SUFFIX;
    public static final String STATE_COOKIE_NAME = "q_auth";
    public static final String JWT_THUMBPRINT = "jwt_thumbprint";
    public static final String INTROSPECTION_THUMBPRINT = "introspection_thumbprint";
    public static final String DPOP_JWT_THUMBPRINT = "dpop_jwt_thumbprint";
    public static final String DPOP_INTROSPECTION_THUMBPRINT = "dpop_introspection_thumbprint";
    public static final String DPOP_PROOF = "dpop_proof";
    public static final String DPOP_PROOF_JWT_HEADERS = "dpop_proof_jwt_headers";
    public static final String DPOP_PROOF_JWT_CLAIMS = "dpop_proof_jwt_claims";
    public static final String CLEAR_SITE_DATA_HEADER = "Clear-Site-Data";

    private static final String APPLICATION_JWT = "application/jwt";

    // Browsers enforce that the total Set-Cookie expression such as
    // `q_session_tenant-a=<value>,Path=/somepath,Expires=...` does not exceed 4096 (cookie name + <value> length)
    public static final Integer MAX_COOKIE_LENGTH = 4096;
    public static final String POST_LOGOUT_COOKIE_NAME = "q_post_logout";
    public static final String DEFAULT_SCOPE_SEPARATOR = " ";
    public static final String ANNOTATION_BASED_TENANT_RESOLUTION_ENABLED = "io.quarkus.oidc.runtime.select-tenants-with-annotation";
    static final String UNDERSCORE = "_";
    // Tenant id and cookie suffix are not expected to contain many underscores
    static final int MAX_TENANT_ID_UNDERSCORES = 5;
    static final String CODE_ACCESS_TOKEN_RESULT = "code_flow_access_token_result";
    static final String CODE_ACCESS_TOKEN_FAILURE = "code_flow_access_token_failure";
    static final String COMMA = ",";
    static final Uni<Void> VOID_UNI = Uni.createFrom().voidItem();
    static final BlockingTaskRunner<Void> deleteTokensRequestContext = new BlockingTaskRunner<Void>();

    /**
     * This pattern uses a positive lookahead to split an expression around the forward slashes
     * ignoring those which are located inside a pair of the double quotes.
     */
    private static final Pattern CLAIM_PATH_PATTERN = Pattern.compile("\\/(?=(?:(?:[^\"]*\"){2})*[^\"]*$)");
    private static final String EXTRACTED_BEARER_TOKEN = "quarkus.oidc.extracted-bearer-token";
    public static final String QUARKUS_IDENTITY_EXPIRE_TIME = "quarkus.identity.expire-time";

    private OidcUtils() {

    }

    public static JsonObject decodeJwtContent(String jwt) {
        return OidcCommonUtils.decodeJwtContent(jwt);
    }

    public static String getJwtContentPart(String jwt) {
        return OidcCommonUtils.getJwtContentPart(jwt);
    }

    public static String getSessionCookie(RoutingContext context, OidcTenantConfig oidcTenantConfig) {
        final Map<String, Cookie> cookies = cookieSetToMap(context.request().cookies());
        return getSessionCookie(context.data(), cookies, oidcTenantConfig);
    }

    static Map<String, Cookie> cookieSetToMap(Set<Cookie> cookieSet) {
        if (cookieSet.isEmpty()) {
            return Map.of();
        }
        Map<String, Cookie> cookieMap = new HashMap<>();
        for (Cookie cookie : cookieSet) {
            cookieMap.put(cookie.getName(), cookie);
        }
        return cookieMap;
    }

    public static String getSessionCookie(Map<String, Object> context, Map<String, Cookie> cookies,
            OidcTenantConfig oidcTenantConfig) {
        return getSessionCookie(context, cookies, SESSION_COOKIE_NAME,
                getSessionCookieName(oidcTenantConfig));
    }

    public static String getSessionCookie(Map<String, Object> context, Map<String, Cookie> cookies,
            String defaultSessionCookieName, String sessionCookieName) {
        if (cookies.isEmpty()) {
            return null;
        }

        Cookie sessionCookie = cookies.get(sessionCookieName);
        if (sessionCookie != null) {
            if (sessionCookie.getValue().isEmpty()) {
                // An empty session cookie is most likely a removed cookie which the user agent has not dropped yet.
                // It means no session is available. The cookie is not registered for the removal because removing it
                // again would only extend its life in the user agents which keep removed cookies until they expire.
                LOG.debugf("%s cookie is empty, no session is available", sessionCookieName);
                return null;
            }
            context.put(defaultSessionCookieName, List.of(sessionCookieName));
            return sessionCookie.getValue();
        } else {
            final String sessionChunkPrefix = sessionCookieName + SESSION_COOKIE_CHUNK;

            SortedMap<String, String> sessionCookies = new TreeMap<>(new Comparator<String>() {

                @Override
                public int compare(String s1, String s2) {
                    // at this point it is guaranteed cookie names end with `chunk_<somenumber>`
                    int lastUnderscoreIndex1 = s1.lastIndexOf(UNDERSCORE);
                    int lastUnderscoreIndex2 = s2.lastIndexOf(UNDERSCORE);
                    Integer pos1 = Integer.valueOf(s1.substring(lastUnderscoreIndex1 + 1));
                    Integer pos2 = Integer.valueOf(s2.substring(lastUnderscoreIndex2 + 1));
                    return pos1.compareTo(pos2);
                }

            });
            for (String cookieName : cookies.keySet()) {
                if (cookieName.startsWith(sessionChunkPrefix)) {
                    sessionCookies.put(cookieName, cookies.get(cookieName).getValue());
                }
            }
            if (!sessionCookies.isEmpty()) {
                StringBuilder sessionCookieValue = new StringBuilder();
                for (String value : sessionCookies.values()) {
                    sessionCookieValue.append(value);
                }
                if (!sessionCookieValue.isEmpty()) {
                    context.put(defaultSessionCookieName, new ArrayList<String>(sessionCookies.keySet()));
                    return sessionCookieValue.toString();
                }
                // Empty session cookie chunks are most likely removed cookies which the user agent has not dropped yet
                LOG.debugf("%s cookie chunks are empty, no session is available", sessionCookieName);
            }
        }
        return null;
    }

    public static String getSessionCookieName(OidcTenantConfig oidcConfig) {
        return OidcUtils.SESSION_COOKIE_NAME + getCookieSuffix(oidcConfig);
    }

    public static String getCookieSuffix(OidcTenantConfig oidcConfig) {
        String tenantId = oidcConfig.tenantId().get();
        boolean cookieSuffixConfigured = oidcConfig.authentication().cookieSuffix().isPresent();
        String tenantIdSuffix = (cookieSuffixConfigured || !DEFAULT_TENANT_ID.equals(tenantId)) ? UNDERSCORE + tenantId : "";

        return cookieSuffixConfigured
                ? (tenantIdSuffix + UNDERSCORE + oidcConfig.authentication().cookieSuffix().get())
                : tenantIdSuffix;
    }

    public static boolean isServiceApp(OidcTenantConfig oidcConfig) {
        return ApplicationType.SERVICE.equals(oidcConfig.applicationType().orElse(ApplicationType.SERVICE));
    }

    public static boolean isStateCookieEncryptionRequired(OidcTenantConfig oidcConfig) {
        var authentication = oidcConfig.authentication();
        // PKCE code verifier and nonce must always be encrypted,
        // 'quarkus.oidc.authentication.state-cookie-encryption-required=false' has no impact if either of them is required
        return authentication.pkceRequired().orElse(false) || authentication.nonceRequired()
                || authentication.stateCookieEncryptionRequired();
    }

    public static boolean isWebApp(OidcTenantConfig oidcConfig) {
        return ApplicationType.WEB_APP.equals(oidcConfig.applicationType().orElse(ApplicationType.SERVICE));
    }

    public static boolean isEncryptedToken(String token) {
        return new StringTokenizer(token, ".").countTokens() == 5;
    }

    public static boolean isOpaqueToken(String token) {
        return OidcCommonUtils.decodeJwtContent(token) == null;
    }

    public static String decodeJwtContentAsString(String jwt) {
        String encodedContent = OidcCommonUtils.getJwtContentPart(jwt);
        try {
            return base64UrlDecode(encodedContent);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static JsonObject decodeJwtHeaders(String jwt) {
        StringTokenizer tokens = new StringTokenizer(jwt, ".");
        if (!tokens.hasMoreTokens()) {
            return null;
        }
        return decodeAsJsonObject(tokens.nextToken());
    }

    public static String decodeJwtHeadersAsString(String jwt) {
        StringTokenizer tokens = new StringTokenizer(jwt, ".");
        if (!tokens.hasMoreTokens()) {
            return null;
        }
        return base64UrlDecode(tokens.nextToken());
    }

    public static List<String> findRoles(String clientId, Roles rolesConfig, JsonObject json) {
        // If the user configured specific paths - check and enforce the claims at these paths exist
        if (rolesConfig.roleClaimPath().isPresent()) {
            List<String> roles = new LinkedList<>();
            for (String roleClaimPath : rolesConfig.roleClaimPath().get()) {
                roles.addAll(findClaimWithRoles(rolesConfig, roleClaimPath.trim(), json));
            }
            return roles;
        }

        // Check 'groups' next
        List<String> groups = findClaimWithRoles(rolesConfig, Claims.groups.name(), json);
        if (!groups.isEmpty()) {
            return groups;
        } else {
            // Finally, check if this token has been issued by Keycloak.
            // Return an empty or populated list of realm and resource access roles
            List<String> allRoles = new LinkedList<>();
            allRoles.addAll(findClaimWithRoles(rolesConfig, "realm_access/roles", json));
            if (clientId != null) {
                allRoles.addAll(findClaimWithRoles(rolesConfig, "resource_access/" + clientId + "/roles", json));
            }

            return allRoles;
        }

    }

    private static List<String> findClaimWithRoles(Roles rolesConfig, String claimPath, JsonObject json) {
        Object claimValue = findClaimValue(claimPath, json, splitClaimPath(claimPath), 0);

        if (claimValue instanceof JsonArray) {
            return convertJsonArrayToList((JsonArray) claimValue);
        } else if (claimValue != null) {
            String sep = rolesConfig.roleClaimSeparator().isPresent() ? rolesConfig.roleClaimSeparator().get() : " ";
            if (claimValue.toString().isBlank()) {
                return Collections.emptyList();
            }
            return Arrays.asList(claimValue.toString().split(sep));
        } else {
            return Collections.emptyList();
        }
    }

    private static String[] splitClaimPath(String claimPath) {
        return claimPath.indexOf('/') > 0 ? CLAIM_PATH_PATTERN.split(claimPath) : new String[] { claimPath };
    }

    static String findStringClaimValue(String claimPath, JsonObject json) {
        Object value = findClaimValue(claimPath, json, splitClaimPath(claimPath), 0);
        if (value == null) {
            return null;
        }
        if (value instanceof String) {
            return (String) value;
        }
        throw new OIDCException("Claim value at path '" + claimPath + "' is not a string");
    }

    private static Object findClaimValue(String claimPath, JsonObject json, String[] pathArray, int step) {
        Object claimValue = json.getValue(pathArray[step].replace("\"", ""));
        if (claimValue == null) {
            LOG.debugf("No claim exists at the path '%s' at the path segment '%s'", claimPath, pathArray[step]);
        } else if (step + 1 < pathArray.length) {
            if (claimValue instanceof JsonObject) {
                int nextStep = step + 1;
                return findClaimValue(claimPath, (JsonObject) claimValue, pathArray, nextStep);
            } else {
                LOG.debugf("Claim value at the path '%s' is not a json object", claimPath);
            }
        }

        return claimValue;
    }

    private static List<String> convertJsonArrayToList(JsonArray claimValue) {
        List<String> list = new ArrayList<>(claimValue.size());
        for (int i = 0; i < claimValue.size(); i++) {
            String claimValueStr = claimValue.getString(i);
            if (claimValueStr == null || claimValueStr.isBlank()) {
                continue;
            }
            list.add(claimValue.getString(i));
        }
        return list;
    }

    static QuarkusSecurityIdentity validateAndCreateIdentity(Map<String, Object> requestData, TokenCredential credential,
            TenantConfigContext resolvedContext, JsonObject tokenJson, JsonObject rolesJson, UserInfo userInfo,
            TokenIntrospection introspectionResult, TokenAuthenticationRequest request) {

        OidcTenantConfig config = resolvedContext.oidcConfig();
        QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder();
        builder.addCredential(credential);
        AuthorizationCodeTokens codeTokens = (AuthorizationCodeTokens) requestData.get(AuthorizationCodeTokens.class.getName());
        if (codeTokens != null) {
            RefreshToken refreshTokenCredential = new RefreshToken(codeTokens.getRefreshToken());
            builder.addCredential(refreshTokenCredential);
            builder.addCredential(new AccessTokenCredential((String) requestData.get(OidcConstants.ACCESS_TOKEN_VALUE),
                    refreshTokenCredential));
        }
        JsonWebToken jwtPrincipal;
        try {
            JwtClaims jwtClaims = JwtClaims.parse(tokenJson.encode());
            jwtClaims.setClaim(Claims.raw_token.name(), credential.getToken());
            jwtPrincipal = new OidcJwtCallerPrincipal(jwtClaims, credential,
                    config.token().principalClaim().isPresent() ? config.token().principalClaim().get() : null);
        } catch (JsonException e) {
            throw new AuthenticationFailedException(e);
        }
        builder.addAttribute(QUARKUS_IDENTITY_EXPIRE_TIME, jwtPrincipal.getExpirationTime());
        builder.setPrincipal(jwtPrincipal);
        var vertxContext = getRoutingContextAttribute(request);
        setRoutingContextAttribute(builder, vertxContext);
        setOidcProviderClientAttribute(builder, resolvedContext.getOidcProviderClient());
        if (rolesJson != null) {
            setSecurityIdentityRoles(builder, config, rolesJson);
            setSecurityIdentityPermissions(builder, config, rolesJson);
        }
        setSecurityIdentityUserInfo(builder, userInfo);
        setSecurityIdentityIntrospection(builder, introspectionResult);
        setSecurityIdentityConfigMetadata(builder, resolvedContext);
        setBlockingApiAttribute(builder, vertxContext);
        setTenantIdAttribute(builder, config);
        TokenVerificationResult codeFlowAccessTokenResult = (TokenVerificationResult) requestData.get(CODE_ACCESS_TOKEN_RESULT);
        if (codeFlowAccessTokenResult != null) {
            builder.addAttribute(CODE_ACCESS_TOKEN_RESULT, codeFlowAccessTokenResult);
            if (Roles.Source.accesstoken == config.roles().source().orElse(null)
                    || Roles.Source.introspection == config.roles().source().orElse(null)) {
                setIntrospectionScopes(builder, codeFlowAccessTokenResult.introspectionResult());
                if (codeTokens != null && codeTokens.getAccessTokenScope() != null) {
                    addTokenScopesAsPermissions(builder, Arrays.asList(codeTokens.getAccessTokenScope().split(" ")));
                }
            }
        }
        return builder.build();
    }

    static void setIntrospectionScopes(QuarkusSecurityIdentity.Builder builder, TokenIntrospection introspectionResult) {
        if (introspectionResult != null) {
            Set<String> scopes = introspectionResult.getScopes();
            if (scopes != null) {
                builder.addRoles(scopes);
                addTokenScopesAsPermissions(builder, scopes);
            }
        }
    }

    static void setSecurityIdentityPermissions(QuarkusSecurityIdentity.Builder builder, OidcTenantConfig config,
            JsonObject permissionsJson) {
        addTokenScopesAsPermissions(builder, findClaimWithRoles(config.roles(), TOKEN_SCOPE, permissionsJson));
    }

    static void addTokenScopesAsPermissions(Builder builder, Collection<String> scopes) {
        if (scopes != null && !scopes.isEmpty()) {
            for (String scope : scopes) {
                try {
                    builder.addPermissionAsString(scope);
                } catch (IllegalArgumentException e) {
                    LOG.debugf("Token scope '%s' cannot be converted to a permission: %s", scope, e.getMessage());
                }
            }
        }
    }

    public static void setSecurityIdentityRoles(QuarkusSecurityIdentity.Builder builder, OidcTenantConfig config,
            JsonObject rolesJson) {
        String clientId = config.clientId().isPresent() ? config.clientId().get() : null;
        for (String role : findRoles(clientId, config.roles(), rolesJson)) {
            builder.addRole(role);
        }
    }

    public static void setBlockingApiAttribute(QuarkusSecurityIdentity.Builder builder, RoutingContext vertxContext) {
        if (vertxContext != null) {
            builder.addAttribute(AuthenticationRequestContext.class.getName(),
                    vertxContext.get(AuthenticationRequestContext.class.getName()));
        }
    }

    public static void setTenantIdAttribute(QuarkusSecurityIdentity.Builder builder, OidcTenantConfig config) {
        builder.addAttribute(TENANT_ID_ATTRIBUTE, config.tenantId().orElse(DEFAULT_TENANT_ID));
    }

    public static void setRoutingContextAttribute(QuarkusSecurityIdentity.Builder builder, RoutingContext routingContext) {
        builder.addAttribute(RoutingContext.class.getName(), routingContext);
    }

    public static void setOidcProviderClientAttribute(QuarkusSecurityIdentity.Builder builder,
            OidcProviderClient oidcProviderClient) {
        builder.addAttribute(OidcProviderClient.class.getName(), oidcProviderClient);
    }

    public static void setSecurityIdentityUserInfo(QuarkusSecurityIdentity.Builder builder, UserInfo userInfo) {
        if (userInfo != null) {
            builder.addAttribute(USER_INFO_ATTRIBUTE, userInfo);
        }
    }

    public static void setSecurityIdentityIntrospection(Builder builder, TokenIntrospection introspectionResult) {
        if (introspectionResult != null) {
            builder.addAttribute(INTROSPECTION_ATTRIBUTE, introspectionResult);
        }
    }

    public static void setSecurityIdentityConfigMetadata(QuarkusSecurityIdentity.Builder builder,
            TenantConfigContext resolvedContext) {
        if (resolvedContext.provider().client != null) {
            builder.addAttribute(CONFIG_METADATA_ATTRIBUTE, resolvedContext.provider().client.getMetadata());
        }
    }

    public static void validatePrimaryJwtTokenType(Token tokenConfig, JsonObject tokenJson) {
        if (tokenJson.containsKey("typ")) {
            String type = tokenJson.getString("typ");
            if (tokenConfig.tokenType().isPresent() && !tokenConfig.tokenType().get().equals(type)) {
                throw new OIDCException("Invalid token type");
            } else if ("Refresh".equals(type)) {
                // At least check it is not a refresh token issued by Keycloak
                throw new OIDCException("Refresh token can only be used with the refresh token grant");
            }
        }
    }

    static Uni<Void> removeSessionCookie(RoutingContext context, OidcTenantConfig oidcConfig,
            TokenStateManager tokenStateManager) {
        List<String> cookieNames = context.get(SESSION_COOKIE_NAME);
        if (cookieNames != null) {
            LOG.debugf("Remove session cookie names: %s", cookieNames);
            StringBuilder cookieValue = new StringBuilder();
            for (String cookieName : cookieNames) {
                cookieValue.append(removeCookie(context, oidcConfig, cookieName));
            }
            return tokenStateManager.deleteTokens(context, oidcConfig, cookieValue.toString(),
                    deleteTokensRequestContext);
        } else {
            return VOID_UNI;
        }
    }

    public static String removeCookie(RoutingContext context, OidcTenantConfig oidcConfig, String cookieName) {
        ServerCookie cookie = (ServerCookie) context.request().getCookie(cookieName);
        String cookieValue = null;
        if (cookie != null) {
            cookieValue = cookie.getValue();
            removeCookie(context, cookie, oidcConfig);
        }
        return cookieValue;
    }

    static void removeCookie(RoutingContext context, ServerCookie cookie, OidcTenantConfig oidcConfig) {
        if (cookie != null) {
            cookie.setValue("");
            cookie.setMaxAge(0);
            Authentication auth = oidcConfig.authentication();
            setCookiePath(context, auth, cookie);
            if (auth.cookieDomain().isPresent()) {
                cookie.setDomain(auth.cookieDomain().get());
            }

            CookieSameSite sameSite = null;
            if (cookie.getName().startsWith(SESSION_COOKIE_NAME)) {
                sameSite = CookieSameSite.valueOf(oidcConfig.authentication().cookieSameSite().name());
            } else if (cookie.getName().startsWith(STATE_COOKIE_NAME)) {
                sameSite = CookieSameSite.valueOf(oidcConfig.authentication().stateCookieSameSite().name());
            }
            if (CookieSameSite.NONE == sameSite) {
                // browsers may want it if the same site is none
                cookie.setSameSite(sameSite);
                cookie.setSecure(oidcConfig.authentication().cookieForceSecure() || context.request().isSSL());
            }
        }
    }

    static void setCookiePath(RoutingContext context, Authentication auth, ServerCookie cookie) {
        if (auth.cookiePathHeader().isPresent() && context.request().headers().contains(auth.cookiePathHeader().get())) {
            cookie.setPath(context.request().getHeader(auth.cookiePathHeader().get()));
        } else {
            cookie.setPath(auth.cookiePath());
        }
    }

    static OidcTenantConfig resolveUserInfoRequired(OidcTenantConfig oidcConfig, OidcConfigurationMetadata metadata,
            boolean userInfoInjected) {
        if (userInfoInjected && metadata != null && metadata.getUserInfoUri() != null
                && oidcConfig.authentication().userInfoRequired().isEmpty()) {
            return OidcTenantConfig.builder(oidcConfig).authentication().userInfoRequired().end().build();
        }
        return oidcConfig;
    }

    public static byte[] getSha256Digest(String value) throws NoSuchAlgorithmException {
        return getSha256Digest(value, StandardCharsets.UTF_8);
    }

    public static byte[] getSha256Digest(String value, Charset charset) throws NoSuchAlgorithmException {
        return getSha256Digest(value.getBytes(charset));
    }

    public static byte[] getSha256Digest(byte[] value) throws NoSuchAlgorithmException {
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        sha256.update(value);
        return sha256.digest();
    }

    public static String encryptJson(JsonObject json, SecretKey key) throws Exception {
        return encryptString(json.encode(), key);
    }

    public static String encryptString(String jweString, SecretKey key) throws Exception {
        return encryptString(jweString, key, KeyEncryptionAlgorithm.A256GCMKW);
    }

    public static String encryptString(String jweString, Key key, KeyEncryptionAlgorithm algorithm) throws Exception {
        return JweEncrypter.builder(key)
                .keyAlgorithm(algorithm)
                .contentAlgorithm(ContentEncryptionAlgorithm.A256GCM)
                .build()
                .encrypt(jweString);
    }

    public static JsonObject decryptJson(String jweString, Key key) throws Exception {
        return new JsonObject(decryptString(jweString, key));
    }

    public static String decryptString(String jweString, Key key) throws Exception {
        return decryptString(jweString, key, KeyEncryptionAlgorithm.A256GCMKW);
    }

    public static String decryptString(String jweString, Key key, KeyEncryptionAlgorithm algorithm) throws JweException {
        return JweDecrypter.builder(key)
                .keyAlgorithm(algorithm)
                .build()
                .decrypt(jweString);
    }

    public static boolean isFormUrlEncodedRequest(RoutingContext context) {
        String contentType = context.request().getHeader("Content-Type");
        return context.request().method() == HttpMethod.POST
                && contentType != null
                && (contentType.equals(HttpHeaders.APPLICATION_X_WWW_FORM_URLENCODED.toString())
                        || contentType.startsWith(HttpHeaders.APPLICATION_X_WWW_FORM_URLENCODED + ";"));
    }

    public static Uni<MultiMap> getFormUrlEncodedData(RoutingContext context) {
        context.request().setExpectMultipart(true);
        return Uni.createFrom().emitter(new Consumer<UniEmitter<? super MultiMap>>() {
            @Override
            public void accept(UniEmitter<? super MultiMap> t) {
                context.request().endHandler(new Handler<Void>() {
                    @Override
                    public void handle(Void event) {
                        t.complete(context.request().formAttributes());
                    }
                });
                context.request().resume();
            }
        });
    }

    public static String encodeScopes(OidcTenantConfig oidcConfig) {
        return OidcCommonUtils
                .urlEncode(String.join(oidcConfig.authentication().scopeSeparator().orElse(DEFAULT_SCOPE_SEPARATOR),
                        getAllScopes(oidcConfig)));
    }

    public static List<String> getAllScopes(OidcTenantConfig oidcConfig) {
        List<String> oidcConfigScopes = oidcConfig.authentication().scopes().isPresent()
                ? oidcConfig.authentication().scopes().get()
                : Collections.emptyList();
        List<String> scopes = new ArrayList<>(oidcConfigScopes.size() + 1);
        if (oidcConfig.authentication().addOpenidScope().orElse(true)) {
            scopes.add(OidcConstants.OPENID_SCOPE);
        }
        scopes.addAll(oidcConfigScopes);
        // Extra scopes if any
        String extraScopeValue = oidcConfig.authentication().extraParams()
                .get(OidcConstants.TOKEN_SCOPE);
        if (extraScopeValue != null) {
            String[] extraScopes = extraScopeValue.split(COMMA);
            scopes.addAll(List.of(extraScopes));
        }

        return scopes;
    }

    public static boolean isSessionCookie(String cookieName) {
        return cookieName.startsWith(SESSION_COOKIE_NAME)
                && !cookieName.regionMatches(SESSION_COOKIE_NAME.length(), ACCESS_TOKEN_COOKIE_SUFFIX, 0, 3)
                && !cookieName.regionMatches(SESSION_COOKIE_NAME.length(), REFRESH_TOKEN_COOKIE_SUFFIX, 0, 3);
    }

    static String extractBearerToken(RoutingContext context, OidcTenantConfig oidcConfig) {
        if (context.get(EXTRACTED_BEARER_TOKEN) != null) {
            return context.get(EXTRACTED_BEARER_TOKEN);
        }
        final HttpServerRequest request = context.request();
        String header = oidcConfig.token().header().isPresent() ? oidcConfig.token().header().get()
                : HttpHeaders.AUTHORIZATION.toString();
        LOG.debugf("Looking for a token in the %s header", header);
        final String headerValue = request.headers().get(header);

        if (headerValue == null) {
            return null;
        }

        int idx = headerValue.indexOf(' ');
        final String scheme = idx > 0 ? headerValue.substring(0, idx) : null;

        if (scheme != null) {
            LOG.debugf("Authorization scheme: %s", scheme);
        }

        if (scheme == null && !header.equalsIgnoreCase(HttpHeaders.AUTHORIZATION.toString())) {
            return headerValue;
        }

        if (!oidcConfig.token().authorizationScheme().equalsIgnoreCase(scheme)) {
            return null;
        }

        String token = headerValue.substring(idx + 1);

        return token;
    }

    static void storeExtractedBearerToken(RoutingContext context, String token) {
        context.put(EXTRACTED_BEARER_TOKEN, token);
    }

    public static String getTenantIdFromCookie(String cookiePrefix, String cookieName, boolean sessionCookie) {
        return getTenantIdFromCookie(cookiePrefix, cookieName, sessionCookie, null);
    }

    /**
     * Get a tenant id from the session or state cookie name.
     *
     * @param cookiePrefix session or state cookie name prefix, for example, `q_session` or `q_auth`
     * @param cookieName cookie name which has already been checked to start with the cookie prefix
     * @param sessionCookie true if the cookie is a session cookie, false if it is a state cookie
     * @param tenantConfigBean tenant config bean which knows the ids of the default, static and already created dynamic
     *        tenants, can be null in which case only the default tenant id is known
     * @return tenant id
     */
    public static String getTenantIdFromCookie(String cookiePrefix, String cookieName, boolean sessionCookie,
            TenantConfigBean tenantConfigBean) {
        // It has already been checked the cookieName starts with the cookiePrefix
        if (cookieName.length() == cookiePrefix.length()) {
            return OidcUtils.DEFAULT_TENANT_ID;
        } else {
            String suffix = cookieName.substring(cookiePrefix.length() + 1);

            if (sessionCookie && suffix.startsWith(OidcUtils.SESSION_COOKIE_CHUNK_START)) {
                return OidcUtils.DEFAULT_TENANT_ID;
            } else {
                // It can be either a tenant_id, or a tenant_id and cookie suffix property, example, q_session_github or q_session_github_test
                // or it can be a session cookie chunk like q_session_github_chunk_1 in which case the suffix will be github_chunk_1
                // or it can be a state cookie with a state value appended if multiple code flows are allowed, example, q_auth_github_<state>
                int index = suffix.indexOf(UNDERSCORE, 0);
                if (index == -1) {
                    return suffix;
                }
                // The suffix contains an underscore, the tenant id itself may contain underscores too, for example,
                // q_session_a_1 can be a cookie of the tenant `a_1` or a cookie of the tenant `a` with a cookie suffix `1`.
                // Check the candidates ending at each underscore, starting with the whole suffix without the session cookie
                // chunk tail, and prefer the longest known tenant id, for example, for `a_1_chunk_2` check `a_1` and `a`.
                // Cookie names longer than the maximum cookie length are not created by Quarkus and the candidates with
                // more than MAX_TENANT_ID_UNDERSCORES underscores removed are not checked to limit the work done for
                // unexpected cookie names.
                if (tenantConfigBean != null && suffix.length() <= MAX_COOKIE_LENGTH) {
                    int chunkIndex = sessionCookie ? suffix.indexOf(SESSION_COOKIE_CHUNK) : -1;
                    String candidate = chunkIndex == -1 ? suffix : suffix.substring(0, chunkIndex);
                    for (int i = 0; i <= MAX_TENANT_ID_UNDERSCORES; i++) {
                        if (tenantConfigBean.isKnownTenantId(candidate)) {
                            return candidate;
                        }
                        int lastIndex = candidate.lastIndexOf(UNDERSCORE);
                        if (lastIndex == -1) {
                            break;
                        }
                        candidate = candidate.substring(0, lastIndex);
                    }
                }
                // No known tenant id matches, for example, a dynamic tenant has not been created yet after a restart,
                // fall back to the first segment
                return suffix.substring(0, index);
            }
        }
    }

    /**
     * Verify that the tenant id does not start with the id of a web-app or hybrid tenant followed by an underscore,
     * for example, `q_session_a_1` would be resolved to the tenant `a_1` even if it is a cookie of the tenant `a`
     * with a cookie suffix `1`.
     *
     * @param oidcConfig tenant configuration
     * @param tenantConfigBean tenant config bean which knows the static and already created dynamic tenants
     */
    static void verifyTenantId(OidcTenantConfig oidcConfig, TenantConfigBean tenantConfigBean) {
        String tenantId = oidcConfig.tenantId().get();
        // Check the same candidates which getTenantIdFromCookie checks, except for the tenant id itself
        int index = tenantId.lastIndexOf(UNDERSCORE);
        while (index > 0) {
            String shorterTenantId = tenantId.substring(0, index);
            OidcTenantConfig shorterTenantConfig = tenantConfigBean.getTenantConfig(shorterTenantId);
            if (shorterTenantConfig != null && shorterTenantConfig.tenantEnabled() && !isServiceApp(shorterTenantConfig)) {
                throw new ConfigurationException(String.format(
                        "Tenant id '%s' starts with the id of the tenant '%s' followed by '_', the cookies of the tenant '%s'"
                                + " can be resolved to the tenant '%s'. Please change the id of the tenant '%s' or '%s'.",
                        tenantId, shorterTenantId, shorterTenantId, tenantId, shorterTenantId, tenantId));
            }
            index = tenantId.lastIndexOf(UNDERSCORE, index - 1);
        }
    }

    public static boolean cacheUserInfoInIdToken(DefaultTenantConfigResolver resolver, OidcTenantConfig oidcConfig) {

        if (resolver.getUserInfoCache() != null && oidcConfig.allowUserInfoCache()) {
            return false;
        }
        if (oidcConfig.cacheUserInfoInIdtoken().isPresent()) {
            return oidcConfig.cacheUserInfoInIdtoken().get();
        }
        return resolver.getTokenStateManager() instanceof DefaultTokenStateManager
                && oidcConfig.tokenStateManager().encryptionRequired();
    }

    public static ServerCookie createCookie(RoutingContext context, OidcTenantConfig oidcConfig,
            String name, String value, long maxAge) {
        ServerCookie cookie = new CookieImpl(name, value);
        cookie.setHttpOnly(true);
        cookie.setSecure(oidcConfig.authentication().cookieForceSecure() || context.request().isSSL());
        cookie.setMaxAge(maxAge);
        LOG.debugf(name + " cookie 'max-age' parameter is set to %d", maxAge);
        Authentication auth = oidcConfig.authentication();
        OidcUtils.setCookiePath(context, oidcConfig.authentication(), cookie);
        if (auth.cookieDomain().isPresent()) {
            cookie.setDomain(auth.cookieDomain().get());
        }
        context.response().addCookie(cookie);
        return cookie;
    }

    public static SecretKey createSecretKeyFromDigest(String secretKey) {
        try {
            final byte[] secretBytes = secretKey.getBytes(StandardCharsets.UTF_8);
            return new SecretKeySpec(getSha256Digest(secretBytes), "AES");
        } catch (Exception ex) {
            throw new OIDCException(ex);
        }
    }

    public static SecretKey createSecretKeyFromDigest(byte[] secretBytes) {
        try {
            return new SecretKeySpec(getSha256Digest(secretBytes), "AES");
        } catch (Exception ex) {
            throw new OIDCException(ex);
        }
    }

    public static <T extends TokenCredential> T getTokenCredential(SecurityIdentity identity, Class<T> type) {
        T credential = identity.getCredential(type);
        if (credential == null) {
            Map<String, SecurityIdentity> identities = HttpSecurityUtils.getSecurityIdentities(identity);
            if (identities != null) {
                for (String scheme : identities.keySet()) {
                    if (scheme.equalsIgnoreCase(OidcConstants.BEARER_SCHEME)) {
                        return identities.get(scheme).getCredential(type);
                    }
                }
            }
        }
        return credential;
    }

    public static <T> T getAttribute(SecurityIdentity identity, String name) {
        T attribute = identity.getAttribute(name);
        if (attribute == null) {
            Map<String, SecurityIdentity> identities = HttpSecurityUtils.getSecurityIdentities(identity);
            if (identities != null) {
                for (String scheme : identities.keySet()) {
                    if (scheme.equalsIgnoreCase(OidcConstants.BEARER_SCHEME)) {
                        return identities.get(scheme).getAttribute(name);
                    }
                }
            }
        }
        return attribute;
    }

    public static boolean isJwtTokenExpired(String token) {
        JsonObject claims = OidcCommonUtils.decodeJwtContent(token);
        if (claims == null) {
            // It must be an opaque token
            return false;
        }
        Long expiresAt = getJwtExpiresAtClaim(claims);
        if (expiresAt == null) {
            return false;
        }
        final long nowSecs = System.currentTimeMillis() / 1000;
        return nowSecs > expiresAt;
    }

    static Long getJwtExpiresAtClaim(JsonObject claims) {
        if (claims == null || !claims.containsKey(Claims.exp.name())) {
            return null;
        }
        try {
            return claims.getLong(Claims.exp.name());
        } catch (IllegalArgumentException ex) {
            LOG.debug("Refresh JWT expiry claim can not be converted to Long");
            return null;
        }
    }

    public static boolean isApplicationJwtContentType(String ct) {
        if (ct == null) {
            return false;
        }
        ct = ct.trim();
        if (!ct.startsWith(APPLICATION_JWT)) {
            return false;
        }
        if (ct.length() == APPLICATION_JWT.length()) {
            return true;
        }
        String remainder = ct.substring(APPLICATION_JWT.length()).trim();
        return remainder.indexOf(';') == 0;
    }

    public static void setClearSiteData(RoutingContext context, OidcTenantConfig oidcConfig) {
        Set<ClearSiteData> dirs = oidcConfig.logout().clearSiteData().orElse(Set.of());
        if (!dirs.isEmpty()) {
            StringBuilder builder = new StringBuilder();
            for (ClearSiteData dir : dirs) {
                if (!builder.isEmpty()) {
                    builder.append(",");
                }
                builder.append(dir.directive());
            }
            context.response().putHeader(CLEAR_SITE_DATA_HEADER, builder.toString());
        }
    }

    public static Key readDecryptionKey(String decryptionKeyLocation, KeyEncryptionAlgorithm algorithm) throws Exception {
        Key key = null;

        String keyContent = KeyUtils.readKeyContent(decryptionKeyLocation);
        if (keyContent != null) {
            io.smallrye.jwk.JsonWebKeySet keys = KeyUtils.loadJsonWebKeys(keyContent);
            if (keys != null && keys.keys().size() == 1) {
                JsonWebKey jwk = keys.keys().get(0);
                if (jwk instanceof AsymmetricJsonWebKey asymmetricJwk
                        && (jwk.algorithm() == null || jwk.algorithm().equals(algorithm.getAlgorithm()))
                        && (jwk.keyUse() == null || JoseConstants.ENCRYPTION_USE.equals(jwk.keyUse()))) {
                    key = asymmetricJwk.privateKey();
                }
            }
        }
        if (key == null) {
            key = KeyUtils.decodeDecryptionPrivateKey(keyContent, algorithm);
        }
        return key;
    }

    /**
     * Returns the configured ID and access token key decryption algorithm.
     */
    public static KeyEncryptionAlgorithm getTokenDecryptionAlgorithm(Token token, Key decryptionKey) {
        if (token.decryptionAlgorithm().isPresent()) {
            return KeyEncryptionAlgorithm.valueOf(token.decryptionAlgorithm().get().name());
        }
        return decryptionKey instanceof SecretKey ? KeyEncryptionAlgorithm.A256GCMKW : KeyEncryptionAlgorithm.RSA_OAEP;
    }

    public static String decryptToken(TenantConfigContext resolvedContext, String token) {
        if (OidcUtils.isEncryptedToken(token)) {

            Key decryptionKey = resolvedContext.getTokenDecryptionKey();
            if (decryptionKey == null) {
                LOG.error("Token decryption key is not available");
                throw new AuthenticationFailedException();
            }

            KeyEncryptionAlgorithm encryptionAlgorithm = getTokenDecryptionAlgorithm(
                    resolvedContext.oidcConfig().token(), decryptionKey);

            try {
                return OidcUtils.decryptString(token, decryptionKey, encryptionAlgorithm);
            } catch (JweException ex) {
                LOG.warnf("Failed to decrypt a token: %s", ex.getMessage());
            }
        }
        return token;
    }

    public static boolean isDPoPScheme(String authorizationScheme) {
        return OidcConstants.DPOP_SCHEME.equalsIgnoreCase(authorizationScheme);
    }

    public static String getRootPath(String configuredRootPath) {
        // Prepend '/' if it is not present
        String rootPath = OidcCommonUtils.prependSlash(configuredRootPath);
        // Strip trailing '/' if the length is > 1
        if (rootPath.length() > 1 && rootPath.endsWith("/")) {
            rootPath = rootPath.substring(0, rootPath.length() - 1);
        }
        // if it is only '/' then return an empty value
        return "/".equals(rootPath) ? "" : rootPath;
    }

    public static Map<OidcEndpoint.Type, List<OidcRequestFilter>> getOidcRequestFilters(OidcTenantConfig oidcTenantConfig) {
        return OidcCommonUtils.getOidcRequestFilters(getAppliesTo(oidcTenantConfig));
    }

    public static Map<OidcEndpoint.Type, List<OidcResponseFilter>> getOidcResponseFilters(OidcTenantConfig oidcTenantConfig) {
        return OidcCommonUtils.getOidcResponseFilters(getAppliesTo(oidcTenantConfig));
    }

    private static Predicate<Class<?>> getAppliesTo(OidcTenantConfig oidcTenantConfig) {
        return new Predicate<>() {

            private final String tenantId = oidcTenantConfig.tenantId().get();
            private final boolean isBearerTokenAuthentication = OidcUtils.isServiceApp(oidcTenantConfig);
            private final boolean isAuthorizationCodeFlow = OidcUtils.isWebApp(oidcTenantConfig);

            @Override
            public boolean test(Class<?> clazz) {
                var tenantFeature = clazz.getAnnotation(TenantFeature.class);
                if (tenantFeature != null && tenantFeature.value() != null) {
                    boolean found = false;
                    for (String id : tenantFeature.value()) {
                        if (tenantId.equals(id)) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        return false;
                    }
                }
                if (clazz.getAnnotation(BearerTokenAuthentication.class) != null && !isBearerTokenAuthentication) {
                    return false;
                }
                if (clazz.getAnnotation(AuthorizationCodeFlow.class) != null && !isAuthorizationCodeFlow) {
                    return false;
                }
                return true;
            }
        };
    }

    static ServerCookie createSessionCookie(RoutingContext context, OidcTenantConfig oidcConfig,
            String name, String value, long maxAge) {
        ServerCookie cookie = createCookie(context, oidcConfig, name, value, maxAge);
        cookie.setSameSite(CookieSameSite.valueOf(oidcConfig.authentication().cookieSameSite().name()));
        return cookie;
    }

    static void createChunkedCookie(RoutingContext context, OidcTenantConfig oidcConfig, String baseCookieName,
            String cookieValue, long maxAge) {
        String cookiePrefix = baseCookieName + SESSION_COOKIE_CHUNK;
        for (int chunkIndex = 1, currentPos = 0; currentPos < cookieValue.length(); chunkIndex++) {
            // q_session_session_chunk_1, etc
            String nextName = cookiePrefix + chunkIndex;
            int nextPos = currentPos + getMaxCookieValueLength(nextName);
            int nextValueUpperPos = nextPos < cookieValue.length() ? nextPos
                    : cookieValue.length();
            String nextValue = cookieValue.substring(currentPos, nextValueUpperPos);
            LOG.debugf("Creating the %s cookie chunk, size: %d", nextName, nextValue.length());
            createSessionCookie(context, oidcConfig, nextName, nextValue, maxAge);
            currentPos = nextPos;
        }
    }

    static int getMaxCookieValueLength(String cookieName) {
        // The cookie name is included in the cookie size limit, so we need to subtract it from the max length
        return MAX_COOKIE_LENGTH - cookieName.length();
    }

    public static String encryptToken(String token, RoutingContext context, OidcTenantConfig oidcConfig) {
        if (oidcConfig.tokenStateManager().encryptionRequired()) {
            TenantConfigContext configContext = context.get(TenantConfigContext.class.getName());
            try {
                KeyEncryptionAlgorithm encAlgorithm = KeyEncryptionAlgorithm
                        .valueOf(oidcConfig.tokenStateManager().encryptionAlgorithm().name());
                return encryptString(token, configContext.getSessionCookieEncryptionKey(), encAlgorithm);
            } catch (Exception ex) {
                throw new AuthenticationFailedException(ex);
            }
        }
        return token;
    }

    public static String decryptToken(String token, RoutingContext context, OidcTenantConfig oidcConfig) {
        if (oidcConfig.tokenStateManager().encryptionRequired()) {
            TenantConfigContext configContext = context.get(TenantConfigContext.class.getName());
            try {
                KeyEncryptionAlgorithm encAlgorithm = KeyEncryptionAlgorithm
                        .valueOf(oidcConfig.tokenStateManager().encryptionAlgorithm().name());
                return decryptString(token, configContext.getSessionCookieEncryptionKey(), encAlgorithm);
            } catch (Exception ex) {
                throw new AuthenticationFailedException(ex);
            }
        }
        return token;
    }

    public static AuthorizationCodeTokens decryptTokens(RoutingContext context, OidcTenantConfig oidcConfig,
            AuthorizationCodeTokens tokens) {
        AuthorizationCodeTokens newTokens = new AuthorizationCodeTokens();
        if (tokens.getIdToken() != null) {
            newTokens.setIdToken(OidcUtils.decryptToken(tokens.getIdToken(), context, oidcConfig));
        }
        if (tokens.getAccessToken() != null) {
            newTokens.setAccessToken(OidcUtils.decryptToken(tokens.getAccessToken(), context, oidcConfig));
        }
        if (tokens.getRefreshToken() != null) {
            newTokens.setRefreshToken(OidcUtils.decryptToken(tokens.getRefreshToken(), context, oidcConfig));
        }
        newTokens.setAccessTokenScope(tokens.getAccessTokenScope());
        newTokens.setAccessTokenExpiresIn(tokens.getAccessTokenExpiresIn());
        return newTokens;
    }

    public static AuthorizationCodeTokens encryptTokens(RoutingContext context, OidcTenantConfig oidcConfig,
            AuthorizationCodeTokens tokens) {
        AuthorizationCodeTokens newTokens = new AuthorizationCodeTokens();
        if (tokens.getIdToken() != null) {
            newTokens.setIdToken(OidcUtils.encryptToken(tokens.getIdToken(), context, oidcConfig));
        }
        if (tokens.getAccessToken() != null) {
            newTokens.setAccessToken(OidcUtils.encryptToken(tokens.getAccessToken(), context, oidcConfig));
        }
        if (tokens.getRefreshToken() != null) {
            newTokens.setRefreshToken(OidcUtils.encryptToken(tokens.getRefreshToken(), context, oidcConfig));
        }
        newTokens.setAccessTokenScope(tokens.getAccessTokenScope());
        newTokens.setAccessTokenExpiresIn(tokens.getAccessTokenExpiresIn());
        return newTokens;
    }

    static boolean isParEnabled(Authentication authenticationConfig, OidcConfigurationMetadata metadata) {
        var parConfig = authenticationConfig.par();
        if (parConfig.enabled().isPresent()) {
            return parConfig.enabled().get();
        }
        return metadata.isRequirePushedAuthorizationRequests();
    }

    public static String resolveRedirectUriForClientIdMetadata(OidcTenantConfig oidcConfig) {
        String redirectPath = oidcConfig.authentication().redirectPath().get();
        if (URI.create(redirectPath).isAbsolute()) {
            return redirectPath;
        }
        URI clientIdUri = URI.create(oidcConfig.clientId().get());
        String authority = getUriAuthority(clientIdUri);
        if (!redirectPath.startsWith("/")) {
            redirectPath = "/" + redirectPath;
        }
        return authority + redirectPath;
    }

    public static String getUriAuthority(URI uri) {
        return uri.getScheme() + "://" + uri.getAuthority();
    }

    public static AttestationKeyRegistry.AttestationJwtContext initAttestationJwtContext(OidcTenantConfig oidcConfig,
            AttestationKeyRegistry registry, boolean selfAttesting) {
        if (oidcConfig.credentials().attestation().enabled()) {
            try {
                SignatureAlgorithm sigAlg = SignatureAlgorithm
                        .fromAlgorithm(oidcConfig.credentials().attestation().signatureAlgorithm().name());
                String ecCurve = resolveAttestationEcCurve(sigAlg);
                KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("EC");
                keyPairGenerator.initialize(new ECGenParameterSpec(ecCurve));
                // The attestation key pair is only used to self-attest the client: sign the Client Attestation JWT
                // and publish its public key at the attestation JWKS endpoint. Attesters that delegate to a remote
                // attestation service sign the Client Attestation JWT with their own key, so no attestation key pair
                // is generated for them.
                KeyPair attestationKeyPair = selfAttesting ? keyPairGenerator.generateKeyPair() : null;
                // The instance key pair is always required: Quarkus is the Client Instance which signs the
                // proof-of-possession JWT with the instance private key, and its public key is passed to the attester
                // to be embedded in the Client Attestation JWT 'cnf' claim.
                KeyPair instanceKeyPair = keyPairGenerator.generateKeyPair();
                return registry.register(oidcConfig.tenantId().get(), attestationKeyPair, instanceKeyPair,
                        sigAlg, oidcConfig.credentials().jwt().lifespan());
            } catch (Exception ex) {
                throw new RuntimeException("Failed to generate attestation key pairs", ex);
            }
        }
        return null;
    }

    static String resolveAttestationEcCurve(SignatureAlgorithm sigAlg) {
        return switch (sigAlg) {
            case ES256 -> "secp256r1";
            case ES384 -> "secp384r1";
            case ES512 -> "secp521r1";
            default -> throw new RuntimeException(
                    "Unsupported attestation signature algorithm: " + sigAlg
                            + ". Only EC algorithms (ES256, ES384, ES512) are supported");
        };
    }

    static String buildClientAttestationJwt(String clientId,
            AttestationKeyRegistry.AttestationJwtContext ctx) {
        JsonObject cnf = new JsonObject().put("jwk",
                AttestationKeyRegistry.convertPublicKeyToJwk(ctx.instanceKeyPair().getPublic(),
                        ctx.signatureAlgorithm()));
        return Jwt.issuer(clientId)
                .subject(clientId)
                .claim(OidcConstants.CONFIRMATION_CLAIM, cnf.getMap())
                .expiresIn(ctx.lifespan())
                .jws()
                .type(OidcConstants.CLIENT_ATTESTATION_JWT_TYPE)
                .algorithm(ctx.signatureAlgorithm())
                .keyId(ctx.kid())
                .sign((PrivateKey) ctx.attestationKeyPair().getPrivate());
    }

    static String buildClientAttestationPopJwt(String clientId, String audience,
            AttestationKeyRegistry.AttestationJwtContext ctx) {
        return Jwt.issuer(clientId)
                .audience(audience)
                // A new PoP JWT is created for every request, so keep it short-lived
                // irrespective of the attestation JWT lifespan.
                // For self-attestation, attestation and PoP JWTs lifespans are equal.
                .expiresIn(ctx.lifespan())
                .jws()
                .type(OidcConstants.CLIENT_ATTESTATION_POP_JWT_TYPE)
                .algorithm(ctx.signatureAlgorithm())
                .sign((PrivateKey) ctx.instanceKeyPair().getPrivate());
    }
}
