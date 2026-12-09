package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsDependency;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.DependencyFlags;

/**
 * A conditional dependency, which is collected separately from the rest of the dependency tree,
 * depends on an artifact that also appears in the main tree, where one of its dependencies is excluded.
 * <p>
 * The artifact appears closer to the root of the dependency tree in the main tree
 * ({@code ext-a -> lib-api}) than under the conditional dependency ({@code ext-b -> ext-c -> lib-api}),
 * so its node in the main tree wins the version conflict resolution both by the nearest-wins rule
 * and by the rule that an activated conditional dependency never overrides already resolved dependencies.
 * This test makes sure the dependencies of the losing node, which include the dependency excluded
 * from the winning one, are not added to the application model.
 *
 * @see ConditionalDependencyDoesNotOverrideDeeperResolvedDependencyTestCase
 */
public class ConditionalDependencyDoesNotRestoreExcludedDependencyTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsArtifact libModel = TsArtifact.jar("lib-model");
        install(libModel);

        final TsArtifact libApi = TsArtifact.jar("lib-api").addDependency(libModel);
        install(libApi, true);

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.getRuntime().addDependency(libApi);
        install(extA, false);
        installAsDep(new TsDependency(extA.getRuntime()).exclude(libModel), null, true,
                DependencyFlags.RUNTIME_EXTENSION_ARTIFACT | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());

        final TsQuarkusExt extC = new TsQuarkusExt("ext-c");
        extC.getRuntime().addDependency(libApi);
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
