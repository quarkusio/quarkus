package io.quarkus.csrf.reactive.runtime;

import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.spi.ServerRestHandler;

import io.quarkus.csrf.reactive.CsrfExempt;

/**
 * Marks requests matched to a {@link CsrfExempt} resource method, it runs before {@link CsrfRequestResponseReactiveFilter}.
 */
public class CsrfExemptHandler implements ServerRestHandler {

    /**
     * Request property set only for the exempt resource methods, its value is {@link CsrfExempt#verifyOrigin()}.
     */
    static final String VERIFY_ORIGIN_KEY = "io.quarkus.csrf.reactive.exempt.verify-origin";

    private final boolean verifyOrigin;

    CsrfExemptHandler(boolean verifyOrigin) {
        this.verifyOrigin = verifyOrigin;
    }

    @Override
    public void handle(ResteasyReactiveRequestContext requestContext) {
        requestContext.setProperty(VERIFY_ORIGIN_KEY, verifyOrigin);
    }
}
