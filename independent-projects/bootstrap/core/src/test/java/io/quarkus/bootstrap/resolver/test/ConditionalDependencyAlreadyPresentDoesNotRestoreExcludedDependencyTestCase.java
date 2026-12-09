package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.BootstrapConstants;
import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsDependency;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.DependencyFlags;

/**
 * An extension declares a conditional dependency on {@code lib-l}, which is also a direct dependency of the application
 * with one of its dependencies, {@code lib-z}, excluded.
 * <p>
 * Activating the conditional dependency must not add {@code lib-z} back: {@code lib-l} is already present in the
 * application, so it keeps the dependencies it was resolved with.
 */
public class ConditionalDependencyAlreadyPresentDoesNotRestoreExcludedDependencyTestCase extends CollectDependenciesBase {

    @Override
    protected void setupDependencies() {

        final TsArtifact libZ = TsArtifact.jar("lib-z");
        install(libZ, false);

        final TsArtifact libL = TsArtifact.jar("lib-l").addDependency(libZ);
        install(libL, false);
        installAsDep(new TsDependency(libL).exclude(libZ), null, true, DependencyFlags.DIRECT);

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.setDescriptorProp(BootstrapConstants.CONDITIONAL_DEPENDENCIES, libL.toString());
        install(extA, false);
        installAsDep(extA.getRuntime(),
                DependencyFlags.DIRECT
                        | DependencyFlags.RUNTIME_EXTENSION_ARTIFACT
                        | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());
    }
}
