package io.quarkus.aesh.websocket.deployment;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.quarkus.aesh.websocket.runtime.AeshWebSocketConfig;
import io.quarkus.deployment.Capabilities;

/**
 * Verifies the security-capability contract of
 * {@link AeshWebSocketProcessor#addSecurityCheck} directly, without an
 * augmentation: when WebSocket terminal security is requested
 * (roles-allowed or authenticated) but no Quarkus Security extension is
 * present, the build step must fail the build instead of silently starting
 * the terminal without authentication.
 * <p>
 * The end-to-end path with a security extension present is covered by
 * {@code AeshWebSocketRolesAllowedTest} and {@code AeshWebSocketAuthenticatedTest}.
 * A per-test augmentation cannot simulate the absence here:
 * {@code quarkus-security-deployment} is a module-wide test dependency, and
 * {@code quarkus.class-loading.removed-artifacts} only strips the runtime
 * artifact while the capability stays registered, which breaks unrelated
 * vertx-http security build steps first.
 */
public class AeshWebSocketSecurityMissingTest {

    @Test
    public void testRolesAllowedWithoutSecurityFailsTheBuild() {
        Assertions.assertThatThrownBy(() -> new AeshWebSocketProcessor().addSecurityCheck(
                fakeConfig(Optional.of(List.of("admin")), false),
                new Capabilities(Set.of()), null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("roles-allowed")
                .hasMessageContaining("Security extension");
    }

    @Test
    public void testAuthenticatedWithoutSecurityFailsTheBuild() {
        Assertions.assertThatThrownBy(() -> new AeshWebSocketProcessor().addSecurityCheck(
                fakeConfig(Optional.empty(), true),
                new Capabilities(Set.of()), null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("authenticated")
                .hasMessageContaining("Security extension");
    }

    @Test
    public void testNoSecurityRequestedDoesNotFailTheBuild() {
        // No roles, authenticated=false: the step returns early even without
        // a security extension, so nothing may throw (null registrar and
        // producer are never touched on this path).
        new AeshWebSocketProcessor().addSecurityCheck(
                fakeConfig(Optional.empty(), false),
                new Capabilities(Set.of()), null, null);
    }

    private static AeshWebSocketConfig fakeConfig(Optional<List<String>> rolesAllowed, boolean authenticated) {
        return new AeshWebSocketConfig() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public Optional<List<String>> rolesAllowed() {
                return rolesAllowed;
            }

            @Override
            public boolean authenticated() {
                return authenticated;
            }

            @Override
            public String path() {
                return "/aesh/terminal";
            }

            @Override
            public boolean healthEnabled() {
                return true;
            }
        };
    }
}
