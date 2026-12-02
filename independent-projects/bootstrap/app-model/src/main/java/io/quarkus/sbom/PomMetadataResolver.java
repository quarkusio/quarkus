package io.quarkus.sbom;

import io.quarkus.maven.dependency.ArtifactCoords;

/**
 * Resolves build-tool-neutral POM metadata for a component.
 * <p>
 * Implementations are supplied by the build tool, which is the only party able to resolve an
 * effective POM. Keeping this interface free of build-tool types means SBOM generation does not
 * need the Maven resolver on its classpath, which matters for re-augmentation of a mutable-jar
 * application, where no build tool is present.
 */
@FunctionalInterface
public interface PomMetadataResolver {

    /**
     * Resolves the POM metadata of the given component.
     *
     * @param coords component coordinates
     * @return the resolved metadata, or null if none could be resolved
     */
    PomMetadata resolvePomMetadata(ArtifactCoords coords);
}
