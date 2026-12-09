package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsDependency;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.DependencyFlags;

/**
 * A conditional dependency depends on an artifact that also appears in the main dependency tree,
 * where one of its dependencies is excluded.
 * <p>
 * Unlike in {@link ConditionalDependencyDoesNotRestoreExcludedDependencyTestCase}, the artifact appears closer
 * to the root of the dependency tree under the conditional dependency ({@code ext-b -> ext-c -> lib-api})
 * than in the main tree ({@code ext-a -> lib-x -> lib-y -> lib-api}), so the nearest-wins rule would select
 * the node of the conditional dependency, together with the excluded dependency.
 * This test makes sure an activated conditional dependency never overrides dependencies that have already been
 * resolved, regardless of how close to the root of the dependency tree its nodes appear, so the node in
 * the main tree wins and the excluded dependency is not added to the application model.
 */
public class ConditionalDependencyDoesNotOverrideDeeperResolvedDependencyTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsArtifact libModel = TsArtifact.jar("lib-model");
        install(libModel);

        final TsArtifact libApi = TsArtifact.jar("lib-api").addDependency(libModel);
        install(libApi, true);

        final TsArtifact libY = TsArtifact.jar("lib-y").addDependency(libApi);
        install(libY, true);

        final TsArtifact libX = TsArtifact.jar("lib-x").addDependency(libY);
        install(libX, true);

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.getRuntime().addDependency(libX);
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
