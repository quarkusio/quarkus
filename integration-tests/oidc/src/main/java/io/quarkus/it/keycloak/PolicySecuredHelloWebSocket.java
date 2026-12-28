package io.quarkus.it.keycloak;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.websocket.OnMessage;
import jakarta.websocket.server.ServerEndpoint;

import io.quarkus.security.identity.SecurityIdentity;

/**
 * This endpoint has no security annotations, access to it is restricted by the HTTP security policy only.
 */
@ServerEndpoint("/policy-secured-hello")
@ApplicationScoped
public class PolicySecuredHelloWebSocket {

    @Inject
    SecurityIdentity identity;

    @OnMessage
    public String onMessage(String message) {
        return message + " " + identity.getPrincipal().getName();
    }
}
