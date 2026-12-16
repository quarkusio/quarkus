package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.DependencyFlags;

/**
 * A conditional dependency declares its own conditional dependency, whose condition is satisfied.
 * However, the condition of the declaring conditional dependency is not satisfied, so neither of them
 * must be added to the application.
 * <p>
 * Conditional dependencies of a conditional extension are considered only once the extension is activated,
 * so the nested conditional dependency must not even be resolved: it is not installed in the repository.
 */
public class ConditionalDependencyOfInactiveConditionalDependencyTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        // never added to the application, so the condition of ext-b is never satisfied
        final TsQuarkusExt extD = new TsQuarkusExt("ext-d");
        install(extD, false);

        // ext-c and lib-c are not installed, resolving them would fail
        final TsArtifact libC = TsArtifact.jar("lib-c");
        final TsQuarkusExt extC = new TsQuarkusExt("ext-c");
        extC.getRuntime().addDependency(libC);

        final TsQuarkusExt extB = new TsQuarkusExt("ext-b");
        extB.setDependencyCondition(extD);
        extB.setConditionalDeps(extC);
        install(extB, false);

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.setConditionalDeps(extB);
        install(extA, false);
        installAsDep(extA.getRuntime(),
                DependencyFlags.RUNTIME_EXTENSION_ARTIFACT | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());
    }
}
