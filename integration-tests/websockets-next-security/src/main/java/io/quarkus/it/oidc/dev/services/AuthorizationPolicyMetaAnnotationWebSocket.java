package io.quarkus.it.oidc.dev.services;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.quarkus.vertx.http.security.AuthorizationPolicy;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;

@AuthorizationPolicyMetaAnnotationWebSocket.AliceOnly
@WebSocket(path = "/authorization-policy-meta-annotation")
public class AuthorizationPolicyMetaAnnotationWebSocket {

    @OnTextMessage
    public String echo(String message) {
        return message;
    }

    @AuthorizationPolicy(name = "alice-only")
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    public @interface AliceOnly {
    }

    @ApplicationScoped
    public static class AliceOnlyPolicy implements HttpSecurityPolicy {

        @Override
        public Uni<CheckResult> checkPermission(RoutingContext request, Uni<SecurityIdentity> identity,
                AuthorizationRequestContext requestContext) {
            return identity.map(i -> {
                if (!i.isAnonymous() && "alice".equals(i.getPrincipal().getName())) {
                    return CheckResult.PERMIT;
                }
                return CheckResult.DENY;
            });
        }

        @Override
        public String name() {
            return "alice-only";
        }
    }

}
