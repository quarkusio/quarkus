package io.quarkus.devtools.project.update.rewrite;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import io.quarkus.bootstrap.resolver.maven.MavenArtifactResolver;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.update.ExtensionUpdateInfo;
import io.quarkus.devtools.project.update.PlatformInfo;
import io.quarkus.devtools.project.update.ProjectExtensionsUpdateInfo;
import io.quarkus.devtools.project.update.rewrite.QuarkusUpdatesRepository.FetchResult;
import io.quarkus.devtools.project.update.rewrite.operations.DropDependencyVersionOperation;
import io.quarkus.devtools.project.update.rewrite.operations.UpdateDependencyVersionOperation;
import io.quarkus.devtools.project.update.rewrite.operations.UpdateJavaVersionOperation;
import io.quarkus.devtools.project.update.rewrite.operations.UpdatePropertyOperation;
import io.quarkus.devtools.project.update.rewrite.operations.UpgradeGradlePluginOperation;
import io.quarkus.devtools.project.update.rewrite.operations.UpgradeMavenPluginOperation;
import io.quarkus.maven.dependency.ArtifactCoords;

public final class QuarkusUpdates {

    private QuarkusUpdates() {
    }

    public static FetchResult createRecipe(MessageWriter log, Path target, MavenArtifactResolver artifactResolver,
            BuildTool buildTool, String quarkusUpdateRecipes, String additionalUpdateRecipes,
            ProjectUpdateRequest request)
            throws IOException {
        final FetchResult result = QuarkusUpdatesRepository.fetchRecipes(
                log,
                artifactResolver,
                buildTool,
                quarkusUpdateRecipes,
                additionalUpdateRecipes,
                request.currentVersion,
                request.targetVersion,
                request.projectExtensionsUpdateInfo
                        .getVersionUpdates());
        QuarkusUpdateRecipe recipe = createProjectRecipe(request);
        for (String s : result.getRecipes()) {
            recipe.addRecipes(QuarkusUpdateRecipeIO.readRecipesYaml(s));
        }

        QuarkusUpdateRecipeIO.write(log, target, recipe);
        return result;
    }

    /**
     * Creates a recipe applying only the requested migrations, without updating any version of the project.
     */
    public static FetchResult createMigrationRecipe(MessageWriter log, Path target, MavenArtifactResolver artifactResolver,
            BuildTool buildTool, String quarkusUpdateRecipes, String additionalUpdateRecipes,
            Collection<String> projectDependencies, List<String> migrationIds)
            throws IOException {
        final FetchResult result = QuarkusUpdatesRepository.fetchMigrations(
                log,
                artifactResolver,
                buildTool,
                quarkusUpdateRecipes,
                additionalUpdateRecipes,
                projectDependencies,
                migrationIds);
        QuarkusUpdateRecipe recipe = new QuarkusUpdateRecipe().buildTool(buildTool);
        for (String s : result.getRecipes()) {
            recipe.addMigrationRecipes(QuarkusUpdateRecipeIO.readRecipesYaml(s));
        }
        QuarkusUpdateRecipeIO.write(log, target, recipe);
        return result;
    }

    /**
     * The operations updating the project itself: Quarkus and platform versions, the Java version, the build plugin
     * versions the platform recommends, and the extension versions. The migration recipes of the update recipes
     * artifact are added separately.
     */
    static QuarkusUpdateRecipe createProjectRecipe(ProjectUpdateRequest request) {
        QuarkusUpdateRecipe recipe = new QuarkusUpdateRecipe()
                .buildTool(request.buildTool);
        if (request.updateJavaVersion.isPresent()) {
            final String javaVersion = request.updateJavaVersion.get().toString();
            recipe.addOperation(new UpdateJavaVersionOperation(javaVersion));
        }
        switch (request.buildTool) {
            case MAVEN:
                recipe.addOperation(
                        new UpdateDependencyVersionOperation("io.quarkus.platform", "quarkus-bom", request.targetVersion))
                        .addOperation(new UpdateDependencyVersionOperation("io.quarkus", "quarkus-bom", request.targetVersion))
                        .addOperation(new UpdateDependencyVersionOperation("io.quarkus", "quarkus-universe-bom",
                                request.targetVersion))
                        .addOperation(new UpdatePropertyOperation("quarkus.platform.version", request.targetVersion))
                        .addOperation(new UpdatePropertyOperation("quarkus.version", request.targetVersion))
                        .addOperation(new UpdatePropertyOperation("quarkus-plugin.version", request.targetVersion));
                if (request.kotlinVersion != null) {
                    recipe.addOperation(new UpdatePropertyOperation("kotlin.version", request.kotlinVersion));
                }
                // upgrade only: a project that is already using a newer version of these plugins must not be downgraded
                if (request.compilerPluginVersion != null) {
                    recipe.addOperation(new UpgradeMavenPluginOperation("org.apache.maven.plugins", "maven-compiler-plugin",
                            request.compilerPluginVersion));
                }
                if (request.surefirePluginVersion != null) {
                    recipe.addOperation(new UpgradeMavenPluginOperation("org.apache.maven.plugins", "maven-surefire-plugin",
                            request.surefirePluginVersion));
                }
                break;
            case GRADLE:
            case GRADLE_KOTLIN_DSL:
                recipe.addOperation(new UpdatePropertyOperation("quarkusPlatformVersion", request.targetVersion))
                        .addOperation(new UpdatePropertyOperation("quarkusPluginVersion", request.targetVersion));
                if (request.kotlinVersion != null) {
                    recipe.addOperation(
                            new UpgradeGradlePluginOperation("org.jetbrains.kotlin.*", request.kotlinVersion));
                }
                break;
        }

        for (PlatformInfo platform : request.platformVersionUpdates) {
            final ArtifactCoords importedBom = platform.getImported();
            recipe.addOperation(new UpdateDependencyVersionOperation(importedBom.getGroupId(),
                    importedBom.getArtifactId(), platform.getRecommendedVersion()));
        }

        for (ExtensionUpdateInfo versionUpdates : request.projectExtensionsUpdateInfo
                .getSimpleVersionUpdates()) {
            if (versionUpdates.getVersionUpdateType()
                    .equals(ExtensionUpdateInfo.VersionUpdateType.RECOMMEND_PLATFORM_MANAGED)) {
                recipe.addOperation(new DropDependencyVersionOperation(
                        versionUpdates.getCurrentDep().getArtifact().getGroupId(),
                        versionUpdates.getCurrentDep().getArtifact().getArtifactId()));
            } else {
                recipe.addOperation(new UpdateDependencyVersionOperation(
                        versionUpdates.getCurrentDep().getArtifact().getGroupId(),
                        versionUpdates.getCurrentDep().getArtifact().getArtifactId(),
                        versionUpdates.getRecommendedDependency().getVersion()));
            }

        }

        return recipe;
    }

    public static class ProjectUpdateRequest {

        public final BuildTool buildTool;
        public final String currentVersion;
        public final String targetVersion;
        public final String kotlinVersion;
        public final String compilerPluginVersion;
        public final String surefirePluginVersion;
        public final Optional<Integer> updateJavaVersion;
        public final ProjectExtensionsUpdateInfo projectExtensionsUpdateInfo;
        public final List<PlatformInfo> platformVersionUpdates;

        public ProjectUpdateRequest(String currentVersion, String targetVersion, String kotlinVersion,
                Optional<Integer> updateJavaVersion, ProjectExtensionsUpdateInfo projectExtensionsUpdateInfo) {
            this(BuildTool.MAVEN, currentVersion, targetVersion, kotlinVersion, updateJavaVersion,
                    projectExtensionsUpdateInfo);
        }

        public ProjectUpdateRequest(BuildTool buildTool, String currentVersion, String targetVersion,
                String kotlinVersion,
                Optional<Integer> updateJavaVersion, ProjectExtensionsUpdateInfo projectExtensionsUpdateInfo) {
            this(buildTool, currentVersion, targetVersion, kotlinVersion, null, null, updateJavaVersion,
                    projectExtensionsUpdateInfo);
        }

        public ProjectUpdateRequest(BuildTool buildTool, String currentVersion, String targetVersion,
                String kotlinVersion, String compilerPluginVersion, String surefirePluginVersion,
                Optional<Integer> updateJavaVersion, ProjectExtensionsUpdateInfo projectExtensionsUpdateInfo) {
            this(buildTool, currentVersion, targetVersion, kotlinVersion, compilerPluginVersion, surefirePluginVersion,
                    updateJavaVersion, projectExtensionsUpdateInfo, List.of());
        }

        public ProjectUpdateRequest(BuildTool buildTool, String currentVersion, String targetVersion,
                String kotlinVersion, String compilerPluginVersion, String surefirePluginVersion,
                Optional<Integer> updateJavaVersion, ProjectExtensionsUpdateInfo projectExtensionsUpdateInfo,
                List<PlatformInfo> platformVersionUpdates) {
            this.buildTool = buildTool;
            this.currentVersion = currentVersion;
            this.targetVersion = targetVersion;
            this.kotlinVersion = kotlinVersion;
            this.compilerPluginVersion = compilerPluginVersion;
            this.surefirePluginVersion = surefirePluginVersion;
            this.updateJavaVersion = updateJavaVersion;
            this.projectExtensionsUpdateInfo = projectExtensionsUpdateInfo;
            this.platformVersionUpdates = platformVersionUpdates;
        }
    }
}
