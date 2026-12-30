package io.quarkus.resteasy.reactive.server.test.security.authzpolicy;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.security.AuthorizationPolicy;

/**
 * Validate that an annotation cannot be annotated with both the {@link AuthorizationPolicy} annotation
 * and another annotation annotated with the {@link AuthorizationPolicy} annotation.
 */
class MetaAnnotationWithTwoAuthorizationPoliciesValidationFailureTest {

    @RegisterExtension
    static final QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(AbstractAuthorizationPolicyTest.ForbidAllButViewer.class, TwoAuthorizationPolicies.class))
            .assertException(t -> assertThat(t.getMessage())
                    .contains("Class '" + TwoAuthorizationPolicies.class.getName() + "' is annotated with")
                    .contains("'" + AbstractAuthorizationPolicyTest.ForbidAllButViewer.class.getName() + "'")
                    .contains("'" + AuthorizationPolicy.class.getName() + "'")
                    .contains("security annotations cannot be combined"));

    @Test
    void runValidationTest() {
        // must be here in order to run validation
    }

    @AbstractAuthorizationPolicyTest.ForbidAllButViewer
    @AuthorizationPolicy(name = "permit-user")
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    public @interface TwoAuthorizationPolicies {
    }
}
