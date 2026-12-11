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
 * {@code ext-c}, which depends on {@code ext-x}, is declared as a conditional dependency by two extensions:
 * <ul>
 * <li>{@code ext-a}, deep in the dependency tree ({@code root -> lib-1 -> lib-2 -> ext-a});</li>
 * <li>{@code ext-b}, a conditional dependency of {@code ext-p}, a direct dependency of the root.</li>
 * </ul>
 * {@code ext-c} has a dependency condition on {@code ext-b}. In the first round, {@code ext-b} is activated,
 * which satisfies the condition of {@code ext-c}, which is then activated as a dependency of {@code ext-a}.
 * In the second round, {@code ext-c} is activated again as a dependency of {@code ext-b}, which is closer to the root
 * of the dependency tree than {@code ext-a}. This test makes sure {@code ext-c}, its dependencies and the corresponding
 * deployment dependencies are all added to the application, and {@code ext-c} appears as a dependency of both
 * {@code ext-a} and {@code ext-b}, as well as {@code ext-c-deployment} of both {@code ext-a-deployment} and
 * {@code ext-b-deployment}.
 */
public class ConditionalDependencyActivatedByDeeperDeclarerFirstTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsArtifact libXd = TsArtifact.jar("lib-xd");
        install(libXd, false);
        addCollectedDeploymentDep(libXd);
        final TsQuarkusExt extX = new TsQuarkusExt("ext-x");
        extX.getDeployment().addDependency(libXd);
        install(extX, false);
        addCollectedDep(extX.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extX.getDeployment());

        final TsQuarkusExt extB = new TsQuarkusExt("ext-b");
        final TsQuarkusExt extC = new TsQuarkusExt("ext-c");
        extC.addDependency(extX);
        extC.setDependencyCondition(extB);
        install(extC, false);
        addCollectedDep(extC.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extC.getDeployment());

        extB.setConditionalDeps(extC);
        install(extB, false);
        addCollectedDep(extB.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extB.getDeployment());

        final TsQuarkusExt extP = new TsQuarkusExt("ext-p");
        extP.setConditionalDeps(extB);
        install(extP, false);
        installAsDep(extP.getRuntime(),
                DependencyFlags.DIRECT
                        | DependencyFlags.RUNTIME_EXTENSION_ARTIFACT
                        | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extP.getDeployment());

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.setConditionalDeps(extC);
        install(extA, false);
        addCollectedDep(extA.getRuntime(),
                DependencyFlags.RUNTIME_EXTENSION_ARTIFACT | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());

        final TsArtifact lib2 = TsArtifact.jar("lib-2").addDependency(extA);
        install(lib2, true);
        final TsArtifact lib1 = TsArtifact.jar("lib-1").addDependency(lib2);
        install(lib1, false);
        installAsDep(lib1, DependencyFlags.DIRECT);
    }

    @Override
    protected void assertBuildDependencies(Collection<ResolvedDependency> buildDeps) {
        final ArtifactCoords extC = ArtifactCoords.jar(TsArtifact.DEFAULT_GROUP_ID, "ext-c", TsArtifact.DEFAULT_VERSION);
        final ArtifactCoords extCDeployment = ArtifactCoords.jar(TsArtifact.DEFAULT_GROUP_ID, "ext-c-deployment",
                TsArtifact.DEFAULT_VERSION);
        for (var d : buildDeps) {
            switch (d.getArtifactId()) {
                case "ext-a", "ext-b" -> assertThat(d.getDependencies()).contains(extC);
                case "ext-a-deployment", "ext-b-deployment" -> assertThat(d.getDependencies()).contains(extCDeployment);
            }
        }
    }
}
