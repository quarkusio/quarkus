package io.quarkus.resteasy.reactive.server.runtime;

import java.util.Collections;
import java.util.List;

import org.jboss.resteasy.reactive.common.model.ResourceClass;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.model.HandlerChainCustomizer;
import org.jboss.resteasy.reactive.server.model.ServerResourceMethod;
import org.jboss.resteasy.reactive.server.spi.ServerRestHandler;

import io.quarkus.dev.testing.TracingHandler;

/**
 * Tells continuous testing that a request was matched to a resource class.
 * <p>
 * Continuous testing records the application classes a test uses when their methods are entered. A request that is
 * rejected before the resource method is invoked, for example by a security check, never enters it, so without
 * this handler the test that expects the rejection is not run again when the resource class changes.
 */
public class ResourceClassTracingHandler implements ServerRestHandler {

    private final String resourceClassName;

    private ResourceClassTracingHandler(String resourceClassName) {
        this.resourceClassName = resourceClassName;
    }

    @Override
    public void handle(ResteasyReactiveRequestContext requestContext) {
        TracingHandler.trace(resourceClassName);
    }

    public static class Customizer implements HandlerChainCustomizer {
        @Override
        public List<ServerRestHandler> handlers(Phase phase, ResourceClass resourceClass,
                ServerResourceMethod serverResourceMethod) {
            if (phase == Phase.AFTER_MATCH) {
                return Collections.singletonList(new ResourceClassTracingHandler(resourceClass.getClassName()));
            }
            return Collections.emptyList();
        }
    }
}
