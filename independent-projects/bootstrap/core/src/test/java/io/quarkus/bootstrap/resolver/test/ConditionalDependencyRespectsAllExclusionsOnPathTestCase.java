package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsDependency;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.DependencyFlags;

/**
 * An extension, reached through a path with exclusions at more than one level
 * ({@code root -> lib-a} excluding {@code lib-y} and {@code lib-a -> lib-b} excluding {@code lib-x}),
 * declares a conditional dependency that depends on both excluded artifacts.
 * <p>
 * Conditional dependencies are collected separately from the rest of the dependency tree, applying the exclusions
 * found on the path to the extension that declared them. This test makes sure all of those exclusions are applied,
 * not only the ones closest to the extension.
 */
public class ConditionalDependencyRespectsAllExclusionsOnPathTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsArtifact libX = TsArtifact.jar("lib-x");
        install(libX, false);
        final TsArtifact libY = TsArtifact.jar("lib-y");
        install(libY, false);

        final TsQuarkusExt extC = new TsQuarkusExt("ext-c");
        extC.getRuntime().addDependency(libX).addDependency(libY);
        install(extC, false);
        addCollectedDep(extC.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extC.getDeployment());

        final TsQuarkusExt extE = new TsQuarkusExt("ext-e");
        extE.setConditionalDeps(extC);
        install(extE, false);
        addCollectedDep(extE.getRuntime(),
                DependencyFlags.RUNTIME_EXTENSION_ARTIFACT | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extE.getDeployment());

        final TsArtifact libB = TsArtifact.jar("lib-b").addDependency(extE);
        install(libB, true);

        final TsArtifact libA = TsArtifact.jar("lib-a").addDependency(new TsDependency(libB).exclude(libX));
        install(libA, false);
        installAsDep(new TsDependency(libA).exclude(libY), null, true);
    }
}
