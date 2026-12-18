package io.quarkus.vertx.http.runtime.security;

import static io.quarkus.vertx.http.runtime.security.AbstractPathMatchingHttpSecurityPolicy.findHttpMatchers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.quarkus.vertx.http.runtime.security.AbstractPathMatchingHttpSecurityPolicy.HttpMatcher;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;

/**
 * Exercises the path matching behind the ambiguous path check: every path variant the request may be dispatched on
 * must contribute its policies, filtered by method independently, so that no variant can weaken another one.
 */
public class FindHttpMatchersTest {

    private static final HttpSecurityPolicy AUTHENTICATED = policy("authenticated");
    private static final HttpSecurityPolicy PERMIT = policy("permit");
    private static final HttpSecurityPolicy SECRET = policy("secret");
    private static final HttpSecurityPolicy USERS = policy("users");

    @Test
    public void testSinglePathVariant() {
        var matcher = matcher(
                "/admin/*", new HttpMatcher(null, Set.of(), AUTHENTICATED),
                "/public/*", new HttpMatcher(null, Set.of(), PERMIT));
        assertThat(checkers("/admin/data", "GET", matcher)).containsExactly(AUTHENTICATED);
        assertThat(checkers("/public/data", "GET", matcher)).containsExactly(PERMIT);
        assertThat(checkers("/other", "GET", matcher)).isEmpty();
    }

    @Test
    public void testRouterPathPolicyIsKept() {
        // security path /public/data, router path /admin/..;/public/data
        var matcher = matcher(
                "/admin/*", new HttpMatcher(null, Set.of(), AUTHENTICATED),
                "/public/*", new HttpMatcher(null, Set.of(), PERMIT));
        assertThat(checkers("/admin/..;/public/data", "GET", matcher)).containsExactlyInAnyOrder(PERMIT, AUTHENTICATED);
    }

    @Test
    public void testMethodSpecificPolicyDoesNotShadowOtherPathVariant() {
        // the GET-only permit policy on the security path must not drop the
        // method-agnostic policy matched on the router path
        var matcher = matcher(
                "/admin/*", new HttpMatcher(null, Set.of(), AUTHENTICATED),
                "/public/*", new HttpMatcher(null, Set.of("GET"), PERMIT));
        assertThat(checkers("/admin/..;/public/data", "GET", matcher)).containsExactlyInAnyOrder(PERMIT, AUTHENTICATED);
        // POST is not permitted on /public/*, the security path variant denies
        assertThat(checkers("/admin/..;/public/data", "POST", matcher))
                .hasSize(2)
                .contains(AUTHENTICATED)
                .anyMatch(DenySecurityPolicy.class::isInstance);
    }

    @Test
    public void testMatrixParameterInParentSegment() {
        // the router path /api;x/users/..;/orders matches no prefix policy, the REST layers dispatch on
        // /api/users/../orders, the security path is /api/orders
        var matcher = matcher(
                "/api/users/*", new HttpMatcher(null, Set.of(), USERS),
                "/api/*", new HttpMatcher(null, Set.of(), PERMIT));
        assertThat(checkers("/api;x/users/..;/orders", "GET", matcher)).containsExactlyInAnyOrder(PERMIT, USERS);
        assertThat(checkers("/api;x/users/1", "GET", matcher)).containsExactly(USERS);
    }

    @Test
    public void testEncodedSlash() {
        var matcher = matcher(
                "/secret/*", new HttpMatcher(null, Set.of(), SECRET),
                "/*", new HttpMatcher(null, Set.of(), PERMIT));
        assertThat(checkers("/secret%2Fconfidential.html", "GET", matcher)).containsExactlyInAnyOrder(PERMIT, SECRET);
        assertThat(checkers("/secret%2fconfidential.html", "GET", matcher)).containsExactlyInAnyOrder(PERMIT, SECRET);
        // double encoded
        assertThat(checkers("/secret%252Fconfidential.html", "GET", matcher)).containsExactlyInAnyOrder(PERMIT, SECRET);
        // no encoded slash
        assertThat(checkers("/secret-confidential.html", "GET", matcher)).containsExactly(PERMIT);
    }

    @Test
    public void testEncodedSemicolonDoesNotHideDecodedSlashTraversal() {
        // normalizePath decodes %3B and strips ;x%2F..%2Fsecret as a matrix parameter,
        // while a static handler decodes everything and serves /files/secret/b.txt
        var matcher = matcher(
                "/files/secret/*", new HttpMatcher(null, Set.of(), SECRET),
                "/files/*", new HttpMatcher(null, Set.of(), PERMIT));
        assertThat(checkers("/files/public%3Bx%2F..%2Fsecret/b.txt", "GET", matcher))
                .containsExactlyInAnyOrder(PERMIT, SECRET);
    }

    @Test
    public void testPolicySelectedByTwoPathVariantsIsAddedOnce() {
        // the same permission registered under two paths creates equal matchers
        var matcher = matcher(
                "/alpha/*", new HttpMatcher(null, Set.of(), AUTHENTICATED),
                "/alpha/beta/*", new HttpMatcher(null, Set.of(), AUTHENTICATED));
        // router path selects /alpha/*, security path selects /alpha/beta/*
        assertThat(checkers("/alpha/beta;x", "GET", matcher)).containsExactly(AUTHENTICATED);
        // security path selects /alpha/*, decoded-slash path selects /alpha/beta/*
        assertThat(checkers("/alpha/beta%2Fdata", "GET", matcher)).containsExactly(AUTHENTICATED);
    }

    @Test
    public void testNonAsciiIsNotTruncatedIntoDotSegments() {
        // U+012E must not become '.' on a later decoding pass
        var matcher = matcher(
                "/admin/*", new HttpMatcher(null, Set.of(), AUTHENTICATED),
                "/public/*", new HttpMatcher(null, Set.of(), PERMIT));
        assertThat(checkers("/admin/%2541/%C4%AE%C4%AE/%C4%AE%C4%AE/public/x", "GET", matcher))
                .containsExactly(AUTHENTICATED);
    }

    private static List<HttpSecurityPolicy> checkers(String normalizedPath, String method,
            ImmutablePathMatcher<List<HttpMatcher>> matcher) {
        RoutingContext context = mock(RoutingContext.class);
        HttpServerRequest request = mock(HttpServerRequest.class);
        when(context.normalizedPath()).thenReturn(normalizedPath);
        when(context.request()).thenReturn(request);
        when(request.method()).thenReturn(HttpMethod.valueOf(method));
        return findHttpMatchers(context, matcher).stream().map(HttpMatcher::checker).toList();
    }

    private static ImmutablePathMatcher<List<HttpMatcher>> matcher(String path1, HttpMatcher matcher1, String path2,
            HttpMatcher matcher2) {
        var builder = ImmutablePathMatcher.<List<HttpMatcher>> builder().handlerAccumulator(List::addAll);
        builder.addPath(path1, new ArrayList<>(List.of(matcher1)));
        builder.addPath(path2, new ArrayList<>(List.of(matcher2)));
        return builder.build();
    }

    private static HttpSecurityPolicy policy(String name) {
        HttpSecurityPolicy policy = mock(HttpSecurityPolicy.class, name);
        when(policy.name()).thenReturn(name);
        return policy;
    }
}
