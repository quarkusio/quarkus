package io.quarkus.devtools.project.update;

import static io.quarkus.devtools.project.state.ProjectStates.resolveProjectState;

import java.util.List;
import java.util.Objects;

import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.state.ProjectState;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.platform.tools.ToolsConstants;
import io.quarkus.registry.catalog.ExtensionCatalog;

/**
 * The outcome of comparing the current state of a project with the state recommended by a target extension catalog.
 * <p>
 * This is the side-effect free part of a project update: it does not print anything, does not generate an update
 * recipe and does not modify the project. It is what {@code quarkus update} reports before it offers to apply the
 * update, and it can be used by any tooling that wants to tell whether a project can be updated, such as the Dev UI.
 */
public final class ProjectUpdateCheck {

    public enum Status {
        /**
         * The current or the recommended project state does not import the Quarkus platform BOM, so the project
         * cannot be checked.
         */
        MISSING_QUARKUS_PLATFORM_BOM,
        /**
         * The project does not depend on any Quarkus extension.
         */
        NO_EXTENSIONS,
        /**
         * Neither the platform BOMs nor the extensions of the project need to be updated.
         */
        UP_TO_DATE,
        /**
         * The platform BOMs and/or the extensions of the project can be updated.
         */
        UPDATES_AVAILABLE
    }

    private final Status status;
    private final ProjectState currentState;
    private final ProjectState recommendedState;
    private final ArtifactCoords currentQuarkusPlatformBom;
    private final ArtifactCoords recommendedQuarkusPlatformBom;
    private final ProjectPlatformUpdateInfo platformUpdateInfo;
    private final ProjectExtensionsUpdateInfo extensionsUpdateInfo;

    private ProjectUpdateCheck(Status status, ProjectState currentState, ProjectState recommendedState,
            ArtifactCoords currentQuarkusPlatformBom, ArtifactCoords recommendedQuarkusPlatformBom,
            ProjectPlatformUpdateInfo platformUpdateInfo, ProjectExtensionsUpdateInfo extensionsUpdateInfo) {
        this.status = status;
        this.currentState = currentState;
        this.recommendedState = recommendedState;
        this.currentQuarkusPlatformBom = currentQuarkusPlatformBom;
        this.recommendedQuarkusPlatformBom = recommendedQuarkusPlatformBom;
        this.platformUpdateInfo = platformUpdateInfo;
        this.extensionsUpdateInfo = extensionsUpdateInfo;
    }

    /**
     * Compares the current state of a project with the state recommended by the target catalog.
     *
     * @param appModel the application model of the project
     * @param currentCatalog the extension catalog the project is currently based on
     * @param targetCatalog the catalog to update to, typically the latest recommended one
     * @param log message writer used while resolving the recommended state
     * @return the result of the check, never {@code null}
     */
    public static ProjectUpdateCheck resolve(ApplicationModel appModel, ExtensionCatalog currentCatalog,
            ExtensionCatalog targetCatalog, MessageWriter log) {
        Objects.requireNonNull(appModel, "appModel is required");
        Objects.requireNonNull(targetCatalog, "targetCatalog is required");
        final ProjectState currentState = resolveProjectState(appModel, currentCatalog);
        final ArtifactCoords currentBom = getQuarkusPlatformBom(currentState);
        if (currentBom == null) {
            return new ProjectUpdateCheck(Status.MISSING_QUARKUS_PLATFORM_BOM, currentState, null, null, null, null, null);
        }
        final ProjectState recommendedState = ProjectUpdateInfos.resolveRecommendedState(currentState, targetCatalog, log);
        final ArtifactCoords recommendedBom = getQuarkusPlatformBom(recommendedState);
        if (recommendedBom == null) {
            return new ProjectUpdateCheck(Status.MISSING_QUARKUS_PLATFORM_BOM, currentState, recommendedState, currentBom,
                    null, null, null);
        }
        final ProjectPlatformUpdateInfo platformUpdateInfo = ProjectUpdateInfos.resolvePlatformUpdateInfo(currentState,
                recommendedState);
        final ProjectExtensionsUpdateInfo extensionsUpdateInfo = ProjectUpdateInfos.resolveExtensionsUpdateInfo(currentState,
                recommendedState);

        final Status status;
        if (currentState.getExtensions().isEmpty()) {
            status = Status.NO_EXTENSIONS;
        } else if (currentState == recommendedState) {
            status = Status.UP_TO_DATE;
        } else if (platformUpdateInfo.isPlatformUpdatesAvailable() || extensionsUpdateInfo.shouldUpdateExtensions()) {
            status = Status.UPDATES_AVAILABLE;
        } else {
            status = Status.UP_TO_DATE;
        }
        return new ProjectUpdateCheck(status, currentState, recommendedState, currentBom, recommendedBom,
                platformUpdateInfo, extensionsUpdateInfo);
    }

    private static ArtifactCoords getQuarkusPlatformBom(ProjectState state) {
        for (ArtifactCoords c : state.getPlatformBoms()) {
            if (c.getArtifactId().equals(ToolsConstants.DEFAULT_PLATFORM_BOM_ARTIFACT_ID)
                    || c.getArtifactId().equals(ToolsConstants.UNIVERSE_PLATFORM_BOM_ARTIFACT_ID)) {
                return c;
            }
        }
        return null;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isUpdateAvailable() {
        return status == Status.UPDATES_AVAILABLE;
    }

    public ProjectState getCurrentState() {
        return currentState;
    }

    /**
     * @return the recommended project state, {@code null} if the current state has no Quarkus platform BOM
     */
    public ProjectState getRecommendedState() {
        return recommendedState;
    }

    /**
     * @return the Quarkus platform BOM imported by the project, {@code null} if there is none
     */
    public ArtifactCoords getCurrentQuarkusPlatformBom() {
        return currentQuarkusPlatformBom;
    }

    /**
     * @return the recommended Quarkus platform BOM, {@code null} if the status is
     *         {@link Status#MISSING_QUARKUS_PLATFORM_BOM}
     */
    public ArtifactCoords getRecommendedQuarkusPlatformBom() {
        return recommendedQuarkusPlatformBom;
    }

    /**
     * @return the platform BOM updates, {@code null} if the status is {@link Status#MISSING_QUARKUS_PLATFORM_BOM}
     */
    public ProjectPlatformUpdateInfo getPlatformUpdateInfo() {
        return platformUpdateInfo;
    }

    /**
     * @return the extension updates, {@code null} if the status is {@link Status#MISSING_QUARKUS_PLATFORM_BOM}
     */
    public ProjectExtensionsUpdateInfo getExtensionsUpdateInfo() {
        return extensionsUpdateInfo;
    }

    /**
     * @return the extension updates recommended for the project, i.e. those that change the version or the key of an
     *         extension, empty if there are none
     */
    public List<ExtensionUpdateInfo> getRecommendedExtensionUpdates() {
        if (extensionsUpdateInfo == null) {
            return List.of();
        }
        return extensionsUpdateInfo.extensionsByProvider().values().stream()
                .flatMap(List::stream)
                .filter(ExtensionUpdateInfo::isUpdateRecommended)
                .toList();
    }
}
