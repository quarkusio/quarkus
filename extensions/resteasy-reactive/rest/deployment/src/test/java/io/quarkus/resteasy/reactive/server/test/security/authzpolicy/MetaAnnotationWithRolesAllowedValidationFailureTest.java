package io.quarkus.resteasy.reactive.server.test.security.authzpolicy;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.annotation.security.RolesAllowed;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.security.AuthorizationPolicy;

/**
 * Validate that an annotation annotated with the {@link AuthorizationPolicy} annotation cannot be annotated
 * with the {@link RolesAllowed} annotation.
 */
class MetaAnnotationWithRolesAllowedValidationFailureTest {

    @RegisterExtension
    static final QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(PolicyAndRolesAllowed.class))
            .assertException(t -> assertThat(t.getMessage())
                    .contains("Class '" + PolicyAndRolesAllowed.class.getName() + "' is annotated with")
                    .contains("'" + AuthorizationPolicy.class.getName() + "'")
                    .contains("'" + RolesAllowed.class.getName() + "'")
                    .contains("security annotations cannot be combined"));

    @Test
    void runValidationTest() {
        // must be here in order to run validation
    }

    @AuthorizationPolicy(name = "forbid-all-but-viewer")
    @RolesAllowed("admin")
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    public @interface PolicyAndRolesAllowed {
    }
}
