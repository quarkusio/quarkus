package io.quarkus.resteasy.reactive.server.test.security;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.function.BiConsumer;

import org.jboss.resteasy.reactive.server.core.Deployment;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import io.quarkus.resteasy.reactive.server.runtime.ResteasyReactiveRecorder;
import io.quarkus.resteasy.reactive.server.runtime.observability.ObservabilityIntegrationRecorder;
import io.quarkus.runtime.RuntimeValue;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.vertx.http.runtime.security.HttpSecurityRecorder.DefaultAuthFailureHandler;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.vertx.ext.web.RoutingContext;

class AuthFailureTemplatePathTest {

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void resolvesTemplateOnlyOnFailureWithObservability(boolean enabled) {
        Deployment deployment = mock(Deployment.class);
        RoutingContext context = mock(RoutingContext.class);
        when(context.get(QuarkusHttpUser.AUTH_FAILURE_HANDLER)).thenReturn(mock(DefaultAuthFailureHandler.class));
        var filter = new ResteasyReactiveRecorder().defaultAuthFailureHandler(new RuntimeValue<>(deployment), enabled);

        try (var recorder = mockStatic(ObservabilityIntegrationRecorder.class)) {
            filter.handle(context);
            verify(context).next();
            recorder.verifyNoInteractions();

            ArgumentCaptor<BiConsumer<RoutingContext, Throwable>> handler = ArgumentCaptor.captor();
            verify(context).put(eq(QuarkusHttpUser.AUTH_FAILURE_HANDLER), handler.capture());
            var failure = new AuthenticationFailedException();
            handler.getValue().accept(context, failure);
            verify(context).fail(failure);
            if (enabled) {
                recorder.verify(() -> ObservabilityIntegrationRecorder.setTemplatePath(context, deployment));
            } else {
                recorder.verifyNoInteractions();
            }
        }
    }
}
