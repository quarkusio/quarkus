package io.quarkus.vertx.http.runtime.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying that {@code normalizePath()} does not produce a misleading
 * canonical path when the input contains encoded forward slashes ({@code %2F}),
 * encoded semicolons ({@code %3B}), or double-encoded variants.
 */
public class NormalizePathEncodedSlashTest {

    @Test
    public void testEncodedSlashInMatrixParamMustNotCreateTraversal() {
        // %2F at the start of the matrix value decodes to /, immediately exiting
        // matrix mode. The subsequent ../.. become real dot segments.
        // Security check sees /api/public, router dispatches /api/admin/resource.
        String input = "/api/admin/resource;x=%2F..%2F..%2Fpublic";
        String result = HttpSecurityUtils.normalizePath(input);
        assertEquals("/api/admin/resource", result);
    }

    @Test
    public void testEncodedSlashTraversalToRoot() {
        String input = "/api/admin/resource;x=%2F..%2F..%2F..%2Fnowhere";
        String result = HttpSecurityUtils.normalizePath(input);
        assertEquals("/api/admin/resource", result);
    }

    @Test
    public void testDoubleEncodedSlash() {
        // %252F -> %2F -> / across two decode passes
        String input = "/api/admin/resource;x=%252F..%252F..%252Fpublic";
        String result = HttpSecurityUtils.normalizePath(input);
        assertEquals("/api/admin/resource", result);
    }

    @Test
    public void testEncodedSemicolonStrippedAfterDecoding() {
        // %3B decodes to ;, which is then stripped as a matrix parameter.
        // The literal ../../ dot segments are resolved normally.
        // Both security and router arrive at /public — no mismatch.
        String input = "/api/admin%3Bx=1/../../public";
        String result = HttpSecurityUtils.normalizePath(input);
        assertEquals("/public", result);
    }

    @Test
    public void testPlainMatrixParamsStillStripped() {
        // Normal matrix params (literal ;) must still be removed
        String input = "/api/admin;v=1/resource;v=2";
        String result = HttpSecurityUtils.normalizePath(input);
        assertEquals("/api/admin/resource", result);
    }

    @Test
    public void testPlainDotSegmentsStillResolved() {
        // Normal dot segments must still be resolved
        String input = "/api/admin/../public/data";
        String result = HttpSecurityUtils.normalizePath(input);
        assertEquals("/api/public/data", result);
    }
}
