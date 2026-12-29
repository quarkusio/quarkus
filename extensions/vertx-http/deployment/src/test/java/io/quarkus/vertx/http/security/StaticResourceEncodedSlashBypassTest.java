package io.quarkus.vertx.http.security;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URL;
import java.time.Duration;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.Vertx;
import io.vertx.ext.web.client.WebClient;

/**
 * Verifies that a percent-encoded forward slash ({@code %2F}) cannot bypass
 * directory-based security policies on static resources.
 */
public class StaticResourceEncodedSlashBypassTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private static final String APP_PROPS = """
            quarkus.http.auth.permission.secret.paths=/secret/*
            quarkus.http.auth.permission.secret.policy=authenticated
            """;

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(TestIdentityController.class, TestIdentityProvider.class)
                    .addAsResource(new StringAsset("CONFIDENTIAL"), "META-INF/resources/secret/confidential.html")
                    .addAsResource(new StringAsset(APP_PROPS), "application.properties"));

    private static WebClient client;

    @Inject
    Vertx vertx;

    @TestHTTPResource
    URL url;

    @BeforeAll
    public static void setup() {
        TestIdentityController.resetRoles().add("user", "user", "user");
    }

    @AfterAll
    public static void cleanup() {
        if (client != null) {
            client.close();
        }
    }

    private WebClient getClient() {
        if (client == null) {
            client = WebClient.create(vertx);
        }
        return client;
    }

    @Test
    public void testBaselineDirectAccessRequiresAuth() {
        assurePath("/secret/confidential.html", 401, null);
        assurePath("/secret/confidential.html", 200, "user");
    }

    @Test
    public void testEncodedSlashMustNotBypassDirectoryPolicy() {
        assurePath("/secret%2Fconfidential.html", 401, null);
    }

    @Test
    public void testEncodedSlashLowercaseMustNotBypassDirectoryPolicy() {
        assurePath("/secret%2fconfidential.html", 401, null);
    }

    @Test
    public void testDoubleEncodedSlashMustNotBypassDirectoryPolicy() {
        assurePath("/secret%252Fconfidential.html", 401, null);
    }

    @Test
    public void testAuthenticatedAccessWithEncodedSlashRejected() {
        // Vert.x Web rejects encoded path separators in handlers mapping the request path to a resource
        assurePath("/secret%2Fconfidential.html", 400, "user");
    }

    private void assurePath(String path, int expectedStatusCode, String auth) {
        var req = getClient().get(url.getPort(), url.getHost(), path);
        if (auth != null) {
            req.basicAuthentication(auth, auth);
        }
        var result = req.send();
        await().atMost(REQUEST_TIMEOUT).until(result::isComplete);
        assertEquals(expectedStatusCode, result.result().statusCode(), "Path: " + path);
    }
}
