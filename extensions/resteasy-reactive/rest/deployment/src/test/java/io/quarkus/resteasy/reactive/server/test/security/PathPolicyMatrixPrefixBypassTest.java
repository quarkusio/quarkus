package io.quarkus.resteasy.reactive.server.test.security;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URL;
import java.time.Duration;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

import org.jboss.shrinkwrap.api.asset.StringAsset;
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
import io.vertx.core.Vertx;
import io.vertx.ext.web.client.WebClient;

/**
 * A matrix parameter in a prefix segment makes the raw router form ({@code normalizedPath()}) miss the
 * {@code /api/users/*} policy, while Quarkus REST strips the matrix parameter, keeps the {@code ..} segment
 * and dispatches to {@code /api/users/{id}/orders}. The security form resolves {@code ..} and lands outside
 * the policy. Such ambiguous paths must be rejected before authentication.
 * <p>
 * A matrix parameter in a prefix segment combined with an encoded semicolon is not ambiguous, so the
 * {@code /api/users/*} policy must apply to the path without matrix parameters that Quarkus REST dispatches on.
 */
public class PathPolicyMatrixPrefixBypassTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private static final String APP_PROPS = """
            quarkus.http.auth.permission.users.paths=/api/users/*
            quarkus.http.auth.permission.users.policy=authenticated
            quarkus.http.auth.permission.public.paths=/api/users/public
            quarkus.http.auth.permission.public.policy=permit
            """;

    private static WebClient client;

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(TestIdentityProvider.class, TestIdentityController.class, UsersResource.class)
                    .addAsResource(new StringAsset(APP_PROPS), "application.properties"));

    @BeforeAll
    public static void setup() {
        TestIdentityController.resetRoles().add("admin", "admin", "admin");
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

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/users/1/orders",
            "/api;x/users/1/orders",
            "/api/users/a%2Fb/orders",
            "/api/users/%2541%C4%AF%C4%AE%C4%AE%C4%AF%C4%AE%C4%AE/orders",
    })
    public void testAnonymousDenied(String path) {
        assurePath(path, 401, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/users/..;/orders",
            "/api;x/users/..;/orders",
            "/api;x/users/%252e%252e/orders",
            "/api;x/users%2F..%2Forders",
            "/api;x/users/..;",
            "/api;x/users%2F1%2Forders",
    })
    public void testAmbiguousPathRejected(String path) {
        assurePath(path, 400, false);
        assurePath(path, 400, true);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/users/1/orders",
            "/api;x/users/1/orders",
            "/api/users/a%2Fb/orders",
    })
    public void testAuthenticatedPermitted(String path) {
        assurePath(path, 200, true);
    }

    @Test
    public void testMatrixParamInPrefixMustNotHideRouterForm() {
        assurePath("/api/users/public", 200, false);
        // The security form is the permitted /api/users/public, while Quarkus REST strips ;x and
        // dispatches to /api/users/{id} with the public;x id, which requires authentication.
        assurePath("/api;x/users/public%3Bx", 401, false);
    }

    private void assurePath(String path, int expectedStatus, boolean authenticated) {
        var req = getClient().get(url.getPort(), url.getHost(), path);
        if (authenticated) {
            req.basicAuthentication("admin", "admin");
        }
        var result = req.send();
        await().atMost(REQUEST_TIMEOUT).until(result::isComplete);
        assertEquals(expectedStatus, result.result().statusCode(),
                "GET " + path + " -> " + result.result().statusCode() + " " + result.result().bodyAsString());
    }

    private WebClient getClient() {
        if (client == null) {
            client = WebClient.create(vertx);
        }
        return client;
    }

    @Path("/api/users")
    public static class UsersResource {

        @GET
        @Path("{id}")
        public String user(@PathParam("id") String id) {
            return "USER-SECRET id=" + id;
        }

        @GET
        @Path("{id}/orders")
        public String orders(@PathParam("id") String id) {
            return "ORDERS-SECRET id=" + id;
        }
    }
}
