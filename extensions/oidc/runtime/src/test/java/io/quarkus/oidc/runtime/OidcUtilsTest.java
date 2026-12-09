package io.quarkus.oidc.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.OidcConfigurationMetadata;
import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.oidc.common.runtime.OidcCommonUtils;
import io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import io.vertx.core.http.Cookie;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.http.impl.CookieImpl;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.RoutingContext;

public class OidcUtilsTest {

    @Test
    public void getRoorPath() throws Exception {

        assertEquals("", OidcUtils.getRootPath("/"));
        assertEquals("/root", OidcUtils.getRootPath("/root"));
        assertEquals("/root", OidcUtils.getRootPath("root"));
        assertEquals("/root", OidcUtils.getRootPath("/root/"));
    }

    @Test
    public void testDpopScheme() throws Exception {

        assertTrue(OidcUtils.isDPoPScheme("DPoP"));
        assertTrue(OidcUtils.isDPoPScheme("dpop"));
        assertFalse(OidcUtils.isDPoPScheme("pop"));

    }

    @Test
    public void testGetSingleSessionCookie() throws Exception {

        OidcTenantConfig oidcConfig = OidcTenantConfig.builder().tenantId("test").build();
        Map<String, Object> context = new HashMap<>();
        String sessionCookieValue = OidcUtils.getSessionCookie(context,
                Map.of("q_session_test", new CookieImpl("q_session_test", "tokens")), oidcConfig);
        assertEquals("tokens", sessionCookieValue);
        @SuppressWarnings({ "rawtypes", "unchecked" })
        List<String> names = (List) context.get(OidcUtils.SESSION_COOKIE_NAME);
        assertEquals(1, names.size());
        assertEquals("q_session_test", names.get(0));
    }

    @Test
    public void testGetMultipleSessionCookies() throws Exception {

        OidcTenantConfig oidcConfig = OidcTenantConfig.builder().tenantId("test").build();

        char[] alphabet = "abcdefghijklmnopqrstuvwxyz".toCharArray();

        StringBuilder expectedCookieValue = new StringBuilder();
        Map<String, Cookie> cookies = new HashMap<>();
        for (int i = 0; i < alphabet.length; i++) {
            char[] data = new char[OidcUtils.MAX_COOKIE_LENGTH];
            Arrays.fill(data, alphabet[i]);
            String cookieName = "q_session_test_chunk_" + (i + 1);
            String nextChunk = new String(data);
            expectedCookieValue.append(nextChunk);
            cookies.put(cookieName, new CookieImpl(cookieName, nextChunk));
        }
        String lastChunk = "tokens";
        expectedCookieValue.append(lastChunk);
        String lastCookieName = "q_session_test_chunk_" + (alphabet.length + 1);
        cookies.put(lastCookieName, new CookieImpl(lastCookieName, lastChunk));

        Map<String, Object> context = new HashMap<>();
        String sessionCookieValue = OidcUtils.getSessionCookie(context, cookies, oidcConfig);
        assertEquals(expectedCookieValue.toString(), sessionCookieValue);

        @SuppressWarnings({ "rawtypes", "unchecked" })
        List<String> names = (List) context.get(OidcUtils.SESSION_COOKIE_NAME);
        assertEquals(alphabet.length + 1, names.size());
        for (int i = 0; i < names.size(); i++) {
            assertEquals("q_session_test_chunk_" + (i + 1), names.get(i));
        }
    }

    @Test
    public void testCookieChunkSize() throws Exception {

        OidcTenantConfig oidcConfig = OidcTenantConfig.builder().tenantId("test").build();

        char[] data = new char[OidcUtils.MAX_COOKIE_LENGTH];
        Arrays.fill(data, 'a');
        String cookieName = "q_session_test";
        String expectedCookieValue = new String(data);
        RoutingContext routingContext = Mockito.mock(RoutingContext.class);
        HttpServerRequest request = Mockito.mock(HttpServerRequest.class);
        HttpServerResponse response = Mockito.mock(HttpServerResponse.class);
        List<Cookie> cookies = new ArrayList<>();
        Mockito.when(routingContext.request()).thenReturn(request);
        Mockito.when(routingContext.response()).thenReturn(response);
        Mockito.when(response.addCookie(Mockito.any(Cookie.class))).then(invocation -> {
            Cookie cookie = invocation.getArgument(0);
            cookies.add(cookie);
            return null;
        });
        OidcUtils.createChunkedCookie(routingContext, oidcConfig, cookieName, expectedCookieValue, 1000l);
        assertEquals(2, cookies.size());
        Cookie cookie = cookies.get(0);
        int expectedFirstCookieLength = OidcUtils.MAX_COOKIE_LENGTH - "q_session_test_chunk_1".length();
        assertNotNull(cookie);
        assertEquals("q_session_test_chunk_1", cookie.getName());
        assertEquals(expectedFirstCookieLength, cookie.getValue().length());
        cookie = cookies.get(1);
        assertNotNull(cookie);
        assertEquals("q_session_test_chunk_2", cookie.getName());
        assertEquals(expectedCookieValue.length() - expectedFirstCookieLength, cookie.getValue().length());
    }

    @Test
    public void testGetEmptySessionCookie() {

        OidcTenantConfig oidcConfig = OidcTenantConfig.builder().tenantId("test").build();
        Map<String, Object> context = new HashMap<>();
        // An empty session cookie is a removed cookie which the user agent has not dropped yet
        String sessionCookieValue = OidcUtils.getSessionCookie(context,
                Map.of("q_session_test", new CookieImpl("q_session_test", "")), oidcConfig);
        assertNull(sessionCookieValue);
        // and it is not registered for the removal, the user agent drops it once it has expired
        assertNull(context.get(OidcUtils.SESSION_COOKIE_NAME));
    }

    @Test
    public void testGetEmptySessionCookieChunks() {

        OidcTenantConfig oidcConfig = OidcTenantConfig.builder().tenantId("test").build();
        Map<String, Object> context = new HashMap<>();
        String sessionCookieValue = OidcUtils.getSessionCookie(context,
                Map.of("q_session_test_chunk_1", new CookieImpl("q_session_test_chunk_1", ""),
                        "q_session_test_chunk_2", new CookieImpl("q_session_test_chunk_2", "")),
                oidcConfig);
        assertNull(sessionCookieValue);
        assertNull(context.get(OidcUtils.SESSION_COOKIE_NAME));
    }

    @Test
    public void testGetEmptySessionCookieWithSessionCookieChunks() {

        OidcTenantConfig oidcConfig = OidcTenantConfig.builder().tenantId("test").build();
        Map<String, Object> context = new HashMap<>();
        // An empty session cookie means no session, the session cookie chunks are not checked
        String sessionCookieValue = OidcUtils.getSessionCookie(context,
                Map.of("q_session_test", new CookieImpl("q_session_test", ""),
                        "q_session_test_chunk_1", new CookieImpl("q_session_test_chunk_1", "tok"),
                        "q_session_test_chunk_2", new CookieImpl("q_session_test_chunk_2", "ens")),
                oidcConfig);
        assertNull(sessionCookieValue);
        // and nothing is registered for the removal
        assertNull(context.get(OidcUtils.SESSION_COOKIE_NAME));
    }

    @Test
    public void testGetSessionCookieWithEmptySessionCookieChunk() {

        OidcTenantConfig oidcConfig = OidcTenantConfig.builder().tenantId("test").build();
        Map<String, Object> context = new HashMap<>();
        // The session cookie wins over the chunks
        String sessionCookieValue = OidcUtils.getSessionCookie(context,
                Map.of("q_session_test", new CookieImpl("q_session_test", "tokens"),
                        "q_session_test_chunk_1", new CookieImpl("q_session_test_chunk_1", "")),
                oidcConfig);
        assertEquals("tokens", sessionCookieValue);
        @SuppressWarnings({ "rawtypes", "unchecked" })
        List<String> names = (List) context.get(OidcUtils.SESSION_COOKIE_NAME);
        assertEquals(List.of("q_session_test"), names);
    }

    @Test
    public void testCorrectTokenType() throws Exception {
        OidcTenantConfig config = OidcTenantConfig.builder().token().tokenType("access_token").end().build();
        JsonObject json = new JsonObject();
        json.put("typ", "access_token");
        OidcUtils.validatePrimaryJwtTokenType(config.token(), json);
    }

    @Test
    public void testWrongTokenType() throws Exception {
        OidcTenantConfig config = OidcTenantConfig.builder().token().tokenType("access_token").end().build();
        JsonObject json = new JsonObject();
        json.put("typ", "refresh_token");
        try {
            OidcUtils.validatePrimaryJwtTokenType(config.token(), json);
            fail("Exception expected: wrong token type");
        } catch (OIDCException ex) {
            // expected
        }
    }

    @Test
    public void testKeycloakRefreshTokenType() throws Exception {
        OidcTenantConfig config = OidcTenantConfig.builder().build();
        JsonObject json = new JsonObject();
        json.put("typ", "Refresh");
        try {
            OidcUtils.validatePrimaryJwtTokenType(config.token(), json);
            fail("Exception expected: wrong token type");
        } catch (OIDCException ex) {
            // expected
        }
    }

    @Test
    public void testKeycloakRealmAccessToken() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().build().roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg,
                read(getClass().getResourceAsStream("/tokenKeycloakRealmAccess.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("role1"));
        assertTrue(roles.contains("role2"));
    }

    @Test
    public void testKeycloakRealmAndResourceAccessTokenClient1() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().build().roles();
        List<String> roles = OidcUtils.findRoles("client1", rolesCfg,
                read(getClass().getResourceAsStream("/tokenKeycloakResourceAccess.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("realm1"));
        assertTrue(roles.contains("role1"));
    }

    @Test
    public void testKeycloakRealmAndResourceAccessTokenClient2() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().build().roles();
        List<String> roles = OidcUtils.findRoles("client2", rolesCfg,
                read(getClass().getResourceAsStream("/tokenKeycloakResourceAccess.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("realm1"));
        assertTrue(roles.contains("role2"));
    }

    @Test
    public void testKeycloakRealmAndResourceAccessTokenNullClient() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().build().roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg,
                read(getClass().getResourceAsStream("/tokenKeycloakResourceAccess.json")));
        assertEquals(1, roles.size());
        assertTrue(roles.contains("realm1"));
    }

    @Test
    public void testTokenWithGroups() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().build().roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg, read(getClass().getResourceAsStream("/tokenGroups.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("group1"));
        assertTrue(roles.contains("group2"));
    }

    @Test
    public void testTokenWithCustomRoles() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().roles().roleClaimPath("application_card/embedded/roles").end().build()
                .roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg, read(getClass().getResourceAsStream("/tokenCustomPath.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("r1"));
        assertTrue(roles.contains("r2"));
    }

    @Test
    public void testTokenWithMultipleCustomRolePaths() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().roles()
                .roleClaimPath("application_card/embedded/roles", "application_card/embedded2/roles").end().build().roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg, read(getClass().getResourceAsStream("/tokenCustomPath.json")));
        assertEquals(4, roles.size());
        assertTrue(roles.contains("r1"));
        assertTrue(roles.contains("r2"));
        assertTrue(roles.contains("r5"));
        assertTrue(roles.contains("r6"));
    }

    @Test
    public void testTokenWithCustomNamespacedRoles() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().roles().roleClaimPath("application_card/embedded/\"https://custom/roles\"")
                .end().build().roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg, read(getClass().getResourceAsStream("/tokenCustomPath.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("r3"));
        assertTrue(roles.contains("r4"));
    }

    @Test
    public void testTokenWithCustomNamespacedRolesWithSpaces() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().roles()
                .roleClaimPath(" application_card/embedded/\"https://custom/roles\" ").end().build().roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg, read(getClass().getResourceAsStream("/tokenCustomPath.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("r3"));
        assertTrue(roles.contains("r4"));
    }

    @Test
    public void testTokenWithScope() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().roles().roleClaimPath("scope").end().build().roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg, read(getClass().getResourceAsStream("/tokenScope.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("s1"));
        assertTrue(roles.contains("s2"));
    }

    @Test
    public void testTokenWithCustomScope() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().roles().roleClaimPath("customScope").roleClaimSeparator(",").end().build()
                .roles();
        List<String> roles = OidcUtils.findRoles(null, rolesCfg,
                read(getClass().getResourceAsStream("/tokenCustomScope.json")));
        assertEquals(2, roles.size());
        assertTrue(roles.contains("s1"));
        assertTrue(roles.contains("s2"));
    }

    @Test
    public void testTokenWithCustomRolesWrongPath() throws Exception {
        var rolesCfg = OidcTenantConfig.builder().roles().roleClaimPath("application-card/embedded/roles").end().build()
                .roles();
        InputStream is = getClass().getResourceAsStream("/tokenCustomPath.json");
        List<String> roles = OidcUtils.findRoles(null, rolesCfg, read(is));
        assertEquals(0, roles.size());
    }

    @Test
    public void testTokenIsOpaque() throws Exception {
        assertTrue(OidcUtils.isOpaqueToken("123"));
        assertTrue(OidcUtils.isOpaqueToken("1.23"));
        assertTrue(OidcUtils.isOpaqueToken("1.2.3"));
        assertFalse(OidcUtils.isOpaqueToken(jwt()));
    }

    @Test
    public void testDecodeOpaqueTokenAsJwt() throws Exception {
        assertNull(OidcCommonUtils.decodeJwtContent("123"));
        assertNull(OidcCommonUtils.decodeJwtContent("1.23"));
        assertNull(OidcCommonUtils.decodeJwtContent("1.2.3"));
    }

    @Test
    public void testDecodeJwt() throws Exception {
        String jwt = jwt();
        assertNull(OidcCommonUtils.decodeJwtContent(jwt + ".4"));
        JsonObject json = OidcCommonUtils.decodeJwtContent(jwt);
        assertTrue(json.containsKey("iat"));
        assertTrue(json.containsKey("exp"));
        assertTrue(json.containsKey("jti"));
    }

    private static String jwt() {
        final byte[] keyBytes = "AyM1SysPpbyDfgZld3umj1qzKObwVMkoqQ-EstJQLr_T-1qS0gZH75aKtMN3Yj0iPS4hcgUuTwjAzZr1Z9CAow"
                .getBytes(StandardCharsets.UTF_8);
        SecretKey key = new SecretKeySpec(keyBytes, 0, keyBytes.length, "HMACSHA256");
        return Jwt.claims().sign(key);
    }

    @Test
    public void testEncodeScopesOpenidAdded() throws Exception {
        OidcTenantConfig config = OidcTenantConfig.builder().build();
        assertEquals("openid", OidcUtils.encodeScopes(config));
    }

    @Test
    public void testEncodeScopesOpenidNotAdded() throws Exception {
        OidcTenantConfig config = OidcTenantConfig.builder().authentication().addOpenidScope(false).end().build();
        assertEquals("", OidcUtils.encodeScopes(config));
    }

    @Test
    public void testEncodeAllScopes() throws Exception {
        OidcTenantConfig config = OidcTenantConfig.builder()
                .authentication().scopes(List.of("a:1", "b:2")).extraParams(Map.of("scope", "c,d")).end()
                .build();
        assertEquals("openid+a%3A1+b%3A2+c+d", OidcUtils.encodeScopes(config));
    }

    @Test
    public void testEncodeAllScopesWithCustomSeparator() throws Exception {
        OidcTenantConfig config = OidcTenantConfig.builder()
                .authentication().scopeSeparator(",").scopes(List.of("a:1", "b:2")).extraParams(Map.of("scope", "c,d")).end()
                .build();
        assertEquals("openid%2Ca%3A1%2Cb%3A2%2Cc%2Cd", OidcUtils.encodeScopes(config));
    }

    @Test
    public void testSessionCookieCheck() throws Exception {
        assertTrue(OidcUtils.isSessionCookie(OidcUtils.SESSION_COOKIE_NAME));
        assertTrue(OidcUtils.isSessionCookie(OidcUtils.SESSION_COOKIE_NAME + "_tenant1"));
        assertFalse(OidcUtils.isSessionCookie(OidcUtils.SESSION_AT_COOKIE_NAME));
        assertFalse(OidcUtils.isSessionCookie(OidcUtils.SESSION_AT_COOKIE_NAME + "_tenant1"));
        assertFalse(OidcUtils.isSessionCookie(OidcUtils.SESSION_RT_COOKIE_NAME));
        assertFalse(OidcUtils.isSessionCookie(OidcUtils.SESSION_RT_COOKIE_NAME + "_tenant1"));

        assertFalse(OidcUtils.isSessionCookie(OidcUtils.SESSION_AT_COOKIE_NAME + "1"));
    }

    @Test
    public void testGetSessionCookieTenantId() throws Exception {
        assertEquals(OidcUtils.DEFAULT_TENANT_ID,
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session", true));
        assertEquals(OidcUtils.DEFAULT_TENANT_ID,
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_chunk_1", true));
        assertEquals("a", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a", true));
        assertEquals("a", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_chunk_1", true));
        // tenant id with an underscore is not known, the first segment is assumed to be a tenant id
        assertEquals("a", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1", true));
    }

    @Test
    public void testGetSessionCookieTenantIdWithOverlappingTenantIds() throws Exception {
        TenantConfigBean tenantIds = knownTenantIds("a", "a_1", "a_1_b");

        assertEquals(OidcUtils.DEFAULT_TENANT_ID,
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session", true, tenantIds));
        assertEquals(OidcUtils.DEFAULT_TENANT_ID,
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_chunk_1", true, tenantIds));
        // default tenant with a cookie suffix
        assertEquals(OidcUtils.DEFAULT_TENANT_ID,
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_Default_test", true, tenantIds));

        assertEquals("a", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a", true, tenantIds));
        assertEquals("a",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_chunk_1", true, tenantIds));
        // tenant `a` with a cookie suffix `test`
        assertEquals("a",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_test", true, tenantIds));

        assertEquals("a_1", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1", true, tenantIds));
        assertEquals("a_1",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_chunk_1", true, tenantIds));
        // tenant `a_1` with a cookie suffix `test`
        assertEquals("a_1",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_test", true, tenantIds));

        assertEquals("a_1_b",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_b", true, tenantIds));
        assertEquals("a_1_b",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_b_chunk_2", true, tenantIds));

        // `a_1_c` is not a known tenant, so it must be the tenant `a_1` with a cookie suffix `c`
        assertEquals("a_1",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_c", true, tenantIds));
        // `ab` is not a known tenant, so it is a tenant id which has not been created yet
        assertEquals("ab", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_ab", true, tenantIds));
        assertEquals("ab",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_ab_chunk_1", true, tenantIds));
    }

    @Test
    public void testGetStateCookieTenantIdWithOverlappingTenantIds() throws Exception {
        TenantConfigBean tenantIds = knownTenantIds("a", "a_1");
        String state = UUID.randomUUID().toString();

        assertEquals(OidcUtils.DEFAULT_TENANT_ID,
                OidcUtils.getTenantIdFromCookie(OidcUtils.STATE_COOKIE_NAME, "q_auth", false, tenantIds));
        // default tenant, multiple code flows are allowed
        assertEquals(OidcUtils.DEFAULT_TENANT_ID,
                OidcUtils.getTenantIdFromCookie(OidcUtils.STATE_COOKIE_NAME, "q_auth_Default_" + state, false, tenantIds));

        assertEquals("a", OidcUtils.getTenantIdFromCookie(OidcUtils.STATE_COOKIE_NAME, "q_auth_a", false, tenantIds));
        assertEquals("a",
                OidcUtils.getTenantIdFromCookie(OidcUtils.STATE_COOKIE_NAME, "q_auth_a_" + state, false, tenantIds));

        assertEquals("a_1", OidcUtils.getTenantIdFromCookie(OidcUtils.STATE_COOKIE_NAME, "q_auth_a_1", false, tenantIds));
        assertEquals("a_1",
                OidcUtils.getTenantIdFromCookie(OidcUtils.STATE_COOKIE_NAME, "q_auth_a_1_" + state, false, tenantIds));
    }

    @Test
    public void testGetSessionCookieTenantIdSkipsChunkCandidates() throws Exception {
        // the `_chunk_N` tail is removed before the candidates are checked, so neither `a_1_chunk_2` nor `a_1_chunk`
        // is considered even though tenants with such ids exist
        TenantConfigBean tenantIds = knownTenantIds("a_1", "a_1_chunk", "a_1_chunk_2");
        assertEquals("a_1",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_chunk_2", true, tenantIds));
        // the chunk tail is only removed from the session cookie names
        assertEquals("a_1_chunk_2",
                OidcUtils.getTenantIdFromCookie(OidcUtils.STATE_COOKIE_NAME, "q_auth_a_1_chunk_2", false, tenantIds));
    }

    @Test
    public void testGetSessionCookieTenantIdLimits() throws Exception {
        TenantConfigBean tenantIds = knownTenantIds("a_1");

        // the candidates with up to MAX_TENANT_ID_UNDERSCORES underscores removed are checked, so the cookie suffix
        // following the tenant id can have up to 5 underscores
        assertEquals("a_1", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_b_c_d_e_f", true,
                tenantIds));
        assertEquals("a", OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_a_1_b_c_d_e_f_g", true,
                tenantIds));

        // the candidates of the cookie names longer than the maximum cookie length are not checked
        String longSuffix = "a_1_" + "b".repeat(OidcUtils.MAX_COOKIE_LENGTH);
        assertEquals("a",
                OidcUtils.getTenantIdFromCookie(OidcUtils.SESSION_COOKIE_NAME, "q_session_" + longSuffix, true, tenantIds));
    }

    @Test
    public void testVerifyTenantId() throws Exception {
        TenantConfigBean tenants = tenants(webApp("a"), tenant("b", ApplicationType.SERVICE),
                tenant("c", ApplicationType.HYBRID), OidcTenantConfig.builder(webApp("d")).tenantEnabled(false).build());

        // no underscore or no tenant with the shorter id
        OidcUtils.verifyTenantId(webApp("a"), tenants);
        OidcUtils.verifyTenantId(webApp("a1"), tenants);
        OidcUtils.verifyTenantId(webApp("e_1"), tenants);
        OidcUtils.verifyTenantId(webApp("_a"), tenants);
        // service and disabled tenants have no cookies
        OidcUtils.verifyTenantId(webApp("b_1"), tenants);
        OidcUtils.verifyTenantId(webApp("d_1"), tenants);

        // the cookies of the web-app tenant `a` can be resolved to the tenant `a_1`, whatever its type
        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcUtils.verifyTenantId(webApp("a_1"), tenants));
        assertTrue(ex.getMessage().contains("Tenant id 'a_1' starts with the id of the tenant 'a' followed by '_'"),
                ex.getMessage());
        assertThrows(ConfigurationException.class,
                () -> OidcUtils.verifyTenantId(tenant("a_1", ApplicationType.SERVICE), tenants));
        // all the shorter ids are checked
        ex = assertThrows(ConfigurationException.class, () -> OidcUtils.verifyTenantId(webApp("a_1_b"), tenants));
        assertTrue(ex.getMessage().contains("Tenant id 'a_1_b' starts with the id of the tenant 'a' followed by '_'"),
                ex.getMessage());
        // hybrid tenants have cookies too
        assertThrows(ConfigurationException.class, () -> OidcUtils.verifyTenantId(webApp("c_1"), tenants));
    }

    private static OidcTenantConfig webApp(String tenantId) {
        return tenant(tenantId, ApplicationType.WEB_APP);
    }

    private static OidcTenantConfig tenant(String tenantId, ApplicationType applicationType) {
        return OidcTenantConfig.builder().tenantId(tenantId).applicationType(applicationType).build();
    }

    private static TenantConfigBean tenants(OidcTenantConfig... tenants) {
        TenantConfigBean tenantConfigBean = Mockito.mock(TenantConfigBean.class);
        for (OidcTenantConfig tenant : tenants) {
            Mockito.when(tenantConfigBean.getTenantConfig(tenant.tenantId().get())).thenReturn(tenant);
        }
        return tenantConfigBean;
    }

    private static TenantConfigBean knownTenantIds(String... tenantIds) {
        TenantConfigBean tenantConfigBean = Mockito.mock(TenantConfigBean.class);
        for (String tenantId : tenantIds) {
            Mockito.when(tenantConfigBean.isKnownTenantId(tenantId)).thenReturn(true);
        }
        return tenantConfigBean;
    }

    public static JsonObject read(InputStream input) throws IOException {
        try (BufferedReader buffer = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            return new JsonObject(buffer.lines().collect(Collectors.joining("\n")));
        }
    }

    @Test
    public void testFindStringClaimValueFlat() {
        JsonObject json = new JsonObject().put("name", "johndoe");
        assertEquals("johndoe", OidcUtils.findStringClaimValue("name", json));
    }

    @Test
    public void testFindStringClaimValueNested() {
        JsonObject json = new JsonObject()
                .put("metadata", new JsonObject().put("name", "johndoe"));
        assertEquals("johndoe", OidcUtils.findStringClaimValue("metadata/name", json));
    }

    @Test
    public void testFindStringClaimValueDeeplyNested() {
        JsonObject json = new JsonObject()
                .put("a", new JsonObject()
                        .put("b", new JsonObject()
                                .put("c", "deep")));
        assertEquals("deep", OidcUtils.findStringClaimValue("a/b/c", json));
    }

    @Test
    public void testFindStringClaimValueMissingPath() {
        JsonObject json = new JsonObject().put("metadata", new JsonObject().put("name", "johndoe"));
        assertNull(OidcUtils.findStringClaimValue("metadata/missing", json));
    }

    @Test
    public void testFindStringClaimValueNonString() {
        JsonObject json = new JsonObject()
                .put("metadata", new JsonObject().put("count", 42));
        try {
            OidcUtils.findStringClaimValue("metadata/count", json);
            fail("Expected OIDCException for non-string claim value");
        } catch (OIDCException ex) {
            // expected
        }
    }

    @Test
    public void testJwtContentTypeCheck() {
        assertTrue(OidcUtils.isApplicationJwtContentType("application/jwt"));
        assertTrue(OidcUtils.isApplicationJwtContentType(" application/jwt "));
        assertTrue(OidcUtils.isApplicationJwtContentType("application/jwt;charset=UTF-8"));
        assertTrue(OidcUtils.isApplicationJwtContentType(" application/jwt ; charset=UTF-8"));
        assertFalse(OidcUtils.isApplicationJwtContentType(" application/jwt-custom"));
        assertFalse(OidcUtils.isApplicationJwtContentType(" application/json"));
        assertFalse(OidcUtils.isApplicationJwtContentType(null));
    }

    @Test
    public void testAttestationRejectsRS256() {
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> OidcUtils.resolveAttestationEcCurve(SignatureAlgorithm.RS256));
        assertTrue(ex.getMessage().contains("Only EC algorithms (ES256, ES384, ES512) are supported"));
    }

    @Test
    public void testAttestationAcceptsEcCurves() {
        assertEquals("secp256r1", OidcUtils.resolveAttestationEcCurve(SignatureAlgorithm.ES256));
        assertEquals("secp384r1", OidcUtils.resolveAttestationEcCurve(SignatureAlgorithm.ES384));
        assertEquals("secp521r1", OidcUtils.resolveAttestationEcCurve(SignatureAlgorithm.ES512));
    }

    @Test
    public void testResolveUserInfoRequiredByProviderMetadata() {
        OidcConfigurationMetadata metadata = new OidcConfigurationMetadata(
                new JsonObject().put("userinfo_endpoint", "https://server/userinfo"));
        OidcTenantConfig config = OidcTenantConfig.authServerUrl("https://server").build();

        // UserInfo is required when it is injected and the OpenID Provider supports it
        OidcTenantConfig resolved = OidcUtils.resolveUserInfoRequired(config, metadata, true);
        assertTrue(resolved.authentication().userInfoRequired().orElseThrow());
        assertEquals("https://server", resolved.authServerUrl().orElseThrow());
        // the tenant configuration is not modified
        assertTrue(config.authentication().userInfoRequired().isEmpty());

        // UserInfo is not injected
        assertSame(config, OidcUtils.resolveUserInfoRequired(config, metadata, false));
        // the OpenID Provider does not support UserInfo
        assertSame(config, OidcUtils.resolveUserInfoRequired(config, new OidcConfigurationMetadata(new JsonObject()), true));
        assertSame(config, OidcUtils.resolveUserInfoRequired(config, null, true));
        // the tenant configuration takes priority
        OidcTenantConfig userInfoDisabled = OidcTenantConfig.authServerUrl("https://server")
                .authentication().userInfoRequired(false).end().build();
        assertSame(userInfoDisabled, OidcUtils.resolveUserInfoRequired(userInfoDisabled, metadata, true));
        OidcTenantConfig userInfoEnabled = OidcTenantConfig.authServerUrl("https://server")
                .authentication().userInfoRequired().end().build();
        assertSame(userInfoEnabled, OidcUtils.resolveUserInfoRequired(userInfoEnabled, metadata, true));
    }

    @Test
    public void testStateCookieEncryptionRequired() throws Exception {
        // required by default
        assertTrue(OidcUtils.isStateCookieEncryptionRequired(
                OidcTenantConfig.authServerUrl("https://server").build()));

        // disabled
        assertFalse(OidcUtils.isStateCookieEncryptionRequired(
                OidcTenantConfig.authServerUrl("https://server")
                        .authentication().stateCookieEncryptionRequired(false).end().build()));
        assertFalse(OidcUtils.isStateCookieEncryptionRequired(
                OidcTenantConfig.authServerUrl("https://server")
                        .authentication().stateCookieEncryptionRequired(false).pkceRequired(false).nonceRequired(false).end()
                        .build()));

        // disabling it has no impact if PKCE is required
        assertTrue(OidcUtils.isStateCookieEncryptionRequired(
                OidcTenantConfig.authServerUrl("https://server")
                        .authentication().stateCookieEncryptionRequired(false).pkceRequired().end().build()));

        // disabling it has no impact if nonce is required
        assertTrue(OidcUtils.isStateCookieEncryptionRequired(
                OidcTenantConfig.authServerUrl("https://server")
                        .authentication().stateCookieEncryptionRequired(false).nonceRequired().end().build()));

        // disabling it has no impact if both PKCE and nonce are required
        assertTrue(OidcUtils.isStateCookieEncryptionRequired(
                OidcTenantConfig.authServerUrl("https://server")
                        .authentication().stateCookieEncryptionRequired(false).pkceRequired().nonceRequired().end()
                        .build()));
    }
}
