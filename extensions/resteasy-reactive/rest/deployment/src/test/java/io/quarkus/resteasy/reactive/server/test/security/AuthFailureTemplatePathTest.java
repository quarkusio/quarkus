package io.quarkus.resteasy.reactive.server.test.security;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.function.BiConsumer;

import org.jboss.resteasy.reactive.server.core.Deployment;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import io.quarkus.resteasy.reactive.server.runtime.ResteasyReactiveRecorder;
import io.quarkus.resteasy.reactive.server.runtime.RuntimeResourceMatcher;
import io.quarkus.runtime.RuntimeValue;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.vertx.http.runtime.security.HttpSecurityRecorder.DefaultAuthFailureHandler;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;

class AuthFailureTemplatePathTest {

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void setsTemplateBeforePermissionChecksWhenObservabilityIsEnabled(boolean enabled) {
        Deployment deployment = mock(Deployment.class);
        RoutingContext context = mock(RoutingContext.class);
        when(context.get(QuarkusHttpUser.AUTH_FAILURE_HANDLER)).thenReturn(mock(DefaultAuthFailureHandler.class));
        var matcher = mock(RuntimeResourceMatcher.class);
        var filter = new ResteasyReactiveRecorder().defaultAuthFailureHandler(new RuntimeValue<>(deployment),
                enabled ? new RuntimeValue<>(matcher) : null);

        var request = mock(HttpServerRequest.class);
        when(deployment.getPrefix()).thenReturn("");
        when(context.normalizedPath()).thenReturn("/secured/item/123");
        when(context.request()).thenReturn(request);
        when(request.method()).thenReturn(HttpMethod.GET);

        filter.handle(context);
        var order = inOrder(matcher, context);
        if (enabled) {
            order.verify(matcher).match("/secured/item/123", "GET");
        }
        order.verify(context).next();

        ArgumentCaptor<BiConsumer<RoutingContext, Throwable>> handler = ArgumentCaptor.captor();
        verify(context).put(eq(QuarkusHttpUser.AUTH_FAILURE_HANDLER), handler.capture());
        var failure = new AuthenticationFailedException();
        handler.getValue().accept(context, failure);
        verify(context).fail(failure);
        verifyNoMoreInteractions(matcher);
    }
}
