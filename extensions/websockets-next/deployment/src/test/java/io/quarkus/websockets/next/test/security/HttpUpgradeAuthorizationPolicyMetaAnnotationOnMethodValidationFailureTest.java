package io.quarkus.websockets.next.test.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.enterprise.context.ApplicationScoped;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.quarkus.vertx.http.security.AuthorizationPolicy;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;

/**
 * Validate that an annotation annotated with the {@link AuthorizationPolicy} annotation is not allowed on method.
 */
class HttpUpgradeAuthorizationPolicyMetaAnnotationOnMethodValidationFailureTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(MetaAnnotationOnMethodEndpoint.class, CustomPolicy.class, Custom.class))
            .assertException(t -> assertThat(t.getMessage())
                    .contains("has method 'methodAnnotatedWithMetaAnnotation' secured with the '"
                            + AuthorizationPolicy.class.getName() + "' security annotation")
                    .contains("Only the HTTP upgrade can be secured with this annotation"));

    @Test
    void runValidationTest() {
        // must be here in order to run validation
    }

    @AuthorizationPolicy(name = "custom")
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ ElementType.TYPE, ElementType.METHOD })
    @interface Custom {
    }

    @ApplicationScoped
    static class CustomPolicy implements HttpSecurityPolicy {

        @Override
        public Uni<CheckResult> checkPermission(RoutingContext request, Uni<SecurityIdentity> identity,
                AuthorizationRequestContext requestContext) {
            return CheckResult.deny();
        }

        @Override
        public String name() {
            return "custom";
        }
    }

    @WebSocket(path = "/validate-meta-annotation-on-method")
    static class MetaAnnotationOnMethodEndpoint {

        @Custom
        @OnTextMessage
        void methodAnnotatedWithMetaAnnotation(String message) {
            // ignored
        }

    }
}
