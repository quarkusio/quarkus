package io.quarkus.oidc.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URL;
import java.util.concurrent.TimeUnit;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.oidc.runtime.OidcUtils;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.smallrye.jwt.build.Jwt;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.HttpRequest;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;

/**
 * Two tenants are selected by request path and accept tokens from different issuers.
 * The tenant must be selected for the path that the router runs. A request path with a hidden ".."
 * segment, which Vert.x does not remove, would select the tenant of another path, so such ambiguous
 * paths are rejected with 400 before authentication.
 */
public class OidcTenantPathsAmbiguousPathTest {

    private static final String PUBLIC_KEY = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAlivFI8qB4D0y2jy0CfEqFyy46R0o7S8TKpsx5xbHKoU1VWg6QkQm+ntyIv1p4kE1sPEQO73+HY8+Bzs75XwRTYL1BmR1w8J5hmjVWjc6R2BTBGAYRPFRhor3kpM6ni2SPmNNhurEAHw7TaqszP5eUF/F9+KEBWkwVta+PZ37bwqSE4sCb1soZFrVz/UT/LF4tYpuVYt3YbqToZ3pZOZ9AX2o1GCG3xwOjkc4x0W7ezbQZdC9iftPxVHR8irOijJRRjcPDtA6vPKpzLl6CyYnsIYPd99ltwxTHjr3npfv/3Lw50bAkbT4HeLFxTx4flEoZLKO/g0bAoV2uqBhkA9xnQIDAQAB";

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(TenantRoutes.class)
                    .addAsResource("privateKey.pem")
                    .addAsResource(
                            new StringAsset(
                                    """
                                            quarkus.keycloak.devservices.enabled=false
                                            quarkus.oidc.devservices.enabled=false

                                            quarkus.oidc.adm2.client-id=test
                                            quarkus.oidc.adm2.token.issuer=adm2_issuer
                                            quarkus.oidc.adm2.public-key=%1$s
                                            quarkus.oidc.adm2.tenant-paths=/adm2/*

                                            quarkus.oidc.pub2.client-id=test
                                            quarkus.oidc.pub2.token.issuer=pub2_issuer
                                            quarkus.oidc.pub2.public-key=%1$s
                                            quarkus.oidc.pub2.tenant-paths=/pub2/*

                                            quarkus.oidc.cafe.client-id=test
                                            quarkus.oidc.cafe.token.issuer=cafe_issuer
                                            quarkus.oidc.cafe.public-key=%1$s
                                            quarkus.oidc.cafe.tenant-paths=/café/*

                                            quarkus.http.auth.permission.adm2.paths=/adm2/*
                                            quarkus.http.auth.permission.adm2.policy=authenticated
                                            quarkus.http.auth.permission.pub2.paths=/pub2/*
                                            quarkus.http.auth.permission.pub2.policy=permit
                                            """.formatted(PUBLIC_KEY)),
                            "application.properties"));

    private static WebClient client;

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

    @AfterAll
    public static void closeClient() {
        if (client != null) {
            client.close();
            client = null;
        }
    }

    @Test
    public void testTenantIsSelectedByPath() throws Exception {
        assertResponse("/pub2/x", pub2Token(), 200, "pub2:pub2");
        assertResponse("/pub2/x", null, 200, null);
        assertResponse("/adm2/x", adm2Token(), 200, "adm2:adm2");
        assertResponse("/adm2/x", null, 401, null);
        // the token issuer does not match the adm2 tenant issuer
        assertResponse("/adm2/x", pub2Token(), 401, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/adm2/..;/pub2/x",
            "/adm2/..;x=1/pub2/x",
            "/adm2/%2e%2e;/pub2/x",
            "/adm2/%252e%252e/pub2/x",
            "/adm2/..%5cpub2/x",
            "/adm2/..%2fpub2/x",
    })
    public void testAmbiguousPathMustNotSelectAnotherTenant(String path) throws Exception {
        // The router runs the /adm2/* route while the pub2 tenant would be selected for /pub2/x.
        // The request is rejected before any tenant is selected, with or without a token.
        assertResponse(path, pub2Token(), 400, null);
        assertResponse(path, null, 400, null);
    }

    @Test
    public void testEncodedCharactersDoNotChangeTenant() throws Exception {
        // the tenant is selected on the same path prefix, encoded or not
        assertResponse("/pub2/caf%C3%A9", pub2Token(), 200, "pub2:pub2");
        assertResponse("/adm2/a%20b;x=1", adm2Token(), 200, "adm2:adm2");
        assertResponse("/adm2/a%20b;x=1", pub2Token(), 401, null);
    }

    @Test
    public void testNonAsciiTenantPathSelectsTenant() throws Exception {
        // the router path keeps %C3%A9 encoded, it is decoded once before the tenant is selected on it,
        // so both paths select the cafe tenant
        assertResponse("/caf%C3%A9/x", cafeToken(), 200, "any:cafe");
        assertResponse("/caf%C3%A9/x", null, 200, null);
        // the token issuer does not match the cafe tenant issuer
        assertResponse("/caf%C3%A9/x", pub2Token(), 401, null);
    }

    @Test
    public void testPathsMustSelectSameTenant() throws Exception {
        // the normalized /pub2/hello path selects the pub2 tenant, the /pub2%3Bx/hello path that the router
        // dispatches on selects no tenant, so the request is rejected like when the paths select different tenants
        assertResponse("/pub2%3Bx/hello", pub2Token(), 401, null);
        assertResponse("/pub2%3Bx/hello", null, 401, null);
    }

    private void assertResponse(String path, String token, int expectedStatus, String expectedBody) throws Exception {
        HttpRequest<Buffer> request = getClient().get(url.getPort(), url.getHost(), path);
        if (token != null) {
            request.bearerTokenAuthentication(token);
        }
        HttpResponse<Buffer> response = request.send().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(expectedStatus, response.statusCode(), path);
        if (expectedBody != null) {
            assertEquals(expectedBody, response.bodyAsString(), path);
        }
    }

    private WebClient getClient() {
        if (client == null) {
            client = WebClient.create(vertx);
        }
        return client;
    }

    private static String pub2Token() {
        return Jwt.preferredUserName("alice").issuer("pub2_issuer").sign("/privateKey.pem");
    }

    private static String adm2Token() {
        return Jwt.preferredUserName("alice").issuer("adm2_issuer").sign("/privateKey.pem");
    }

    private static String cafeToken() {
        return Jwt.preferredUserName("alice").issuer("cafe_issuer").sign("/privateKey.pem");
    }

    @ApplicationScoped
    public static class TenantRoutes {
        public void setup(@Observes Router router) {
            router.route("/adm2/*").handler(rc -> rc.response().end("adm2:" + rc.get(OidcUtils.TENANT_ID_ATTRIBUTE)));
            router.route("/pub2/*").handler(rc -> rc.response().end("pub2:" + rc.get(OidcUtils.TENANT_ID_ATTRIBUTE)));
            router.route("/*").handler(rc -> rc.response().end("any:" + rc.get(OidcUtils.TENANT_ID_ATTRIBUTE)));
        }
    }
}
