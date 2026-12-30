package io.quarkus.bootstrap.resolver.maven;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.util.artifact.JavaScopes;

import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ResolvedDependencyBuilder;

/**
 * Container for all the dependencies the Maven resolver came across when resolving application dependencies.
 */
class ApplicationDependencyMap {
    private static final Pattern TIMESTAMPED_SNAPSHOT = Pattern.compile("(.+)-\\d{8}\\.\\d{6}-\\d+");

    private final Map<ArtifactCoords, ArtifactDependencyMap> deps = new ConcurrentHashMap<>();

    ArtifactDependencyMap getOrCreate(Dependency dep) {
        final Artifact a = dep.getArtifact();
        return deps.computeIfAbsent(
                ArtifactCoords.of(a.getGroupId(), a.getArtifactId(), a.getClassifier(), a.getExtension(),
                        toKeyVersion(a.getVersion())),
                k -> new ArtifactDependencyMap(this, dep));
    }

    ArtifactDependencyMap getOrCreate(Artifact artifact) {
        return deps.computeIfAbsent(
                ArtifactCoords.of(artifact.getGroupId(), artifact.getArtifactId(), artifact.getClassifier(),
                        artifact.getExtension(), toKeyVersion(artifact.getVersion())),
                k -> new ArtifactDependencyMap(this, new Dependency(artifact, JavaScopes.COMPILE)));
    }

    ArtifactDependencyMap get(ResolvedDependencyBuilder builder) {
        return get(ArtifactCoords.of(builder.getGroupId(), builder.getArtifactId(), builder.getClassifier(),
                builder.getType(), toKeyVersion(builder.getVersion())));
    }

    ArtifactDependencyMap get(ArtifactCoords coords) {
        return deps.get(ArtifactCoords.of(coords.getGroupId(), coords.getArtifactId(), coords.getClassifier(),
                coords.getType(), toKeyVersion(coords.getVersion())));
    }

    /**
     * Normalizes timestamped snapshot versions (e.g. {@code 1.0.0-20261223.165755-1}) to their base
     * version ({@code 1.0.0-SNAPSHOT}) so that the same artifact is matched regardless of whether
     * it was resolved from a local repository or downloaded from a remote one.
     */
    private static String toKeyVersion(String version) {
        if (version == null) {
            return null;
        }
        final Matcher matcher = TIMESTAMPED_SNAPSHOT.matcher(version);
        return matcher.matches() ? matcher.group(1) + "-SNAPSHOT" : version;
    }
}
