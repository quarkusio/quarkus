package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsDependency;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.DependencyFlags;

/**
 * A conditional dependency, which is collected separately from the rest of the dependency tree,
 * depends on an artifact that also appears in the main tree, where one of its dependencies is excluded,
 * and on another artifact, new to the application, that depends on the excluded one.
 * <p>
 * If the conditional dependency was collected as is, the excluded artifact would appear twice at the same depth:
 * {@code ext-c -> lib-api -> lib-model} and {@code ext-c -> lib-other -> lib-model}. The first one would win
 * the version conflict resolution, while the second one would be removed from the tree.
 * <p>
 * {@code lib-api} is already present in the application model, so its dependencies, including the winning
 * {@code lib-model}, must not be added to the application model. This test makes sure {@code lib-model} is still
 * added to the application model as a dependency of {@code lib-other}, which isn't affected by the exclusion.
 *
 * @see ConditionalDependencyDoesNotRestoreExcludedDependencyTestCase
 */
public class ConditionalDependencyKeepsDependencyWonUnderResolvedDependencyTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsArtifact libModel = TsArtifact.jar("lib-model");
        install(libModel, true);

        final TsArtifact libApi = TsArtifact.jar("lib-api").addDependency(libModel);
        install(libApi, true);

        final TsArtifact libOther = TsArtifact.jar("lib-other").addDependency(libModel);
        install(libOther, true);

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.getRuntime().addDependency(libApi);
        install(extA, false);
        installAsDep(new TsDependency(extA.getRuntime()).exclude(libModel), null, true,
                DependencyFlags.RUNTIME_EXTENSION_ARTIFACT | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());

        final TsQuarkusExt extC = new TsQuarkusExt("ext-c");
        extC.getRuntime().addDependency(libApi).addDependency(libOther);
        install(extC, false);
        addCollectedDep(extC.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extC.getDeployment());

        final TsQuarkusExt extB = new TsQuarkusExt("ext-b");
        extB.setConditionalDeps(extC);
        install(extB, false);
        installAsDep(extB.getRuntime(),
                DependencyFlags.RUNTIME_EXTENSION_ARTIFACT | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extB.getDeployment());
    }
}
