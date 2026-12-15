package io.quarkus.devtools.project.buildfile;

import java.nio.file.Path;

import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.extensions.ExtensionScope;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.registry.catalog.ExtensionCatalog;

public abstract class AbstractGroovyGradleBuildFile extends AbstractGradleBuildFile {

    static final String BUILD_GRADLE_PATH = "build.gradle";
    static final String SETTINGS_GRADLE_PATH = "settings.gradle";

    public AbstractGroovyGradleBuildFile(Path projectDirPath, ExtensionCatalog catalog) {
        super(projectDirPath, catalog);
    }

    public AbstractGroovyGradleBuildFile(Path projectDirPath, ExtensionCatalog catalog,
            Path rootProjectPath) {
        super(projectDirPath, catalog, rootProjectPath);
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
        return importBomInModel(getModel(), coords);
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
                String.format("    implementation enforcedPlatform(%s)%n",
                        createDependencyCoordinatesString(coords, false, '\'')));
    }

    static boolean addDependencyInModel(Model model, ArtifactCoords coords, boolean managed, ExtensionScope scope) {
        return addDependencyInModel(model,
                String.format("    %s %s%n", getConfigurationName(scope),
                        createDependencyCoordinatesString(coords, managed, '\'')));
    }
}
