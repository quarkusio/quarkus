package io.quarkus.gradle.tooling.dependency;

import java.util.List;
import java.util.Map;

import org.gradle.api.Project;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.internal.artifacts.DefaultModuleVersionIdentifier;

import io.quarkus.bootstrap.model.AppModelLaunchMode;
import io.quarkus.maven.dependency.ArtifactKey;

public class ProjectExtensionDependency extends ExtensionDependency<Project> {
    private final Boolean isIncludedBuild;

    public ProjectExtensionDependency(
            Project extensionProject,
            Project deploymentModule,
            Boolean isIncludedBuild,
            List<Dependency> conditionalDependencies,
            Map<AppModelLaunchMode, List<Dependency>> launchModeConditionalDeps,
            List<ArtifactKey> dependencyConditions) {
        super(DefaultModuleVersionIdentifier.newId(
                extensionProject.getGroup().toString(),
                extensionProject.getName(),
                extensionProject.getVersion().toString()),
                deploymentModule,
                conditionalDependencies,
                launchModeConditionalDeps,
                dependencyConditions);

        this.isIncludedBuild = isIncludedBuild;
    }

    public Boolean isIncludedBuild() {
        return isIncludedBuild;
    }

    @Override
    public String getDeploymentGroup() {
        return String.valueOf(getDeploymentModule().getGroup());
    }

    @Override
    public String getDeploymentName() {
        return getDeploymentModule().getName();
    }

    @Override
    public String getDeploymentVersion() {
        return String.valueOf(getDeploymentModule().getVersion());
    }

    @Override
    public boolean isProjectDependency() {
        return true;
    }
}
