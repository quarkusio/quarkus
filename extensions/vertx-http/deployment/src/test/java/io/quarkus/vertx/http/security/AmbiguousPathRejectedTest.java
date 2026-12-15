package io.quarkus.vertx.http.security;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URL;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.client.WebClient;

/**
 * Ambiguous paths must be rejected before authentication, for anonymous and authenticated requests alike,
 * and the handler must never be invoked.
 */
public class AmbiguousPathRejectedTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private static final String APP_PROPS = """
            quarkus.http.auth.permission.admin.paths=/api/admin/*
            quarkus.http.auth.permission.admin.policy=authenticated
            quarkus.http.auth.permission.public-get.paths=/api/public/*
            quarkus.http.auth.permission.public-get.policy=permit
            quarkus.http.auth.permission.public-get.methods=GET
            """;

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(TestIdentityController.class, TestIdentityProvider.class, Endpoints.class)
                    .addAsResource(new StringAsset(APP_PROPS), "application.properties"));

    private static WebClient client;

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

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

    @BeforeEach
    public void resetInvocations() {
        Endpoints.adminInvocations.set(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/admin/..;/public/x",
            "/api/admin/..;x=1/public/x",
            "/api/admin/%252e%252e/public/x",
            "/api/admin/resource;x=%2F..%2F..%2Fpublic",
            "/api/admin/..%2F..%2Fpublic/x",
            "/api/admin/..%3B/public/x",
            "/api/admin%5C..%5Cpublic/x",
            "/api/admin/x%00",
            "/api/admin/resource;x=%252F..%252F..%252Fpublic",
            "/api/admin/..%252F..%252Fpublic/x",
            "/api/admin/%25252e%25252e;/public/x",
            "/api/admin/sub/..;/..;/public/x",
            "/api/public%3Bx%2F..%2Fadmin/x",
    })
    public void testAmbiguousPathRejected(String path) {
        assurePath(path, null, 400);
        assurePath(path, "admin", 400);
        assertEquals(0, Endpoints.adminInvocations.get(), "Handler must not be invoked for " + path);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/admin/data",
            "/api/admin/a%2Fb",
            "/api/admin/caf%C3%A9",
            // non-ASCII must not be truncated to dot segments
            "/api/admin/%2541/%C4%AE%C4%AE/%C4%AE%C4%AE/public/x",
    })
    public void testRegularPathsStillSecured(String path) {
        assurePath(path, null, 401);
        assurePath(path, "admin", 200);
    }

    private void assurePath(String path, String auth, int expectedStatusCode) {
        if (client == null) {
            client = WebClient.create(vertx);
        }
        var req = client.get(url.getPort(), url.getHost(), path);
        if (auth != null) {
            req.basicAuthentication(auth, auth);
        }
        var result = req.send();
        await().atMost(REQUEST_TIMEOUT).until(result::isComplete);
        assertEquals(expectedStatusCode, result.result().statusCode(), "GET " + path + " (auth=" + auth + ")");
    }

    @ApplicationScoped
    public static class Endpoints {
        static final AtomicInteger adminInvocations = new AtomicInteger();

        public void setup(@Observes Router router) {
            router.route("/api/admin/*").order(-1).handler(rc -> {
                adminInvocations.incrementAndGet();
                rc.response().end("ADMIN-SECRET");
            });
            router.route("/api/public/*").order(-1).handler(rc -> rc.response().end("PUBLIC"));
        }
    }
}
