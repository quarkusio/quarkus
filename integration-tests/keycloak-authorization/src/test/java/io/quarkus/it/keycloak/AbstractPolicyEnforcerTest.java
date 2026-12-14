package io.quarkus.it.keycloak;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.net.URL;
import java.time.Duration;

import org.awaitility.Awaitility;
import org.hamcrest.Matchers;
import org.htmlunit.FailingHttpStatusCodeException;
import org.htmlunit.SilentCssErrorHandler;
import org.htmlunit.WebResponse;
import org.htmlunit.html.HtmlForm;
import org.htmlunit.html.HtmlPage;
import org.htmlunit.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.RestAssured;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.WebClient;

/**
 * @author <a href="mailto:psilva@redhat.com">Pedro Igor</a>
 */
public abstract class AbstractPolicyEnforcerTest {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    @TestHTTPResource
    URL url;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    static Vertx vertx = Vertx.vertx();
    static WebClient client = WebClient.create(vertx);

    @AfterAll
    public static void closeVertxClient() {
        if (client != null) {
            client.close();
            client = null;
        }
        if (vertx != null) {
            vertx.close().toCompletionStage().toCompletableFuture().join();
            vertx = null;
        }
    }

    @Test
    public void testUserHasAdminRoleServiceTenant() {
        assureGetPath("/api-permission-tenant", 403, getAccessToken("alice"), null);
        assureGetPath("//api-permission-tenant", 403, getAccessToken("alice"), null);

        assureGetPath("/api-permission-tenant", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api-permission-tenant", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api-permission-tenant", 200, getAccessToken("admin"), "Permission Resource Tenant");
        assureGetPath("//api-permission-tenant", 200, getAccessToken("admin"), "Permission Resource Tenant");
    }

    @Test
    public void testUserHasAdminRoleServiceTenantWithMatrix() {
        assureGetPath("/api-permission-tenant;", 403, getAccessToken("alice"), null);
        assureGetPath("//api-permission-tenant;", 403, getAccessToken("alice"), null);
        assureGetPath("/api-permission-tenant;a", 403, getAccessToken("alice"), null);
        assureGetPath("//api-permission-tenant;a", 403, getAccessToken("alice"), null);

        assureGetPath("/api-permission-tenant;", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api-permission-tenant;", 403, getAccessToken("jdoe"), null);
        assureGetPath("/api-permission-tenant;a", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api-permission-tenant;a", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api-permission-tenant;", 200, getAccessToken("admin"), "Permission Resource Tenant");
        assureGetPath("//api-permission-tenant;", 200, getAccessToken("admin"), "Permission Resource Tenant");
        assureGetPath("/api-permission-tenant;a", 200, getAccessToken("admin"), "Permission Resource Tenant");
        assureGetPath("//api-permission-tenant;a", 200, getAccessToken("admin"), "Permission Resource Tenant");
    }

    @Test
    public void testUserHasAdminRoleServiceTenantWithEncodedMatrix() {
        // GHSA-qcxp-gm7m-4j5v: the normalized path selects the api-permission-tenant tenant, but the request path
        // with an encoded semicolon %3B selects no tenant, so all users get 401 before the policy enforcer runs.
        // testUserHasRoleConfidentialWithEncodedMatrix covers the %3B normalization in the policy enforcer.
        assureGetPath("/api-permission-tenant%3B", 401, getAccessToken("alice"), null);
        assureGetPath("/api-permission-tenant%3Ba", 401, getAccessToken("alice"), null);

        assureGetPath("/api-permission-tenant%3B", 401, getAccessToken("jdoe"), null);
        assureGetPath("/api-permission-tenant%3Ba", 401, getAccessToken("jdoe"), null);

        assureGetPath("/api-permission-tenant%3B", 401, getAccessToken("admin"), null);
        assureGetPath("/api-permission-tenant%3Ba", 401, getAccessToken("admin"), null);
    }

    @Test
    public void testUserHasSuperUserRoleWebTenant() throws Exception {
        testWebAppTenantAllowed("alice", "/api-permission-webapp");
        testWebAppTenantForbidden("admin", "/api-permission-webapp");
        testWebAppTenantForbidden("jdoe", "/api-permission-webapp");
    }

    @Test
    public void testUserHasSuperUserRoleWebTenantWithMatrix() throws Exception {
        testWebAppTenantAllowed("alice", "/api-permission-webapp;a=b");
        testWebAppTenantForbidden("admin", "/api-permission-webapp;a=b");
        testWebAppTenantForbidden("jdoe", "/api-permission-webapp;a=b");
    }

    private void testWebAppTenantAllowed(String user, String path) throws Exception {
        Awaitility.await().atMost(REQUEST_TIMEOUT).untilAsserted(() -> assertTokenStateCount(0));
        try (final org.htmlunit.WebClient webClient = createWebClient()) {
            HtmlPage page = webClient.getPage("http://localhost:8081" + path);

            assertEquals("Sign in to quarkus", page.getTitleText());

            HtmlForm loginForm = page.getForms().get(0);

            loginForm.getInputByName("username").setValueAttribute(user);
            loginForm.getInputByName("password").setValueAttribute(user);
            WebResponse response = loginForm.getButtonByName("login").click().getWebResponse();
            assertEquals(200, response.getStatusCode());
            assertTrue(response.getContentAsString().contains("Permission Resource WebApp"));

            // Token is encrypted in the cookie
            Cookie cookie = webClient.getCookieManager().getCookie("q_session_api-permission-webapp");
            assureGetPathWithCookie("/api-permission-webapp", cookie, 200, null, "Permission Resource WebApp");
            assureGetPathWithCookie("//api-permission-webapp", cookie, 200, null, "Permission Resource WebApp");

            webClient.getCookieManager().clearCookies();
            Awaitility.await().atMost(REQUEST_TIMEOUT).untilAsserted(() -> assertTokenStateCount(1));
        }
    }

    private void testWebAppTenantForbidden(String user, String path) throws Exception {
        try (final org.htmlunit.WebClient webClient = createWebClient()) {
            HtmlPage page = webClient.getPage("http://localhost:8081" + path);

            assertEquals("Sign in to quarkus", page.getTitleText());

            HtmlForm loginForm = page.getForms().get(0);

            loginForm.getInputByName("username").setValueAttribute(user);
            loginForm.getInputByName("password").setValueAttribute(user);
            try {
                loginForm.getButtonByName("login").click();
                fail("403 status error is expected");
            } catch (FailingHttpStatusCodeException ex) {
                assertEquals(403, ex.getStatusCode());
            }

            // Token is encrypted in the cookie
            Cookie cookie = webClient.getCookieManager().getCookie("q_session_api-permission-webapp");
            assureGetPathWithCookie("/api-permission-webapp", cookie, 403, null, null);
            assureGetPathWithCookie("//api-permission-webapp", cookie, 403, null, null);

            webClient.getCookieManager().clearCookies();
        }
    }

    private org.htmlunit.WebClient createWebClient() {
        org.htmlunit.WebClient webClient = new org.htmlunit.WebClient();
        webClient.setCssErrorHandler(new SilentCssErrorHandler());
        return webClient;
    }

    @Test
    public void testUserHasRoleConfidential() {
        assureGetPath("/api/permission", 403, getAccessToken("alice"), null);
        assureGetPath("//api/permission", 403, getAccessToken("alice"), null);

        assureGetPath("/api/permission", 200, getAccessToken("jdoe"), "Permission Resource");
        assureGetPath("//api/permission", 200, getAccessToken("jdoe"), "Permission Resource");

        assureGetPath("/api/permission/scope?scope=write", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api/permission/scope?scope=write", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api/permission/annotation/scope-write", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api/permission/annotation/scope-write", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api/permission/scope?scope=read", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api/permission/scope?scope=read", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api/permission", 403, getAccessToken("admin"), null);
        assureGetPath("//api/permission", 403, getAccessToken("admin"), null);

        assureGetPath("/api/permission/entitlements", 200, getAccessToken("admin"), null);
        assureGetPath("//api/permission/entitlements", 200, getAccessToken("admin"), null);
    }

    @Test
    public void testUserHasRoleConfidentialWithMatrix() {
        assureGetPath("/api;/permission;", 403, getAccessToken("alice"), null);
        assureGetPath("//api;/permission;", 403, getAccessToken("alice"), null);

        assureGetPath("/api;a/permission;a", 403, getAccessToken("alice"), null);
        assureGetPath("//api;a/permission;a", 403, getAccessToken("alice"), null);

        assureGetPath("/api;/permission;", 200, getAccessToken("jdoe"), "Permission Resource");
        assureGetPath("//api;/permission;", 200, getAccessToken("jdoe"), "Permission Resource");

        assureGetPath("/api;a/permission;a", 200, getAccessToken("jdoe"), "Permission Resource");
        assureGetPath("//api;a/permission;a", 200, getAccessToken("jdoe"), "Permission Resource");

        assureGetPath("/api;/permission;/scope;?scope=write", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;/permission;/scope;?scope=write", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;a/permission;a/scope;a?scope=write", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;a/permission;a/scope;a?scope=write", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;/permission;/annotation;/scope-write;", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;/permission;/annotation;/scope-write;", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;a/permission;a/annotation;a/scope-write;a", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;a/permission;a/annotation;a/scope-write;a", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;/permission;/scope;?scope=read", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;/permission;/scope;?scope=read", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api;a/permission;a/scope;a?scope=read", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;a/permission;a/scope;a?scope=read", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api;/permission;", 403, getAccessToken("admin"), null);
        assureGetPath("//api;/permission;", 403, getAccessToken("admin"), null);

        assureGetPath("/api;a/permission;a", 403, getAccessToken("admin"), null);
        assureGetPath("//api;a/permission;a", 403, getAccessToken("admin"), null);

        assureGetPath("/api;/permission;/entitlements;", 200, getAccessToken("admin"), null);
        assureGetPath("//api;/permission;/entitlements;", 200, getAccessToken("admin"), null);

        assureGetPath("/api;a/permission;a/entitlements;a", 200, getAccessToken("admin"), null);
        assureGetPath("//api;a/permission;a/entitlements;a", 200, getAccessToken("admin"), null);
    }

    @Test
    public void testUserHasRoleConfidentialWithEncodedMatrix() {
        // GHSA-qcxp-gm7m-4j5v: encoded semicolon %3B in multi-segment paths.
        // The policy enforcer denies paths with an encoded semicolon, so authorized users get 403 too,
        // instead of a 404 from the router rejecting the encoded path.
        assureGetPath("/api%3B/permission%3B", 403, getAccessToken("alice"), null);
        assureGetPath("/api%3Ba/permission%3Ba", 403, getAccessToken("alice"), null);

        assureGetPath("/api%3B/permission%3B", 403, getAccessToken("jdoe"), null);
        assureGetPath("/api%3Ba/permission%3Ba", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api%3B/permission%3B", 403, getAccessToken("admin"), null);
        assureGetPath("/api%3Ba/permission%3Ba", 403, getAccessToken("admin"), null);
    }

    @Test
    public void testEncodedSlashInMatrixParamMustNotBypassPolicyEnforcer() {
        // %2F at the start of the matrix value decodes to /, immediately exiting matrix mode.
        // ../.. traverse from /api/permission up to /api, and /public matches DISABLED.
        // An encoded slash combined with matrix parameters is an ambiguous path, rejected with 400
        // before authentication and authorization.
        assureGetPath("/api/permission;x=%2F..%2Fpublic", 400, null, null);
        assureGetPath("/api/permission;x=%2F..%2Fpublic", 400, getAccessToken("alice"), null);
        assureGetPath("/api/permission;x=%2F..%2Fpublic", 400, getAccessToken("jdoe"), null);

        // Double-encoded variant: %252F -> %2F -> / across two decode passes
        assureGetPath("/api/permission;x=%252F..%252Fpublic", 400, null, null);
        assureGetPath("/api/permission;x=%252F..%252Fpublic", 400, getAccessToken("alice"), null);
        assureGetPath("/api/permission;x=%252F..%252Fpublic", 400, getAccessToken("jdoe"), null);
    }

    @Test
    public void testEncodedSlashInPathSegmentMustNotBypassPolicyEnforcer() {
        // Encoded slash in path segments (not matrix params) exercises the
        // decoded slash path in KeycloakPolicyEnforcerAuthorizer
        // (anonymous path) and VertxHttpFacade.getRelativePath() (authenticated path).

        // Anonymous: decoded path /api/permission matches ENFORCING → deny
        assureGetPath("/api%2Fpermission", 401, null, null);

        // alice lacks the 'Permission Resource' permission → 403
        assureGetPath("/api%2Fpermission", 403, getAccessToken("alice"), null);

        // jdoe has permission; enforcer permits via decoded path, router rejects encoded path → 404
        assureGetPath("/api%2Fpermission", 404, getAccessToken("jdoe"), null);
    }

    @Test
    public void testAmbiguousPathMustNotBypassPolicyEnforcer() {
        // /api2/* is ENFORCING and the "API" resource has no permissions, so nobody can access it.
        assureGetPath("/api2/wildcard/x", 401, null, null);
        assureGetPath("/api2/wildcard/x", 403, getAccessToken("alice"), null);

        // Vert.x removes plain ".." segments, so these paths hide ".." with a matrix parameter, double
        // encoding, or an encoded slash or backslash. The policy enforcer would check /api/public (DISABLED)
        // while Quarkus REST runs /api2/wildcard/{path:.*}. Such ambiguous paths are rejected with 400
        // before authentication and authorization.
        String[] paths = {
                "/api2/wildcard/..;/..;/api/public",
                "/api2/wildcard/..;x=1/..;x=1/api/public",
                "/api2/wildcard/%2e%2e;/%2e%2e;/api/public",
                "/api2/wildcard/%252e%252e/%252e%252e/api/public",
                "/api2/wildcard/..%5c..%5capi/public",
                "/api2/wildcard/..%2f..%2fapi/public",
        };
        for (String path : paths) {
            assureGetPath(path, 400, null, null);
            assureGetPath(path, 400, getAccessToken("alice"), null);
        }
    }

    @Test
    public void testAmbiguousPathMustNotReuseAnotherResourcePermission() {
        // jdoe can access /api/permission but not /api2/*.
        assureGetPath("/api/permission", 200, getAccessToken("jdoe"), "Permission Resource");
        assureGetPath("/api2/wildcard/x", 403, getAccessToken("jdoe"), null);

        // The policy enforcer would check /api/permission, which jdoe can access, while Quarkus REST runs
        // /api2/wildcard/{path:.*}, which jdoe must not access. Such ambiguous paths are rejected with 400.
        String[] paths = {
                "/api2/wildcard/..;/..;/api/permission",
                "/api2/wildcard/..;x=1/..;x=1/api/permission",
                "/api2/wildcard/%2e%2e;/%2e%2e;/api/permission",
                "/api2/wildcard/%252e%252e/%252e%252e/api/permission",
                "/api2/wildcard/..%5c..%5capi/permission",
                "/api2/wildcard/..%2f..%2fapi/permission",
        };
        for (String path : paths) {
            assureGetPath(path, 400, getAccessToken("jdoe"), null);
        }
    }

    @Test
    public void testEncodedSemicolonMustNotBypassPolicyEnforcer() {
        // /api2/* is ENFORCING and /api2/public is DISABLED. Quarkus REST matches templates on the encoded
        // path, so /api2/public%3Bx runs /api2/{name} with name=public;x, while the policy enforcer must not
        // check the normalized /api2/public and permit the request.
        assureGetPath("/api2/x", 401, null, null);
        assureGetPath("/api2/public", 200, null, "name:public");

        // encoded semicolon: normalizePath() decodes it and strips the matrix parameter, and the policy enforcer
        // path matcher does the same, so the request is denied
        assureGetPath("/api2/public%3Bx", 401, null, null);
        assureGetPath("/api2/public%3Bx", 403, getAccessToken("alice"), null);
        // double encoding: normalizePath() decodes twice, Quarkus REST decodes once
        assureGetPath("/api2/publi%2563", 401, null, null);
        assureGetPath("/api2/publi%2563", 403, getAccessToken("alice"), null);
    }

    @Test
    public void testRequestParameterAsClaim() {
        assureGetPath("/api/permission/claim-protected?grant=true", 200, getAccessToken("alice"),
                "Claim Protected Resource");

        assureGetPath("/api/permission/claim-protected?grant=false", 403, getAccessToken("alice"), null);
        assureGetPath("//api/permission/claim-protected?grant=false", 403, getAccessToken("alice"), null);

        assureGetPath("/api/permission/claim-protected", 403, getAccessToken("alice"), null);
        assureGetPath("//api/permission/claim-protected", 403, getAccessToken("alice"), null);
    }

    @Test
    public void testRequestParameterAsClaimWithMatrix() {
        assureGetPath("/api;/permission;/claim-protected;?grant=true", 200, getAccessToken("alice"),
                "Claim Protected Resource");

        assureGetPath("/api;/permission;/claim-protected;?grant=false", 403, getAccessToken("alice"), null);
        assureGetPath("//api;/permission;/claim-protected;?grant=false", 403, getAccessToken("alice"), null);

        assureGetPath("/api;/permission;/claim-protected;", 403, getAccessToken("alice"), null);
        assureGetPath("//api;/permission;/claim-protected;", 403, getAccessToken("alice"), null);

        assureGetPath("/api;a/permission;a/claim-protected;a?grant=true", 200, getAccessToken("alice"),
                "Claim Protected Resource");

        assureGetPath("/api;a/permission;a/claim-protected;a?grant=false", 403, getAccessToken("alice"), null);
        assureGetPath("//api;a/permission;a/claim-protected;a?grant=false", 403, getAccessToken("alice"), null);

        assureGetPath("/api;a/permission;a/claim-protected;a", 403, getAccessToken("alice"), null);
        assureGetPath("//api;a/permission;a/claim-protected;a", 403, getAccessToken("alice"), null);
    }

    @Test
    public void testHttpResponseFromExternalServiceAsClaim() {
        assureGetPath("/api/permission/http-response-claim-protected", 200, getAccessToken("alice"), null);
        assureGetPath("//api/permission/http-response-claim-protected", 200, getAccessToken("alice"), null);

        assureGetPath("/api/permission/http-response-claim-protected", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api/permission/http-response-claim-protected", 403, getAccessToken("jdoe"), null);
    }

    @Test
    public void testHttpResponseFromExternalServiceAsClaimWithMatrix() {
        assureGetPath("/api;/permission;/http-response-claim-protected;", 200, getAccessToken("alice"), null);
        assureGetPath("//api;/permission;/http-response-claim-protected;", 200, getAccessToken("alice"), null);

        assureGetPath("/api;/permission;/http-response-claim-protected;", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;/permission;/http-response-claim-protected;", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;a/permission;a/http-response-claim-protected;a", 200, getAccessToken("alice"), null);
        assureGetPath("//api;a/permission;a/http-response-claim-protected;a", 200, getAccessToken("alice"), null);

        assureGetPath("/api;a/permission;a/http-response-claim-protected;a", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;a/permission;a/http-response-claim-protected;a", 403, getAccessToken("jdoe"), null);
    }

    @Test
    public void testBodyClaim() {
        assurePostPath("/api/permission/body-claim", "{\"from-body\": \"grant\"}", 200, getAccessToken("alice"),
                "Body Claim Protected Resource");
    }

    @Test
    public void testBodyClaimWithMatrix() {
        assurePostPath("/api;/permission;/body-claim;", "{\"from-body\": \"grant\"}", 200, getAccessToken("alice"),
                "Body Claim Protected Resource");
        assurePostPath("/api;a/permission;a/body-claim;a", "{\"from-body\": \"grant\"}", 200, getAccessToken("alice"),
                "Body Claim Protected Resource");
    }

    @Test
    public void testPublicResource() {
        assureGetPath("/api/public", 204, null, null);
    }

    @Test
    public void testPublicResourceWithEnforcingPolicy() {
        assureGetPath("/api/public-enforcing", 401, null, null);
        assureGetPath("//api/public-enforcing", 401, null, null);
    }

    @Test
    public void testPublicResourceWithEnforcingPolicyWithMatrix() {
        assureGetPath("/api;/public-enforcing;", 401, null, null);
        assureGetPath("//api;/public-enforcing;", 401, null, null);
        assureGetPath("/api;a/public-enforcing;a", 401, null, null);
        assureGetPath("//api;a/public-enforcing;a", 401, null, null);
    }

    @Test
    public void testPublicResourceWithEnforcingPolicyAndToken() {
        assureGetPath("/api/public-enforcing", 403, getAccessToken("alice"), null);
        assureGetPath("//api/public-enforcing", 403, getAccessToken("alice"), null);
    }

    @Test
    public void testPublicResourceWithEnforcingPolicyAndTokenWithMatrix() {
        assureGetPath("/api;/public-enforcing;", 403, getAccessToken("alice"), null);
        assureGetPath("//api;/public-enforcing;", 403, getAccessToken("alice"), null);
        assureGetPath("/api;a/public-enforcing;a", 403, getAccessToken("alice"), null);
        assureGetPath("//api;a/public-enforcing;a", 403, getAccessToken("alice"), null);
    }

    @Test
    public void testPublicResourceWithDisabledPolicyAndToken() {
        assureGetPath("/api/public-token", 204, getAccessToken("alice"), null);
    }

    @Test
    public void testPublicResourceWithDisabledPolicyAndTokenWithMatrix() {
        assureGetPath("/api;/public-token;", 204, getAccessToken("alice"), null);
        assureGetPath("//api;/public-token;", 204, getAccessToken("alice"), null);
        assureGetPath("/api;a/public-token;a", 204, getAccessToken("alice"), null);
        assureGetPath("//api;a/public-token;a", 204, getAccessToken("alice"), null);
    }

    @Test
    public void testPathConfigurationPrecedenceWhenPathCacheNotDefined() {
        assureGetPath("/api2/resource", 401, null, null);
        assureGetPath("//api2/resource", 401, null, null);

        assureGetPath("/hello", 404, null, null);
        assureGetPath("//hello", 404, null, null);

        assureGetPath("/", 404, null, null);
        assureGetPath("//", 400, null, null);
    }

    @Test
    public void testPathConfigurationPrecedenceWhenPathCacheNotDefinedWithMatrix() {
        assureGetPath("/api2;/resource;", 401, null, null);
        assureGetPath("//api2;/resource;", 401, null, null);

        assureGetPath("/hello;", 404, null, null);
        assureGetPath("//hello;", 404, null, null);

        assureGetPath("/;", 404, null, null);
        assureGetPath("//;", 404, null, null);

        assureGetPath("/api2;a/resource;a", 401, null, null);
        assureGetPath("//api2;a/resource;a", 401, null, null);

        assureGetPath("/hello;a", 404, null, null);
        assureGetPath("//hello;a", 404, null, null);

        assureGetPath("/;a", 404, null, null);
        assureGetPath("//;a", 404, null, null);
    }

    @Test
    public void testPermissionScopes() {
        // 'jdoe' has scope 'read' and 'read' is required
        assureGetPath("/api/permission/scopes/standard-way", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api/permission/scopes/standard-way", 200, getAccessToken("jdoe"), "read");

        // 'jdoe' has scope 'read' while 'write' is required
        assureGetPath("/api/permission/scopes/standard-way-denied", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api/permission/scopes/standard-way-denied", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api/permission/scopes/programmatic-way", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api/permission/scopes/programmatic-way", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api/permission/scopes/programmatic-way-denied", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api/permission/scopes/programmatic-way-denied", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api/permission/scopes/annotation-way", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api/permission/scopes/annotation-way", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api/permission/scopes/annotation-way-denied", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api/permission/scopes/annotation-way-denied", 403, getAccessToken("jdoe"), null);
    }

    @Test
    public void testPermissionScopesWithMatrix() {
        // 'jdoe' has scope 'read' and 'read' is required
        assureGetPath("/api;/permission;/scopes;/standard-way;", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;/permission;/scopes;/standard-way;", 200, getAccessToken("jdoe"), "read");

        // 'jdoe' has scope 'read' while 'write' is required
        assureGetPath("/api;/permission;/scopes;/standard-way-denied;", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;/permission;/scopes;/standard-way-denied;", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;/permission;/scopes;/programmatic-way;", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;/permission;/scopes;/programmatic-way;", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api;/permission;/scopes;/programmatic-way-denied;", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;/permission;/scopes;/programmatic-way-denied;", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;/permission;/scopes;/annotation-way;", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;/permission;/scopes;/annotation-way;", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api;/permission;/scopes;/annotation-way-denied;", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;/permission;/scopes;/annotation-way-denied;", 403, getAccessToken("jdoe"), null);

        // 'jdoe' has scope 'read' and 'read' is required
        assureGetPath("/api;a/permission;a/scopes;a/standard-way;a", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;a/permission;a/scopes;a/standard-way;a", 200, getAccessToken("jdoe"), "read");

        // 'jdoe' has scope 'read' while 'write' is required
        assureGetPath("/api;a/permission;a/scopes;a/standard-way-denied;a", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;a/permission;a/scopes;a/standard-way-denied;a", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;a/permission;a/scopes;a/programmatic-way;a", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;a/permission;a/scopes;a/programmatic-way;a", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api;a/permission;a/scopes;a/programmatic-way-denied;a", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;a/permission;a/scopes;a/programmatic-way-denied;a", 403, getAccessToken("jdoe"), null);

        assureGetPath("/api;a/permission;a/scopes;a/annotation-way;a", 200, getAccessToken("jdoe"), "read");
        assureGetPath("//api;a/permission;a/scopes;a/annotation-way;a", 200, getAccessToken("jdoe"), "read");

        assureGetPath("/api;a/permission;a/scopes;a/annotation-way-denied;a", 403, getAccessToken("jdoe"), null);
        assureGetPath("//api;a/permission;a/scopes;a/annotation-way-denied;a", 403, getAccessToken("jdoe"), null);
    }

    protected String getAccessToken(String userName) {
        return keycloakClient.getAccessToken(userName);
    }

    protected void assureGetPath(String path, int expectedStatusCode, String token, String body) {
        var req = client.get(url.getPort(), url.getHost(), path);
        if (token != null) {
            req.bearerTokenAuthentication(token);
        }
        var result = req.send();
        await().atMost(REQUEST_TIMEOUT).until(result::isComplete);
        assertEquals(expectedStatusCode, result.result().statusCode(), path);
        if (body != null) {
            assertTrue(result.result().bodyAsString().contains(body), path);
        }
    }

    private void assureGetPathWithCookie(String path, Cookie cookie, int expectedStatusCode, String token, String body) {
        var req = client.get(url.getPort(), url.getHost(), path);
        if (token != null) {
            req.bearerTokenAuthentication(token);
        }
        req.putHeader("Cookie", cookie.getName() + "=" + cookie.getValue());
        var result = req.send();
        await().atMost(REQUEST_TIMEOUT).until(result::isComplete);
        assertEquals(expectedStatusCode, result.result().statusCode(), path);
        if (body != null) {
            assertTrue(result.result().bodyAsString().contains(body), path);
        }
    }

    private void assurePostPath(String path, String requestBody, int expectedStatusCode, String token,
            String responseBody) {
        var req = client.post(url.getPort(), url.getHost(), path);
        if (token != null) {
            req.bearerTokenAuthentication(token);
        }
        req.putHeader("Content-Type", "application/json");
        var result = req.sendJson(new JsonObject(requestBody));
        await().atMost(REQUEST_TIMEOUT).until(result::isComplete);
        assertEquals(expectedStatusCode, result.result().statusCode(), path);
        if (responseBody != null) {
            assertTrue(result.result().bodyAsString().contains(responseBody), path);
        }
    }

    private static void assertTokenStateCount(Integer expectedNumOfTokens) {
        RestAssured
                .get("/api/token-state-count")
                .then()
                .statusCode(200)
                .body(Matchers.is(expectedNumOfTokens.toString()));
    }
}
