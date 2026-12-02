package io.quarkus.bootstrap.app;

import io.quarkus.sbom.PomMetadataResolver;

public class DependencyInfoProviderBuilder {

    private PomMetadataResolver pomMetadataResolver;

    public DependencyInfoProviderBuilder setPomMetadataResolver(PomMetadataResolver pomMetadataResolver) {
        this.pomMetadataResolver = pomMetadataResolver;
        return this;
    }

    public DependencyInfoProvider build() {
        var resolver = pomMetadataResolver;
        return new DependencyInfoProvider() {
            @Override
            public PomMetadataResolver getPomMetadataResolver() {
                return resolver;
            }
        };
    }
}
