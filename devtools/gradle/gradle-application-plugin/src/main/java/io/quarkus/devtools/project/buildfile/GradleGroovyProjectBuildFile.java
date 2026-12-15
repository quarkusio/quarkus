package io.quarkus.devtools.project.buildfile;

import org.gradle.api.Project;

import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.extensions.ExtensionScope;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.registry.catalog.ExtensionCatalog;

public class GradleGroovyProjectBuildFile extends GradleProjectBuildFile {

    static final String BUILD_GRADLE_PATH = "build.gradle";
    static final String SETTINGS_GRADLE_PATH = "settings.gradle";

    public GradleGroovyProjectBuildFile(Project project, ExtensionCatalog catalog) {
        super(project, catalog);
    }

    @Override
    String getSettingsGradlePath() {
        return SETTINGS_GRADLE_PATH;
    }

    @Override
    String getBuildGradlePath() {
        return BUILD_GRADLE_PATH;
    }

    @Override
    protected boolean importBom(ArtifactCoords coords) {
        return importBomInModel(getModel(), toBomImportCoords(coords));
    }

    @Override
    protected boolean addDependency(ArtifactCoords coords, boolean managed, ExtensionScope scope) {
        return addDependencyInModel(getModel(), coords, managed, scope);
    }

    @Override
    public BuildTool getBuildTool() {
        return BuildTool.GRADLE;
    }

    static boolean importBomInModel(Model model, ArtifactCoords coords) {
        return addDependencyInModel(model,
                String.format("    implementation %s%n",
                        createDependencyCoordinatesString(coords, false, containsProperty(coords) ? '\"' : '\'')));
    }

    static boolean addDependencyInModel(Model model, ArtifactCoords coords, boolean managed, ExtensionScope scope) {
        return addDependencyInModel(model,
                String.format("    %s %s%n", getConfigurationName(scope),
                        createDependencyCoordinatesString(coords, managed, '\'')));
    }
}
