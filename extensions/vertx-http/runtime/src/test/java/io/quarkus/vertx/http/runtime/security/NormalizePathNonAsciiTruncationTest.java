package io.quarkus.vertx.http.runtime.security;

import static io.quarkus.vertx.http.runtime.security.HttpSecurityUtils.normalizePath;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * {@code decodePercent} must not truncate already-decoded non-ASCII characters to a single byte
 * on a later decoding pass: U+012E would become '.' and U+012F would become '/'.
 */
public class NormalizePathNonAsciiTruncationTest {

    @Test
    public void testControlWithoutSecondPass() {
        // no second modifying pass, the non-ASCII chars survive
        assertThat(normalizePath("/public/%25/%C4%AE%C4%AE/admin/x")).isEqualTo("/public/%/ĮĮ/admin/x");
    }

    @Test
    public void testNonAsciiMustNotBecomeDotSegment() {
        // %2541 forces a second modifying pass
        assertThat(normalizePath("/public/%2541/%C4%AE%C4%AE/admin/x"))
                .isEqualTo("/public/A/ĮĮ/admin/x");
        assertThat(normalizePath("/public/%2541/%C4%AE%C4%AE/%C4%AE%C4%AE/admin/x"))
                .isEqualTo("/public/A/ĮĮ/ĮĮ/admin/x");
    }

    @Test
    public void testNonAsciiMustNotBecomeSlash() {
        // U+012F truncated to (byte) would be '/', bypassing the %2F preservation
        assertThat(normalizePath("/api/users/%2541%C4%AF%C4%AE%C4%AE%C4%AF%C4%AE%C4%AE/orders"))
                .isEqualTo("/api/users/AįĮĮįĮĮ/orders");
    }
}
