package io.quarkus.bootstrap.resolver.maven;

import static org.assertj.core.api.Assertions.assertThat;

import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.util.artifact.JavaScopes;
import org.junit.jupiter.api.Test;

import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ResolvedDependencyBuilder;

public class ApplicationDependencyMapTest {

    @Test
    public void builderWithTimestampedSnapshotVersionMatchesBaseVersionEntry() {
        final ApplicationDependencyMap map = new ApplicationDependencyMap();
        final ArtifactDependencyMap entry = map.getOrCreate(
                new Dependency(new DefaultArtifact("org.acme:acme-core:jar:1.0.0-SNAPSHOT"), JavaScopes.COMPILE));

        final ResolvedDependencyBuilder builder = ResolvedDependencyBuilder.newInstance()
                .setGroupId("org.acme")
                .setArtifactId("acme-core")
                .setClassifier("")
                .setType("jar")
                .setVersion("1.0.0-20261223.165755-1");

        assertThat(map.get(builder)).isSameAs(entry);
        assertThat(map.get(ArtifactCoords.of("org.acme", "acme-core", "", "jar", "1.0.0-20261223.165755-1")))
                .isSameAs(entry);
    }

    @Test
    public void timestampedSnapshotEntryMatchesBaseVersionLookup() {
        final ApplicationDependencyMap map = new ApplicationDependencyMap();
        final ArtifactDependencyMap entry = map.getOrCreate(
                new DefaultArtifact("org.acme:acme-core:jar:1.0.0-20261223.165755-1"));

        final ResolvedDependencyBuilder builder = ResolvedDependencyBuilder.newInstance()
                .setGroupId("org.acme")
                .setArtifactId("acme-core")
                .setClassifier("")
                .setType("jar")
                .setVersion("1.0.0-SNAPSHOT");

        assertThat(map.get(builder)).isSameAs(entry);
        // the stored dependency keeps its original version
        assertThat(entry.getDependency().getArtifact().getVersion()).isEqualTo("1.0.0-20261223.165755-1");
    }

    @Test
    public void nonSnapshotVersionsAreNotNormalized() {
        final ApplicationDependencyMap map = new ApplicationDependencyMap();
        map.getOrCreate(new Dependency(new DefaultArtifact("org.acme:acme-core:jar:1.0.0"), JavaScopes.COMPILE));

        assertThat(map.get(ResolvedDependencyBuilder.newInstance()
                .setGroupId("org.acme")
                .setArtifactId("acme-core")
                .setType("jar")
                .setVersion("1.0.0-SNAPSHOT"))).isNull();
        assertThat(map.get(ResolvedDependencyBuilder.newInstance()
                .setGroupId("org.acme")
                .setArtifactId("acme-core")
                .setType("jar")
                .setVersion("1.0.0"))).isNotNull();
    }
}
