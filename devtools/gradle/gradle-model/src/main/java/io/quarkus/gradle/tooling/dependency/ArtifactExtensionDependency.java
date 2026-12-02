package io.quarkus.gradle.tooling.dependency;

import java.util.List;
import java.util.Map;

import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ModuleVersionIdentifier;

import io.quarkus.bootstrap.model.AppModelLaunchMode;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;

public class ArtifactExtensionDependency extends ExtensionDependency<ArtifactCoords> {
    public ArtifactExtensionDependency(ModuleVersionIdentifier extensionId,
            ArtifactCoords deploymentModule,
            List<Dependency> conditionalDependencies,
            Map<AppModelLaunchMode, List<Dependency>> launchModeConditionalDeps,
            List<ArtifactKey> dependencyConditions) {
        super(extensionId, deploymentModule, conditionalDependencies, launchModeConditionalDeps, dependencyConditions);
    }

    @Override
    public String getDeploymentGroup() {
        return getDeploymentModule().getGroupId();
    }

    @Override
    public String getDeploymentName() {
        return getDeploymentModule().getArtifactId();
    }

    @Override
    public String getDeploymentVersion() {
        return getDeploymentModule().getVersion();
    }

    @Override
    public boolean isProjectDependency() {
        return false;
    }
}
