package org.jboss.resteasy.reactive.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.spi.ServerHttpRequest;
import org.jboss.resteasy.reactive.server.spi.ServerHttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

public class ResteasyReactiveRequestContextTest {

    @Test
    void testAbsoluteUriWithOverrides() {
        var request = Mockito.mock(ServerHttpRequest.class);
        var context = createContext(request);
        Mockito.when(request.getRequestNormalisedPath()).thenReturn("/path;a");
        Mockito.when(request.getRequestAbsoluteUri()).thenReturn("http://host:port/path;a?foo=bar");

        context.initPathSegments();
        // validate that we keep all parts of the request except the matrix parameters
        assertEquals("http://host:port/path?foo=bar", context.getAbsoluteURI());

        context.setRequestUri(URI.create("https://host1:port1/path1"));
        assertEquals("https://host1:port1/path1", context.getAbsoluteURI());
    }

    @ParameterizedTest
    @ValueSource(strings = { "a,b", "a%2Cb", "a%252Cb", "a%20b", "a+b", "a!b", "a%7Eb", "a;b" })
    void testEncodedQueryParamIsReturnedAsSent(String value) {
        var request = Mockito.mock(ServerHttpRequest.class);
        Mockito.when(request.query()).thenReturn("v=" + value);

        assertEquals(value, createContext(request).getQueryParameter("v", true, true));
    }

    @Test
    void testEncodedQueryParamList() {
        var request = Mockito.mock(ServerHttpRequest.class);
        Mockito.when(request.query()).thenReturn("v=a%2Cb&other=x&V=c,d&%76=e%20f");

        // names are decoded and compared ignoring case
        assertEquals(List.of("a%2Cb", "c,d", "e%20f"), createContext(request).getQueryParameter("v", false, true));
    }

    @Test
    void testEncodedQueryParamEmptyValues() {
        var request = Mockito.mock(ServerHttpRequest.class);
        Mockito.when(request.query()).thenReturn("v&v=&v=a");
        var context = createContext(request);

        assertEquals(List.of("a"), context.getQueryParameter("v", false, true));
        // the first value is empty
        assertNull(context.getQueryParameter("v", true, true));
        assertNull(context.getQueryParameter("missing", true, true));
    }

    @Test
    void testSeveralEncodedQueryParams() {
        var request = Mockito.mock(ServerHttpRequest.class);
        Mockito.when(request.query()).thenReturn("a=x,y&B=p%2Cq");
        var context = createContext(request);

        assertEquals("x,y", context.getQueryParameter("a", true, true));
        assertEquals("p%2Cq", context.getQueryParameter("b", true, true));
    }

    @Test
    void testRawQueryParameters() {
        var request = Mockito.mock(ServerHttpRequest.class);
        Mockito.when(request.query()).thenReturn("v=a%2Cb&V=c,d&%6Fther&x=");
        var context = createContext(request);

        var params = context.getRawQueryParameters();
        assertEquals(List.of("a%2Cb", "c,d"), params.get("v"));
        assertEquals(List.of(""), params.get("other"));
        assertEquals(List.of(""), params.get("x"));
        assertEquals(Set.of("v", "other", "x"), params.keySet());
        // built once
        assertEquals(params, context.getRawQueryParameters());
    }

    @Test
    void testNotEncodedQueryParamIsNotReadFromTheRawQuery() {
        var request = Mockito.mock(ServerHttpRequest.class);
        Mockito.when(request.getQueryParam("v")).thenReturn("a,b");

        assertEquals("a,b", createContext(request).getQueryParameter("v", true, false));
        Mockito.verify(request, Mockito.never()).query();
    }

    @Test
    void testEncodedQueryParamWithRequestUriOverride() {
        var request = Mockito.mock(ServerHttpRequest.class);
        Mockito.when(request.query()).thenReturn("v=original");
        var context = createContext(request);
        assertEquals("original", context.getQueryParameter("v", true, true));

        context.setRequestUri(URI.create("http://host/path?v=new%2Cvalue"));
        assertEquals("new%2Cvalue", context.getQueryParameter("v", true, true));

        context.setRequestUri(URI.create("http://host/path"));
        assertNull(context.getQueryParameter("v", true, true));
    }

    private static ResteasyReactiveRequestContext createContext(ServerHttpRequest request) {
        return new ResteasyReactiveRequestContext(null, null, null, null, null) {

            @Override
            public ServerHttpResponse serverResponse() {
                return null;
            }

            @Override
            public ServerHttpRequest serverRequest() {
                return request;
            }

            @Override
            public boolean resumeExternalProcessing() {
                return false;
            }

            @Override
            public Runnable registerTimer(long millis, Runnable task) {
                return null;
            }

            @Override
            protected Executor getEventLoop() {
                return null;
            }

            @Override
            protected void setQueryParamsFrom(String uri) {

            }
        };
    }

}
