package io.quarkus.bootstrap.app;

import io.quarkus.sbom.PomMetadataResolver;

public interface DependencyInfoProvider {

    static DependencyInfoProviderBuilder builder() {
        return new DependencyInfoProviderBuilder();
    }

    default String getId() {
        return "default";
    }

    PomMetadataResolver getPomMetadataResolver();
}
