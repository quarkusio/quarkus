package io.quarkus.vertx.http.runtime.security;

import static io.quarkus.vertx.http.runtime.security.HttpSecurityUtils.containsEncodedSemicolon;
import static io.quarkus.vertx.http.runtime.security.HttpSecurityUtils.isAmbiguousPath;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class AmbiguousPathTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "/",
            "/api/users/1/orders",
            "/api;x/users/1/orders",
            "/api/users;v=1",
            "/files/a%2Fb",
            "/files/a%2fb/c",
            "/api/%C4%AE%C4%AE",
            "/api/caf%C3%A9",
            "/api/a%20b",
            "/api/a%2541",
            "/api/admin%3Bx",
            "/api/..x/.y",
            "/api/x..",
    })
    public void testNotAmbiguous(String path) {
        assertThat(isAmbiguousPath(path)).as(path).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // matrix parameters hiding dot segments
            "/api/users/..;/orders",
            "/api;x/users/..;/orders",
            "/api/users/..;x=1/orders",
            "/api/users/.;/orders",
            "/api/users/..;",
            // encoded and double encoded dot segments
            "/api;x/users/%252e%252e/orders",
            "/api/users/%252e%252e/orders",
            "/admin/%252E%252E/public/x",
            // encoded slashes creating dot segments
            "/api/users%2F..%2Forders",
            "/api/users%252F..%252Forders",
            "/static-secret%2F..%2Fpublic.html",
            // encoded slash combined with matrix parameters
            "/api;x/users%2F1",
            "/api/resource;x=%2F..%2F..%2Fpublic",
            // encoded semicolon
            "/api/admin/..%3B/public",
            // backslash and NUL
            "/static-secret%5Chtml",
            "/api\\admin",
            "/api/admin%00/data",
    })
    public void testAmbiguous(String path) {
        assertThat(isAmbiguousPath(path)).as(path).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api2/public%3Bx",
            "/api2/public%3bx",
            "/api2/public%253Bx",
            "/api2;x/public%3Bx/y",
    })
    public void testContainsEncodedSemicolon(String path) {
        assertThat(containsEncodedSemicolon(path)).as(path).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api2/public",
            "/api2/public;x",
            "/api2;x=%3B/public",
            "/api2/publi%2563",
            "/api2/a%2Fb",
    })
    public void testDoesNotContainEncodedSemicolon(String path) {
        assertThat(containsEncodedSemicolon(path)).as(path).isFalse();
    }
}
