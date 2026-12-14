package io.quarkus.websockets.next.test.security;

import static io.quarkus.websockets.next.test.security.SecurityTestBase.basicAuth;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.util.concurrent.CompletionException;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.util.ExceptionUtil;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.test.utils.WSClient;
import io.vertx.core.Vertx;
import io.vertx.core.http.UpgradeRejectedException;

/**
 * The endpoint has no security annotations, the HTTP upgrade is secured by the HTTP permission only.
 */
public class HttpUpgradeHttpPermissionOnlyTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addAsResource(new StringAsset("""
                            quarkus.http.auth.permission.admin.paths=/end
                            quarkus.http.auth.permission.admin.policy=admin-policy
                            quarkus.http.auth.policy.admin-policy.roles-allowed=admin
                            """), "application.properties")
                    .addClasses(Endpoint.class, WSClient.class, TestIdentityProvider.class, TestIdentityController.class,
                            SecurityTestBase.class));

    @Inject
    Vertx vertx;

    @TestHTTPResource("end")
    URI endUri;

    @BeforeAll
    public static void setupUsers() {
        TestIdentityController.resetRoles()
                .add("admin", "admin", "admin")
                .add("user", "user", "user");
    }

    @Test
    public void testAnonymousIsDenied() {
        try (WSClient client = new WSClient(vertx)) {
            CompletionException ce = assertThrows(CompletionException.class, () -> client.connect(endUri));
            assertUpgradeRejected(ce, "401");
        }
    }

    @Test
    public void testMissingRoleIsDenied() {
        try (WSClient client = new WSClient(vertx)) {
            CompletionException ce = assertThrows(CompletionException.class,
                    () -> client.connect(basicAuth("user", "user"), endUri));
            assertUpgradeRejected(ce, "403");
        }
    }

    @Test
    public void testRequiredRoleIsAllowed() {
        try (WSClient client = new WSClient(vertx)) {
            client.connect(basicAuth("admin", "admin"), endUri);
            client.waitForMessages(1);
            assertThat(client.getMessages().get(0).toString()).isEqualTo("ready");
            client.sendAndAwait("hello");
            client.waitForMessages(2);
            assertThat(client.getMessages().get(1).toString()).isEqualTo("hello admin");
        }
    }

    private static void assertUpgradeRejected(CompletionException ce, String status) {
        Throwable root = ExceptionUtil.getRootCause(ce);
        assertThat(root).isInstanceOf(UpgradeRejectedException.class);
        assertThat(root.getMessage()).contains(status);
    }

    @WebSocket(path = "/end")
    public static class Endpoint {

        @Inject
        SecurityIdentity identity;

        @OnOpen
        String open() {
            return "ready";
        }

        @OnTextMessage
        String echo(String message) {
            return message + " " + identity.getPrincipal().getName();
        }

    }

}
