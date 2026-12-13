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
 * Reproduces the setup in which an extension ({@code ext-b}) is pulled in both transitively through another
 * extension ({@code ext-a -> ext-a-common -> ext-b}, depth 3) and directly through a non-extension library
 * ({@code lib-helper -> ext-b}, depth 2), while {@code ext-a-deployment} depends directly on
 * {@code ext-b-deployment} (depth 2).
 * <p>
 * In the runtime graph, {@code lib-helper -> ext-b} wins conflict resolution, making {@code ext-b} a top-level
 * deployment injection point. In the build graph, {@code ext-a-deployment -> ext-b-deployment} (earlier at depth 2)
 * wins over {@code lib-helper -> ext-b-deployment}. When {@code ext-b} declares a conditional dependency on
 * {@code ext-cond}, {@code ext-cond-deployment} must be attached to the winning {@code ext-b-deployment} node
 * rather than discarded with the losing one.
 */
public class ConditionalDependencyDeploymentArtifactWhenParentDeploymentNodeLosesConflictTestCase
        extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsQuarkusExt extCond = new TsQuarkusExt("ext-cond");
        install(extCond, false);
        addCollectedDep(extCond.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extCond.getDeployment());

        final TsQuarkusExt extB = new TsQuarkusExt("ext-b");
        extB.setConditionalDeps(extCond);
        install(extB, false);
        addCollectedDep(extB.getRuntime(),
                DependencyFlags.RUNTIME_EXTENSION_ARTIFACT | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extB.getDeployment());

        final TsQuarkusExt extACommon = new TsQuarkusExt("ext-a-common");
        extACommon.addDependency(extB);
        install(extACommon, false);
        addCollectedDep(extACommon.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extACommon.getDeployment());

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.addDependency(extACommon);
        // ext-a-deployment directly depends on ext-b-deployment at depth 2, ahead of lib-helper -> ext-b-deployment
        extA.getDeployment().addDependency(extB.getDeployment());
        install(extA, false);
        installAsDep(extA.getRuntime(),
                DependencyFlags.DIRECT
                        | DependencyFlags.RUNTIME_EXTENSION_ARTIFACT
                        | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());

        final TsArtifact libHelper = TsArtifact.jar("lib-helper").addDependency(extB.getRuntime());
        install(libHelper, false);
        installAsDep(libHelper, DependencyFlags.DIRECT);
    }

    @Override
    protected void assertBuildDependencies(Collection<ResolvedDependency> buildDeps) {
        final ArtifactCoords extCond = ArtifactCoords.jar(TsArtifact.DEFAULT_GROUP_ID, "ext-cond",
                TsArtifact.DEFAULT_VERSION);
        final ArtifactCoords extCondDeployment = ArtifactCoords.jar(TsArtifact.DEFAULT_GROUP_ID, "ext-cond-deployment",
                TsArtifact.DEFAULT_VERSION);
        for (var d : buildDeps) {
            if (d.getArtifactId().equals("ext-b")) {
                assertThat(d.getDependencies()).contains(extCond);
            } else if (d.getArtifactId().equals("ext-b-deployment")) {
                assertThat(d.getDependencies()).contains(extCondDeployment);
            }
        }
    }
}
