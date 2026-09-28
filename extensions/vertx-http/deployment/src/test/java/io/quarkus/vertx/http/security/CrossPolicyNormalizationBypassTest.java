package io.quarkus.vertx.http.security;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URL;
import java.time.Duration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;

/**
 * Tests that the HTTP path policies apply to the path the router dispatches to.
 * <p>
 * When both /admin/* (authenticated) and /public/* (permit) are configured, a path such as
 * /admin/..;/public/data normalizes to /public/data while the router still dispatches into /admin/*.
 * Such ambiguous paths are rejected before authentication. A matrix parameter alone, as in
 * /admin/health;x, is not ambiguous, and the policies of the router path still apply.
 * <p>
 * A policy that two path patterns select for the same request must still run only once.
 */
public class CrossPolicyNormalizationBypassTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private static final String APP_PROPS = """
            quarkus.http.auth.permission.admin.paths=/admin/*
            quarkus.http.auth.permission.admin.policy=authenticated
            quarkus.http.auth.permission.public.paths=/public/*
            quarkus.http.auth.permission.public.policy=permit
            quarkus.http.auth.permission.public-secret.paths=/public/secret
            quarkus.http.auth.permission.public-secret.policy=authenticated
            quarkus.http.auth.permission.admin-health.paths=/admin/health
            quarkus.http.auth.permission.admin-health.policy=permit
            """;

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest().setArchiveProducer(() -> ShrinkWrap
            .create(JavaArchive.class)
            .addClasses(TestIdentityController.class, TestIdentityProvider.class, RouteHandler.class,
                    CountingPolicySetup.class)
            .addAsResource(new StringAsset(APP_PROPS), "application.properties"));

    private static WebClient client;

    @BeforeAll
    public static void setup() {
        TestIdentityController.resetRoles()
                .add("admin", "admin", "admin");
    }

    @AfterAll
    public static void cleanup() {
        if (client != null) {
            client.close();
        }
    }

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

    private WebClient getClient() {
        if (client == null) {
            client = WebClient.create(vertx);
        }
        return client;
    }

    @Test
    public void testBaselineProtection() {
        assurePath("/admin/secret", 401, null);
        assurePath("/admin/secret", 200, "admin");
        assurePath("/public/data", 200, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/admin/..;/public/data",
            "/admin/..;x=1/public/data",
            "/admin/sub/..;/..;/public/data",
    })
    public void testCrossPolicyPathRejected(String path) {
        assurePath(path, 400, null);
        assurePath(path, 400, "admin");
    }

    @Test
    public void testOverlappingPolicySpecificWins() {
        // /public/secret is protected (authenticated) even though /public/* is permit
        assurePath("/public/secret", 401, null);
        assurePath("/public/secret", 200, "admin");
        // other paths under /public/* remain permitted
        assurePath("/public/data", 200, null);
        // /admin/health is permit even though /admin/* is authenticated
        assurePath("/admin/health", 200, null);
        // other paths under /admin/* remain protected
        assurePath("/admin/other", 401, null);
        assurePath("/admin/other", 200, "admin");
    }

    @Test
    public void testMatrixParamMustNotHideRouterPath() {
        // The security path is the permitted /admin/health, while the router runs the /admin/* route.
        assurePath("/admin/health;x", 401, null);
        assurePath("/admin/health;x", 200, "admin");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/public/..;/public/secret",
            "/admin/..;/public/secret",
            "/public/sub/..;/secret",
    })
    public void testOverlappingPolicyPathRejected(String path) {
        assurePath(path, 400, null);
        assurePath(path, 400, "admin");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // the security path /alpha/beta matches /alpha/beta/*, the router path /alpha/beta;x matches /alpha/*
            "/alpha/beta;x",
            // the security path keeps %2F and matches /alpha/*, the path with %2F decoded matches /alpha/beta/*
            "/alpha/beta%2Fdata",
            // the same, but /alpha/gamma/* is registered in a separate path() call, so the matches come from two permissions
            "/alpha/gamma%2Fdata",
    })
    public void testPolicyRegisteredUnderTwoPathsRunsOncePerRequest(String path) {
        HttpResponse<Buffer> response = assurePath(path, 200, null);
        assertEquals("ok", response.bodyAsString());
        assertEquals("1", response.getHeader(CountingPolicySetup.POLICY_INVOCATION_COUNT_HEADER),
                "A security policy registered under two paths must run once per request");
    }

    private HttpResponse<Buffer> assurePath(String path, int expectedStatusCode, String auth) {
        var req = getClient().get(url.getPort(), url.getHost(), path);
        if (auth != null) {
            req.basicAuthentication(auth, auth);
        }
        var result = req.send();
        await().atMost(REQUEST_TIMEOUT).until(result::isComplete);
        assertEquals(expectedStatusCode, result.result().statusCode(),
                "Path: " + path + " (auth=" + auth + ")");
        return result.result();
    }

    @ApplicationScoped
    static class CountingPolicySetup {

        private static final String POLICY_INVOCATION_COUNT_HEADER = "X-Policy-Invocation-Count";
        private static final String INVOCATION_COUNT_KEY = "io.quarkus.vertx.http.security.policy-invocation-count";
        private static final HttpSecurityPolicy COUNTING_POLICY = (routingContext, identity, requestContext) -> {
            int invocationCount = routingContext.<Integer> get(INVOCATION_COUNT_KEY, 0) + 1;
            routingContext.put(INVOCATION_COUNT_KEY, invocationCount);
            routingContext.response().putHeader(POLICY_INVOCATION_COUNT_HEADER, Integer.toString(invocationCount));
            return HttpSecurityPolicy.CheckResult.permit();
        };

        void registerSharedPolicy(@Observes HttpSecurity httpSecurity) {
            httpSecurity.path("/alpha/*", "/alpha/beta/*").policy(COUNTING_POLICY);
            httpSecurity.path("/alpha/gamma/*").policy(COUNTING_POLICY);
        }

        void registerRoute(@Observes Router router) {
            router.route("/alpha/*").order(-1).handler(rc -> rc.response().end("ok"));
        }
    }

    @ApplicationScoped
    public static class RouteHandler {
        public void setup(@Observes Router router) {
            router.route("/admin/health").order(-2).handler(rc -> rc.response().end("admin-health"));
            router.route("/admin/*").order(-1).handler(rc -> rc.response().end("admin-content"));
            router.route("/public/secret").order(-2).handler(rc -> rc.response().end("public-secret"));
            router.route("/public/*").order(-1).handler(rc -> rc.response().end("public-content"));
        }
    }
}
