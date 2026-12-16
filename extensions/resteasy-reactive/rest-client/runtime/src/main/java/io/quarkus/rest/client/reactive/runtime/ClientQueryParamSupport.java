package io.quarkus.rest.client.reactive.runtime;

import org.jboss.resteasy.reactive.client.impl.WebTargetImpl;

@SuppressWarnings("unused")
public final class ClientQueryParamSupport {

    private ClientQueryParamSupport() {
    }

    public static boolean isQueryParamPresent(WebTargetImpl webTarget, String name) {
        return webTarget.getUriBuilderUnsafe().hasClientQueryParam(name);
    }
}
