package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.model.AppModelLaunchMode;
import io.quarkus.bootstrap.resolver.CollectDependenciesBase;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.maven.dependency.DependencyFlags;

/**
 * An extension declaring launch-mode conditional dependencies, which is how, for example,
 * dev services extensions and marker artifacts are enabled only in the launch modes that support them.
 * <p>
 * Subclasses select the launch mode the application model is resolved for.
 */
public abstract class LaunchModeConditionalDependenciesTestBase extends CollectDependenciesBase {

    /**
     * Whether the launch mode the model is resolved for is among the modes the conditional dependencies
     * are enabled in.
     *
     * @return true, in case the launch mode condition is expected to be satisfied, otherwise - false
     */
    protected abstract boolean isLaunchModeConditionSatisfied();

    @Override
    protected void setupDependencies() {

        // a plain (non-extension) marker artifact enabled only in the launch modes supporting dev services
        final TsArtifact devServicesMarker = TsArtifact.jar("dev-services-marker");
        install(devServicesMarker, false);

        // an extension enabled only when the marker artifact is present
        final TsQuarkusExt devServices = new TsQuarkusExt("ext-dev-services");
        devServices.setDependencyCondition(devServicesMarker);
        install(devServices, false);

        // an extension whose dependency condition is never satisfied
        final TsQuarkusExt extAbsent = new TsQuarkusExt("ext-absent");
        install(extAbsent, false);

        final TsQuarkusExt devServicesWithUnsatisfiedCondition = new TsQuarkusExt("ext-dev-services-unsatisfied");
        devServicesWithUnsatisfiedCondition.setDependencyCondition(extAbsent);
        install(devServicesWithUnsatisfiedCondition, false);

        // the extension declaring launch-mode conditional dependencies on the marker and the unsatisfied extension,
        // and a regular conditional dependency on the extension conditioned on the marker
        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.setConditionalDeps(devServices);
        extA.setConditionalDeps(AppModelLaunchMode.DEV, devServicesMarker,
                devServicesWithUnsatisfiedCondition.getRuntime());
        extA.setConditionalDeps(AppModelLaunchMode.TEST, devServicesMarker,
                devServicesWithUnsatisfiedCondition.getRuntime());
        extA.setConditionalDeps(AppModelLaunchMode.RUN, devServicesMarker,
                devServicesWithUnsatisfiedCondition.getRuntime());
        install(extA, false);
        installAsDep(extA.getRuntime(),
                DependencyFlags.DIRECT
                        | DependencyFlags.RUNTIME_EXTENSION_ARTIFACT
                        | DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
        addCollectedDeploymentDep(extA.getDeployment());

        if (isLaunchModeConditionSatisfied()) {
            addCollectedDep(devServicesMarker);
            addCollectedDep(devServices.getRuntime(), DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
            addCollectedDeploymentDep(devServices.getDeployment());
        }
    }
}
