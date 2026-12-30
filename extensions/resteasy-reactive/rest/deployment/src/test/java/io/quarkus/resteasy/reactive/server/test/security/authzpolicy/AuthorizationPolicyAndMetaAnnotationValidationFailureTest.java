package io.quarkus.resteasy.reactive.server.test.security.authzpolicy;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.security.AuthorizationPolicy;

/**
 * Validate that an annotation annotated with the {@link AuthorizationPolicy} annotation cannot be combined
 * with the {@link AuthorizationPolicy} annotation.
 */
class AuthorizationPolicyAndMetaAnnotationValidationFailureTest {

    @RegisterExtension
    static final QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(TestIdentityProvider.class, TestIdentityController.class,
                            AbstractAuthorizationPolicyTest.ForbidAllButViewer.class,
                            ForbidAllButViewerAuthorizationPolicy.class, PermitUserAuthorizationPolicy.class,
                            CombinedAnnotationsResource.class))
            .assertException(t -> assertThat(t.getMessage())
                    .contains("Method '" + CombinedAnnotationsResource.class.getName() + "#combined' is annotated with")
                    .contains("'" + AbstractAuthorizationPolicyTest.ForbidAllButViewer.class.getName() + "'")
                    .contains("'" + AuthorizationPolicy.class.getName() + "'")
                    .contains("security annotations cannot be combined"));

    @Test
    void runValidationTest() {
        // must be here in order to run validation
    }

    @Path("combined-annotations")
    public static class CombinedAnnotationsResource {

        @AbstractAuthorizationPolicyTest.ForbidAllButViewer
        @AuthorizationPolicy(name = "permit-user")
        @GET
        public String combined() {
            return "ignored";
        }

    }
}
