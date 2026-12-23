package io.quarkus.it.keycloak;

import java.net.URI;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.Session;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.quarkus.test.keycloak.client.KeycloakTestClient.Tls;
import io.quarkus.websockets.BearerTokenClientEndpointConfigurator;

@QuarkusTest
@QuarkusTestResource(KeycloakXTestResourceLifecycleManager.class)
public class WebsocketOidcTestCase {

    @TestHTTPResource("secured-hello")
    URI wsUri;

    @TestHTTPResource("policy-secured-hello")
    URI policySecuredWsUri;

    KeycloakTestClient client = new KeycloakTestClient(
            new Tls("target/certificates/oidc-client-keystore.p12",
                    "target/certificates/oidc-client-truststore.p12"));

    @Test
    public void websocketTest() throws Exception {
        Assertions.assertEquals("hello alice@gmail.com",
                sendHello(wsUri, new BearerTokenClientEndpointConfigurator(client.getAccessToken("alice"))));
    }

    @Test
    public void securityAnnotationDeniesAnonymousMessage() throws Exception {
        // The security annotation is enforced when the endpoint method is invoked, not during the HTTP upgrade,
        // therefore the handshake succeeds but the message must not be processed
        String reply = sendHello(wsUri, ClientEndpointConfig.Builder.create().build(), 5);
        Assertions.assertNull(reply, "Anonymous message must not have been processed by the secured endpoint");
    }

    @Test
    public void httpPolicyAllowsRequiredRole() throws Exception {
        Assertions.assertEquals("hello admin@gmail.com",
                sendHello(policySecuredWsUri, new BearerTokenClientEndpointConfigurator(client.getAccessToken("admin"))));
    }

    @Test
    public void httpPolicyDeniesMissingRole() {
        // alice is authenticated but has only the 'user' role, while the HTTP policy requires 'admin'
        assertHandshakeRejected(new BearerTokenClientEndpointConfigurator(client.getAccessToken("alice")));
    }

    @Test
    public void httpPolicyDeniesAnonymous() {
        assertHandshakeRejected(ClientEndpointConfig.Builder.create().build());
    }

    private void assertHandshakeRejected(ClientEndpointConfig config) {
        String reply;
        try {
            reply = sendHello(policySecuredWsUri, config);
        } catch (Exception expected) {
            // the upgrade request must be rejected by the HTTP security policy
            return;
        }
        Assertions.fail("WebSocket handshake must have been rejected by the HTTP security policy,"
                + " but the connection was opened and the endpoint replied: " + reply);
    }

    private static String sendHello(URI uri, ClientEndpointConfig config) throws Exception {
        return sendHello(uri, config, 20);
    }

    private static String sendHello(URI uri, ClientEndpointConfig config, int replyTimeoutSeconds) throws Exception {
        LinkedBlockingDeque<String> message = new LinkedBlockingDeque<>();
        Session session = ContainerProvider.getWebSocketContainer().connectToServer(new Endpoint() {
            @Override
            public void onOpen(Session session, EndpointConfig endpointConfig) {
                session.addMessageHandler(new MessageHandler.Whole<String>() {
                    @Override
                    public void onMessage(String s) {
                        message.add(s);
                    }
                });
                session.getAsyncRemote().sendText("hello");
            }
        }, config, uri);

        try {
            return message.poll(replyTimeoutSeconds, TimeUnit.SECONDS);
        } finally {
            session.close();
        }
    }

}
