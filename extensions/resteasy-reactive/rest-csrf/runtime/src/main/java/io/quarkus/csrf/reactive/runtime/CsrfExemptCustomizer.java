package io.quarkus.csrf.reactive.runtime;

import java.util.List;

import org.jboss.resteasy.reactive.common.model.ResourceClass;
import org.jboss.resteasy.reactive.server.model.HandlerChainCustomizer;
import org.jboss.resteasy.reactive.server.model.ServerResourceMethod;
import org.jboss.resteasy.reactive.server.spi.ServerRestHandler;

/**
 * Adds {@link CsrfExemptHandler} to the exempt resource methods.
 * <p>
 * Sub-resource locators are skipped. Request filters only run for the sub-resource method, so marking the request in the
 * locator would exempt all the methods of the sub-resource, even if they are not annotated.
 */
public class CsrfExemptCustomizer implements HandlerChainCustomizer {

    // make mutable to allow for bytecode serialization
    private boolean verifyOrigin;

    public CsrfExemptCustomizer() {
    }

    public CsrfExemptCustomizer(boolean verifyOrigin) {
        this.verifyOrigin = verifyOrigin;
    }

    @Override
    public List<ServerRestHandler> handlers(Phase phase, ResourceClass resourceClass,
            ServerResourceMethod serverResourceMethod) {
        if (phase == Phase.AFTER_MATCH && serverResourceMethod.getHttpMethod() != null) {
            return List.of(new CsrfExemptHandler(verifyOrigin));
        }
        return List.of();
    }

    public boolean isVerifyOrigin() {
        return verifyOrigin;
    }

    public void setVerifyOrigin(boolean verifyOrigin) {
        this.verifyOrigin = verifyOrigin;
    }
}
