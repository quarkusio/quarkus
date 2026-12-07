package io.quarkus.oidc.common.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.util.Base64;
import java.util.Map;
import java.util.StringTokenizer;

import org.junit.jupiter.api.Test;

import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfig.Credentials.Secret.Method;
import io.quarkus.oidc.common.runtime.config.OidcClientCommonConfigBuilder.CredentialsBuilder;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.vertx.core.MultiMap;
import io.vertx.core.json.JsonObject;

public class OidcCommonUtilsTest {

    @Test
    public void testMaskAuthorizationBasicScheme() throws Exception {
        MultiMap headers = MultiMap.caseInsensitiveMultiMap().set("Authorization", "Basic base64encoded");

        MultiMap maskedHeaders = OidcCommonUtils.maskAuthorizationHeader(headers);
        assertEquals("Basic ...", maskedHeaders.get("Authorization"));

        assertEquals("Basic base64encoded", headers.get("Authorization"));
    }

    @Test
    public void testMaskAuthorizationBearerScheme() throws Exception {
        MultiMap headers = MultiMap.caseInsensitiveMultiMap().set("authorization", "Bearer token");

        MultiMap maskedHeaders = OidcCommonUtils.maskAuthorizationHeader(headers);
        assertEquals("Bearer ...", maskedHeaders.get("Authorization"));

        assertEquals("Bearer token", headers.get("Authorization"));
    }

    @Test
    public void testMaskAuthorizationWithoutScheme() throws Exception {
        MultiMap headers = MultiMap.caseInsensitiveMultiMap().set("Authorization", "API-Key");

        MultiMap maskedHeaders = OidcCommonUtils.maskAuthorizationHeader(headers);
        assertEquals("...", maskedHeaders.get("Authorization"));

        assertEquals("API-Key", headers.get("Authorization"));
    }

    @Test
    public void testMaskClientSecretFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("client_secret", "secret");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("client_secret"));

        assertEquals("secret", form.get("client_secret"));
    }

    @Test
    public void testMaskClientAssertionFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("client_assertion", "ey.token.signature");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("client_assertion"));

        assertEquals("ey.token.signature", form.get("client_assertion"));
    }

    @Test
    public void testMaskJwtBearerGrantAssertionFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("assertion", "ey.token.signature");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("assertion"));

        assertEquals("ey.token.signature", form.get("assertion"));
    }

    @Test
    public void testMaskExchangeGrantSubjectTokenFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("subject_token", "ey.token.signature");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("subject_token"));

        assertEquals("ey.token.signature", form.get("subject_token"));
    }

    @Test
    public void testMaskPasswordGrantPasswordFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("password", "secret");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("password"));

        assertEquals("secret", form.get("password"));
    }

    @Test
    public void testMaskRefreshTokenFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("refresh_token", "rt");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("refresh_token"));

        assertEquals("rt", form.get("refresh_token"));
    }

    @Test
    public void testMaskAuthorizationCodeFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("code", "somecode");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("code"));

        assertEquals("somecode", form.get("code"));
    }

    @Test
    public void testMaskPkceCodeVerifierFormData() throws Exception {
        MultiMap form = MultiMap.caseInsensitiveMultiMap().set("code_verifier", "somecode");

        MultiMap maskedForm = OidcCommonUtils.maskFormData(form);
        assertEquals("...", maskedForm.get("code_verifier"));

        assertEquals("somecode", form.get("code_verifier"));
    }

    @Test
    public void testMaskJsonTokensResponse() throws Exception {
        JsonObject json = new JsonObject()
                .put("access_token", "at").put("refresh_token", "rt").put("id_token", "id");

        JsonObject maskedJson = OidcCommonUtils.maskJsonTokens(json);
        assertEquals("...", maskedJson.getString("access_token"));
        assertEquals("...", maskedJson.getString("refresh_token"));
        assertEquals("...", maskedJson.getString("id_token"));

        assertEquals("at", json.getString("access_token"));
        assertEquals("rt", json.getString("refresh_token"));
        assertEquals("id", json.getString("id_token"));

    }

    @Test
    public void testJwtTokenWithScope() throws Exception {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.jwt.claims.scope", "read,write"));
        PrivateKey key = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate();
        String jwt = OidcCommonUtils.signJwtWithKey(cfg, "http://some.service.com", key);
        JsonObject json = decodeJwtContent(jwt);
        String scope = json.getString("scope");
        assertEquals("read,write", scope);
        assertEquals("http://some.service.com", json.getString("aud"));
    }

    @Test
    public void testSignWithAudience() throws Exception {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.jwt.audience", "https://server.example.com"));

        PrivateKey key = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate();
        String jwt = OidcCommonUtils.signJwtWithKey(cfg, "http://localhost", key);
        JsonObject json = decodeJwtContent(jwt);
        assertEquals("https://server.example.com", json.getString("aud"));
    }

    @Test
    public void testSignWithAudienceRemoveTrailingSlash() throws Exception {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.jwt.audience", "https://server.example.com/"));

        PrivateKey key = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate();
        String jwt = OidcCommonUtils.signJwtWithKey(cfg, "http://localhost", key);
        JsonObject json = decodeJwtContent(jwt);
        assertEquals("https://server.example.com", json.getString("aud"));
    }

    @Test
    public void testSignWithAudienceKeepTrailingSlash() throws Exception {
        OidcClientCommonConfig cfg = createConfig(Map.of(
                "credentials.jwt.audience", "https://server.example.com/",
                "credentials.jwt.keep-audience-trailing-slash", "true"));

        PrivateKey key = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate();
        String jwt = OidcCommonUtils.signJwtWithKey(cfg, "http://localhost", key);
        JsonObject json = decodeJwtContent(jwt);
        assertEquals("https://server.example.com/", json.getString("aud"));
    }

    @Test
    public void testSecretAndClientSecretAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.secret", "secret1", "credentials.client-secret.value", "secret2"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("mutually exclusive"));
    }

    @Test
    public void testClientSecretValueAndJwtSecretAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.client-secret.value", "secret", "credentials.jwt.secret", "jwt-secret"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT secret"));
    }

    @Test
    public void testSecretAndJwtSecretProviderAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.secret", "secret", "credentials.jwt.secret-provider.key", "vault-jwt-secret"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT secret"));
    }

    @Test
    public void testClientSecretValueAndJwtSecretProviderAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.client-secret.value", "secret", "credentials.jwt.secret-provider.key", "vault-jwt-secret"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT secret"));
    }

    @Test
    public void testClientSecretProviderAndJwtSecretAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.client-secret.provider.key", "vault-key", "credentials.jwt.secret", "jwt-secret"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT secret"));
    }

    @Test
    public void testClientSecretProviderAndJwtSecretProviderAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.client-secret.provider.key", "vault-key",
                "credentials.jwt.secret-provider.key", "vault-jwt-secret"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT secret"));
    }

    @Test
    public void testClientSecretAndJwtKeyFileAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.client-secret.value", "secret", "credentials.jwt.key-file", "privateKey.pem"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT key"));
    }

    @Test
    public void testClientSecretAndJwtKeyAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.secret", "secret", "credentials.jwt.key", "pem-key-content"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT key"));
    }

    @Test
    public void testClientSecretAndJwtKeyStoreAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.client-secret.value", "secret", "credentials.jwt.key-store-file", "keystore.jks"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT key"));
    }

    @Test
    public void testClientSecretProviderAndJwtKeyFileAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.client-secret.provider.key", "vault-key", "credentials.jwt.key-file", "privateKey.pem"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("JWT key"));
    }

    @Test
    public void testJwtKeyAndKeyFileAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.key", "pem-key-content", "credentials.jwt.key-file", "privateKey.pem"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("credentials.jwt.key"));
        assertTrue(ex.getMessage().contains("credentials.jwt.key-file"));
    }

    @Test
    public void testJwtKeyAndKeyStoreAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.key", "pem-key-content", "credentials.jwt.key-store-file", "keystore.jks"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("credentials.jwt.key"));
        assertTrue(ex.getMessage().contains("credentials.jwt.key-store-file"));
    }

    @Test
    public void testJwtKeyFileAndKeyStoreAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.key-file", "privateKey.pem", "credentials.jwt.key-store-file", "keystore.jks"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("credentials.jwt.key-file"));
        assertTrue(ex.getMessage().contains("credentials.jwt.key-store-file"));
    }

    @Test
    public void testAllThreeJwtKeyPropertiesAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.jwt.key", "pem-key-content", "credentials.jwt.key-file",
                "privateKey.pem", "credentials.jwt.key-store-file", "keystore.jks"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("credentials.jwt.key"));
    }

    @Test
    public void testJwtSecretAndJwtKeyAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.secret", "jwt-secret", "credentials.jwt.key", "pem-key-content"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("JWT secret"));
        assertTrue(ex.getMessage().contains("JWT private key"));
    }

    @Test
    public void testJwtSecretAndJwtKeyFileAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.secret", "jwt-secret", "credentials.jwt.key-file", "privateKey.pem"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("JWT secret"));
        assertTrue(ex.getMessage().contains("JWT private key"));
    }

    @Test
    public void testJwtSecretProviderAndJwtKeyStoreAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.jwt.secret-provider.key", "vault-jwt-secret",
                "credentials.jwt.key-store-file", "keystore.jks"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("JWT secret"));
        assertTrue(ex.getMessage().contains("JWT private key"));
    }

    @Test
    public void testClientSecretAndJwtBearerAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.client-secret.value", "secret", "credentials.jwt.source", "BEARER"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("jwt.source=bearer"));
    }

    @Test
    public void testClientSecretAndJwtSpiffeAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.secret", "secret", "credentials.jwt.source", "SPIFFE_JWT"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("jwt.source=spiffe_jwt"));
    }

    @Test
    public void testJwtKeyFileAndJwtBearerAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.key-file", "privateKey.pem", "credentials.jwt.source", "BEARER"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("JWT private key"));
        assertTrue(ex.getMessage().contains("jwt.source=bearer"));
    }

    @Test
    public void testJwtKeyStoreAndJwtSpiffeAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.key-store-file", "keystore.jks", "credentials.jwt.source", "SPIFFE_JWT"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("JWT private key"));
        assertTrue(ex.getMessage().contains("jwt.source=spiffe_jwt"));
    }

    @Test
    public void testJwtSecretAndJwtBearerAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.secret", "jwt-secret", "credentials.jwt.source", "BEARER"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("JWT secret"));
        assertTrue(ex.getMessage().contains("jwt.source=bearer"));
    }

    @Test
    public void testJwtSecretProviderAndJwtSpiffeAreMutuallyExclusive() {
        OidcClientCommonConfig cfg = createConfig(
                Map.of("credentials.jwt.secret-provider.key", "vault-jwt-secret", "credentials.jwt.source", "SPIFFE_JWT"));

        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, false));
        assertTrue(ex.getMessage().contains("JWT secret"));
        assertTrue(ex.getMessage().contains("jwt.source=spiffe_jwt"));
    }

    @Test
    public void testClientSecretAndJwtBearerGrantAssertionAreValid() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.secret", "secret", "credentials.jwt.source", "BEARER",
                "credentials.jwt.assertion", "true"));
        // the JWT bearer token is a grant assertion, the client secret authenticates the client
        OidcCommonUtils.verifyCommonConfiguration(cfg, false, false);
    }

    @Test
    public void testClientSecretAndJwtSpiffeGrantAssertionAreValid() {
        // the token path avoids the SPIFFE client bean lookup which requires a running CDI container
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.secret", "secret", "credentials.jwt.source", "SPIFFE_JWT",
                "credentials.jwt.token-path", "/var/run/secrets/svid.jwt", "credentials.jwt.assertion", "true"));
        OidcCommonUtils.verifyCommonConfiguration(cfg, false, false);
    }

    @Test
    public void testClientSecretAndJwtBearerGrantAssertionAreMutuallyExclusiveForServer() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.secret", "secret", "credentials.jwt.source", "BEARER",
                "credentials.jwt.assertion", "true"));
        // the grant assertion is not supported by the OIDC server configuration
        ConfigurationException ex = assertThrows(ConfigurationException.class,
                () -> OidcCommonUtils.verifyCommonConfiguration(cfg, false, true));
        assertTrue(ex.getMessage().contains("client secret"));
        assertTrue(ex.getMessage().contains("jwt.source=bearer"));
    }

    @Test
    public void testSingleClientSecretIsValid() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.client-secret.value", "secret"));
        OidcCommonUtils.verifyCommonConfiguration(cfg, false, false);
    }

    @Test
    public void testSingleJwtKeyFileIsValid() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.jwt.key-file", "privateKey.pem"));
        OidcCommonUtils.verifyCommonConfiguration(cfg, false, false);
    }

    @Test
    public void testSingleJwtSecretIsValid() {
        OidcClientCommonConfig cfg = createConfig(Map.of("credentials.jwt.secret", "jwt-secret"));
        OidcCommonUtils.verifyCommonConfiguration(cfg, false, false);
    }

    private static OidcClientCommonConfig createConfig(Map<String, String> properties) {
        var configBuilder = new SmallRyeConfigBuilder()
                .addDiscoveredConverters()
                .withMapping(OidcClientCommonConfig.class)
                .withDefaultValue("client-id", "client");
        properties.forEach(configBuilder::withDefaultValue);
        return configBuilder.build().getConfigMapping(OidcClientCommonConfig.class);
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

    @Test
    public void testDecodeJwtContentWithNoParts() {
        // An empty or delimiter-only bearer token has zero StringTokenizer tokens.
        // These used to throw NoSuchElementException out of getJwtContentPart, which
        // escaped BearerAuthenticationMechanism as a non-AuthenticationFailedException
        // and surfaced as HTTP 500 instead of a 401 challenge.
        assertNull(OidcCommonUtils.decodeJwtContent(""));
        assertNull(OidcCommonUtils.decodeJwtContent("."));
        assertNull(OidcCommonUtils.decodeJwtContent(".."));
        assertNull(OidcCommonUtils.decodeJwtContent("..."));
        assertNull(OidcCommonUtils.decodeJwtContent("...."));
    }

    @Test
    public void testGetJwtContentPartWithNoParts() {
        assertNull(OidcCommonUtils.getJwtContentPart(""));
        assertNull(OidcCommonUtils.getJwtContentPart("."));
        assertNull(OidcCommonUtils.getJwtContentPart(".."));
        assertNull(OidcCommonUtils.getJwtContentPart("..."));
    }

    @Test
    public void testGetJwtContentPartStillRejectsWrongPartCounts() {
        // Regression guard: the new zero-token check must not change how tokens
        // with the wrong number of parts are treated.
        assertNull(OidcCommonUtils.getJwtContentPart("onlyonepart"));
        assertNull(OidcCommonUtils.getJwtContentPart("two.parts"));
        assertNull(OidcCommonUtils.getJwtContentPart("a.b.c.d"));
        assertEquals("b", OidcCommonUtils.getJwtContentPart("a.b.c"));
    }

    private static JsonObject decodeAsJsonObject(String encodedContent) {
        try {
            return new JsonObject(base64UrlDecode(encodedContent));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    @Test
    public void testClientSecretBasicSchemeValueEncodesClientIdAndSecret() {
        String value = OidcCommonUtils.clientSecretBasicSchemeValue("my client", "ab+c/d=%:&");

        assertEquals("Basic " + base64Encode("my+client:ab%2Bc%2Fd%3D%25%3A%26"), value);
    }

    @Test
    public void testClientSecretBasicSchemeValueLeavesUnreservedCharacters() {
        String value = OidcCommonUtils.clientSecretBasicSchemeValue("quarkus-app", "s3cret_value.1");

        assertEquals("Basic " + base64Encode("quarkus-app:s3cret_value.1"), value);
    }

    @Test
    public void testBasicSchemeValueIsNotEncoded() {
        String value = OidcCommonUtils.basicSchemeValue("user", "ab+c");

        assertEquals("Basic " + base64Encode("user:ab+c"), value);
    }

    @Test
    public void testClientSecretBasicAuthSendsSecretAsConfiguredByDefault() {
        OidcClientCommonConfig.Credentials creds = new CredentialsBuilder<>().clientSecret("ab+c").build();

        assertTrue(OidcCommonUtils.isClientSecretBasicAuthRequired(creds));
        assertEquals("Basic " + base64Encode("app:ab+c"), OidcCommonUtils.clientSecretBasicAuth(creds, "app", "ab+c"));
    }

    @Test
    public void testClientSecretBasicUrlEncodedEncodesClientIdAndSecret() {
        OidcClientCommonConfig.Credentials creds = new CredentialsBuilder<>()
                .clientSecret("ab+c", Method.BASIC_URL_ENCODED).build();

        assertTrue(OidcCommonUtils.isClientSecretBasicAuthRequired(creds));
        assertEquals("Basic " + base64Encode("app:ab%2Bc"), OidcCommonUtils.clientSecretBasicAuth(creds, "app", "ab+c"));
    }

    private static String base64Encode(String content) {
        return Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8));
    }

    private static String base64UrlDecode(String encodedContent) {
        return new String(Base64.getUrlDecoder().decode(encodedContent), StandardCharsets.UTF_8);
    }
}
