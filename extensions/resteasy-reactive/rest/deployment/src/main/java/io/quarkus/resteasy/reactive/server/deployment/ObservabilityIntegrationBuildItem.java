package io.quarkus.resteasy.reactive.server.deployment;

import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.resteasy.reactive.server.runtime.RuntimeResourceMatcher;
import io.quarkus.runtime.RuntimeValue;

/**
 * A build item signifying that observability features have been integrated. It holds the matcher that finds the URI
 * Template path of a request.
 */
public final class ObservabilityIntegrationBuildItem extends SimpleBuildItem {

    private final RuntimeValue<RuntimeResourceMatcher> templatePathMatcher;

    public ObservabilityIntegrationBuildItem(RuntimeValue<RuntimeResourceMatcher> templatePathMatcher) {
        this.templatePathMatcher = templatePathMatcher;
    }

    public RuntimeValue<RuntimeResourceMatcher> getTemplatePathMatcher() {
        return templatePathMatcher;
    }
}
