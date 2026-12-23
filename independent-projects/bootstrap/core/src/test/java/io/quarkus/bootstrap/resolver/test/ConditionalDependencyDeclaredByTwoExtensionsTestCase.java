package io.quarkus.bootstrap.resolver.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collection;

import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.DependencyFlags;
import io.quarkus.maven.dependency.ResolvedDependency;

/**
 * Two extensions declare the same conditional dependency, which is added to the application once,
 * as a dependency of both of them, as well as their deployment artifacts depend on its deployment artifact.
 */
public class ConditionalDependencyDeclaredByTwoExtensionsTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsArtifact libC = TsArtifact.jar("lib-c");
        install(libC, true);

        final TsQuarkusExt extC = new TsQuarkusExt("ext-c");
        extC.getRuntime().addDependency(libC);
        install(extC, false);
        addCollectedDep(extC.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extC.getDeployment());

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.setConditionalDeps(extC);
        install(extA, false);
        installAsDep(extA.getRuntime(),
                DependencyFlags.DIRECT
                        | DependencyFlags.RUNTIME_EXTENSION_ARTIFACT
                        | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());

        final TsQuarkusExt extB = new TsQuarkusExt("ext-b");
        extB.setConditionalDeps(extC);
        install(extB, false);
        installAsDep(extB.getRuntime(),
                DependencyFlags.DIRECT
                        | DependencyFlags.RUNTIME_EXTENSION_ARTIFACT
                        | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extB.getDeployment());
    }

    @Override
    protected void assertBuildDependencies(Collection<ResolvedDependency> buildDeps) {
        final ArtifactCoords extC = ArtifactCoords.jar(TsArtifact.DEFAULT_GROUP_ID, "ext-c", TsArtifact.DEFAULT_VERSION);
        final ArtifactCoords extCDeployment = ArtifactCoords.jar(TsArtifact.DEFAULT_GROUP_ID, "ext-c-deployment",
                TsArtifact.DEFAULT_VERSION);
        for (var d : buildDeps) {
            switch (d.getArtifactId()) {
                case "ext-a", "ext-b" -> assertThat(d.getDependencies()).containsExactly(extC);
                case "ext-a-deployment", "ext-b-deployment" -> assertThat(d.getDependencies()).containsExactlyInAnyOrder(
                        ArtifactCoords.jar(TsArtifact.DEFAULT_GROUP_ID,
                                d.getArtifactId().substring(0, d.getArtifactId().length() - "-deployment".length()),
                                TsArtifact.DEFAULT_VERSION),
                        extCDeployment);
            }
        }
    }
}
