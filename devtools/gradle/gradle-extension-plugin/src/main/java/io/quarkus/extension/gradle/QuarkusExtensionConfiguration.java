package io.quarkus.extension.gradle;

import java.util.List;
import java.util.Map;

import org.gradle.api.Action;
import org.gradle.api.Project;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;

import io.quarkus.extension.gradle.dsl.Capabilities;
import io.quarkus.extension.gradle.dsl.Capability;
import io.quarkus.extension.gradle.dsl.RemovedResource;
import io.quarkus.extension.gradle.dsl.RemovedResources;

public class QuarkusExtensionConfiguration {

    private Property<Boolean> disableValidation;
    private Property<String> deploymentArtifact;
    private Property<String> deploymentModule;
    private Property<String> requiresQuarkusCore;
    private Property<String> localPlatformOverridesFile;
    private ListProperty<String> excludedArtifacts;
    private ListProperty<String> parentFirstArtifacts;
    private ListProperty<String> runnerParentFirstArtifacts;
    private ListProperty<String> lesserPriorityArtifacts;
    private ListProperty<String> conditionalDependencies;
    private ListProperty<String> conditionalDevDependencies;
    private MapProperty<String, List<String>> launchModeConditionalDependencies;
    private ListProperty<String> dependencyCondition;
    private RemovedResources removedResources = new RemovedResources();
    private Capabilities capabilities = new Capabilities();

    private Project project;

    public QuarkusExtensionConfiguration(Project project) {
        this.project = project;
        disableValidation = project.getObjects().property(Boolean.class);
        disableValidation.convention(false);
        deploymentArtifact = project.getObjects().property(String.class);
        deploymentModule = project.getObjects().property(String.class);
        deploymentModule.convention("deployment");
        requiresQuarkusCore = project.getObjects().property(String.class);
        localPlatformOverridesFile = project.getObjects().property(String.class);

        excludedArtifacts = project.getObjects().listProperty(String.class);
        parentFirstArtifacts = project.getObjects().listProperty(String.class);
        runnerParentFirstArtifacts = project.getObjects().listProperty(String.class);
        lesserPriorityArtifacts = project.getObjects().listProperty(String.class);
        conditionalDependencies = project.getObjects().listProperty(String.class);
        conditionalDevDependencies = project.getObjects().listProperty(String.class);
        @SuppressWarnings("unchecked")
        Class<List<String>> listClass = (Class<List<String>>) (Class<?>) List.class;
        launchModeConditionalDependencies = project.getObjects().mapProperty(String.class, listClass);
        dependencyCondition = project.getObjects().listProperty(String.class);
    }

    public void setDisableValidation(boolean disableValidation) {
        this.disableValidation.set(disableValidation);
    }

    public Property<Boolean> isValidationDisabled() {
        return disableValidation;
    }

    public Property<String> getDeploymentArtifact() {
        return deploymentArtifact;
    }

    public void setDeploymentArtifact(String deploymentArtifact) {
        this.deploymentArtifact.set(deploymentArtifact);
    }

    public Property<String> getDeploymentModule() {
        return deploymentModule;
    }

    public void setDeploymentModule(String deploymentModule) {
        this.deploymentModule.set(deploymentModule);
    }

    /**
     * The Quarkus version range this extension requires, e.g. {@code [3.38,3.40)}. If not set, an open-ended
     * range derived from the Quarkus core version found on the classpath is used.
     */
    public Property<String> getRequiresQuarkusCore() {
        return requiresQuarkusCore;
    }

    public void setRequiresQuarkusCore(String requiresQuarkusCore) {
        this.requiresQuarkusCore.set(requiresQuarkusCore);
    }

    /**
     * Path to a {@code catalog-overrides.json}-shaped file with the metadata for the platform this
     * extension targets. This is useful for development of extensions within a platform
     * which has not yet been published.
     */
    public Property<String> getLocalPlatformOverridesFile() {
        return localPlatformOverridesFile;
    }

    public void setLocalPlatformOverridesFile(String localPlatformOverridesFile) {
        this.localPlatformOverridesFile.set(localPlatformOverridesFile);
    }

    public ListProperty<String> getExcludedArtifacts() {
        return excludedArtifacts;
    }

    public void setExcludedArtifacts(List<String> excludedArtifacts) {
        this.excludedArtifacts.addAll(excludedArtifacts);
    }

    public ListProperty<String> getParentFirstArtifacts() {
        return parentFirstArtifacts;
    }

    public void setParentFirstArtifacts(List<String> parentFirstArtifacts) {
        this.parentFirstArtifacts.addAll(parentFirstArtifacts);
    }

    public ListProperty<String> getRunnerParentFirstArtifacts() {
        return runnerParentFirstArtifacts;
    }

    public void setRunnerParentFirstArtifacts(List<String> runnerParentFirstArtifacts) {
        this.runnerParentFirstArtifacts.addAll(runnerParentFirstArtifacts);
    }

    public ListProperty<String> getLesserPriorityArtifacts() {
        return lesserPriorityArtifacts;
    }

    public void setLesserPriorityArtifacts(List<String> lesserPriorityArtifacts) {
        this.lesserPriorityArtifacts.addAll(lesserPriorityArtifacts);
    }

    public ListProperty<String> getConditionalDependencies() {
        return conditionalDependencies;
    }

    public void setConditionalDependencies(List<String> conditionalDependencies) {
        this.conditionalDependencies.addAll(conditionalDependencies);
    }

    /**
     * @deprecated Use {@link #getLaunchModeConditionalDependencies()} with launch mode {@code dev} instead.
     */
    @Deprecated
    public ListProperty<String> getConditionalDevDependencies() {
        return conditionalDevDependencies;
    }

    /**
     * @deprecated Use {@link #setLaunchModeConditionalDependencies(Map)} with launch mode {@code dev} instead.
     */
    @Deprecated
    public void setConditionalDevDependencies(List<String> conditionalDependencies) {
        this.conditionalDevDependencies.addAll(conditionalDependencies);
    }

    /**
     * Conditional dependencies enabled only in the specified launch modes ({@code prod}, {@code run},
     * {@code dev}, {@code test}), keyed by artifact coordinates. Works for both Quarkus extensions and
     * regular Maven artifacts. If all launch modes (or none) are configured for an entry, it is recorded
     * as a regular conditional dependency.
     *
     * @return map of artifact coordinates to launch mode names
     */
    public MapProperty<String, List<String>> getLaunchModeConditionalDependencies() {
        return launchModeConditionalDependencies;
    }

    public void setLaunchModeConditionalDependencies(Map<String, List<String>> launchModeConditionalDependencies) {
        this.launchModeConditionalDependencies.putAll(launchModeConditionalDependencies);
    }

    public ListProperty<String> getDependencyConditions() {
        return dependencyCondition;
    }

    public void setDependencyConditions(List<String> dependencyCondition) {
        this.dependencyCondition.addAll(dependencyCondition);
    }

    public List<Capability> getProvidedCapabilities() {
        return capabilities.getProvidedCapabilities();
    }

    public List<Capability> getRequiredCapabilities() {
        return capabilities.getRequiredCapabilities();
    }

    public void capabilities(Action<Capabilities> capabilitiesAction) {
        capabilitiesAction.execute(this.capabilities);
    }

    public List<RemovedResource> getRemoveResources() {
        return removedResources.getRemovedResources();
    }

    public void removedResources(Action<RemovedResources> removedResourcesAction) {
        removedResourcesAction.execute(this.removedResources);
    }

    public String getDefaultDeployementArtifactName() {
        String projectName = project.getName();
        if (project.getParent() != null && projectName.equals("runtime")) {
            projectName = project.getParent().getName();
        }
        return String.format("%s:%s-deployment:%s", project.getGroup(), projectName,
                project.getVersion());
    }

}
