package io.quarkus.gradle.tooling.dependency;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ModuleDependency;
import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.ResolvedArtifact;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.capabilities.Capability;
import org.gradle.api.internal.artifacts.DefaultModuleVersionIdentifier;
import org.gradle.api.internal.artifacts.dependencies.DefaultExternalModuleDependency;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.jetbrains.annotations.Nullable;

import io.quarkus.bootstrap.BootstrapConstants;
import io.quarkus.bootstrap.model.AppModelLaunchMode;
import io.quarkus.bootstrap.util.BootstrapUtils;
import io.quarkus.fs.util.ZipUtils;
import io.quarkus.gradle.tooling.ToolingUtils;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.runtime.LaunchMode;

public class DependencyUtils {

    private static final String COPY_CONFIGURATION_NAME = "quarkusDependency";
    private static final String TEST_FIXTURE_SUFFIX = "-test-fixtures";

    public static Configuration duplicateConfiguration(Project project, Configuration toDuplicate) {
        Configuration configurationCopy = project.getConfigurations().findByName(COPY_CONFIGURATION_NAME);
        if (configurationCopy != null) {
            project.getConfigurations().remove(configurationCopy);
        }
        return duplicateConfiguration(project, COPY_CONFIGURATION_NAME, toDuplicate);
    }

    public static Configuration duplicateConfiguration(Project project, String name, Configuration toDuplicate) {
        final Configuration configurationCopy = project.getConfigurations().create(name);
        configurationCopy.getDependencies().addAll(toDuplicate.getAllDependencies());
        configurationCopy.getDependencyConstraints().addAll(toDuplicate.getAllDependencyConstraints());
        return configurationCopy;
    }

    public static boolean isTestFixtureDependency(Dependency dependency) {
        if (!(dependency instanceof ModuleDependency)) {
            return false;
        }
        ModuleDependency module = (ModuleDependency) dependency;
        for (Capability requestedCapability : module.getRequestedCapabilities()) {
            if (requestedCapability.getName().endsWith(TEST_FIXTURE_SUFFIX)) {
                return true;
            }
        }
        return false;
    }

    public static String asDependencyNotation(Dependency dependency) {
        return String.join(":", dependency.getGroup(), dependency.getName(), dependency.getVersion());
    }

    public static String asDependencyNotation(ArtifactCoords artifactCoords) {
        return String.join(":", artifactCoords.getGroupId(), artifactCoords.getArtifactId(), artifactCoords.getVersion());
    }

    public static ExtensionDependency<?> getExtensionInfoOrNull(Project project, ResolvedArtifact artifact) {
        ModuleVersionIdentifier artifactId = artifact.getModuleVersion().getId();

        ExtensionDependency<?> projectDependency;

        if (artifact.getId().getComponentIdentifier() instanceof ProjectComponentIdentifier) {
            ProjectComponentIdentifier componentId = (ProjectComponentIdentifier) artifact.getId().getComponentIdentifier();

            Project dependencyProject = ToolingUtils.findProject(project, componentId);
            if (dependencyProject != null) {
                // the project's jar is built from what is inspected here, and reading it at configuration time
                // makes it an input of the configuration cache
                return getExtensionInfoOrNull(project, dependencyProject);
            }
        }

        Project localExtensionProject = ToolingUtils.findLocalProject(
                project,
                ArtifactCoords.of(artifactId.getGroup(), artifactId.getName(), null, null, artifactId.getVersion()));

        if (localExtensionProject != null) {
            projectDependency = getExtensionInfoOrNull(project, localExtensionProject);

            if (projectDependency != null)
                return projectDependency;
        }

        File artifactFile = artifact.getFile();
        if (!artifactFile.exists()) {
            return null;
        }

        if (artifactFile.isDirectory()) {
            Path descriptorPath = artifactFile.toPath().resolve(BootstrapConstants.DESCRIPTOR_PATH);
            if (Files.isRegularFile(descriptorPath)) {
                return createExtensionDependency(project, artifactId, descriptorPath);
            }
        } else if (ArtifactCoords.TYPE_JAR.equals(artifact.getExtension())) {
            try (FileSystem artifactFs = ZipUtils.newFileSystem(artifactFile.toPath())) {
                Path descriptorPath = artifactFs.getPath(BootstrapConstants.DESCRIPTOR_PATH);
                if (Files.exists(descriptorPath)) {
                    return createExtensionDependency(project, artifactId, descriptorPath);
                }
            } catch (IOException x) {
                throw new GradleException("Failed to read " + artifactFile, x);
            }
        }

        return null;
    }

    public static ExtensionDependency<?> getExtensionInfoOrNull(Project project, Project extensionProject) {
        boolean isIncludedBuild = !project.getRootProject().getGradle().equals(extensionProject.getRootProject().getGradle());

        ModuleVersionIdentifier extensionArtifactId = DefaultModuleVersionIdentifier.newId(
                extensionProject.getGroup().toString(),
                extensionProject.getName(),
                extensionProject.getVersion().toString());

        Object extensionConfiguration = extensionProject
                .getExtensions().findByName(ExtensionConstants.EXTENSION_CONFIGURATION_NAME);

        // If there's an extension configuration file in the project resources it can override
        // certain settings, so we also look for it here.
        Path descriptorPath = findLocalExtensionDescriptorPath(extensionProject);

        if (extensionConfiguration != null || descriptorPath != null) {
            return createExtensionDependency(
                    project,
                    extensionArtifactId,
                    extensionProject,
                    extensionConfiguration,
                    descriptorPath != null ? loadLocalExtensionDescriptor(descriptorPath) : null,
                    isIncludedBuild);
        } else {
            return null;
        }
    }

    private static Path findLocalExtensionDescriptorPath(Project extensionProject) {
        SourceSetContainer sourceSets = extensionProject.getExtensions().getByType(SourceSetContainer.class);
        SourceSet mainSourceSet = sourceSets.findByName(SourceSet.MAIN_SOURCE_SET_NAME);
        if (mainSourceSet == null) {
            return null;
        }

        Set<File> resourcesSourceDirs = mainSourceSet.getResources().getSrcDirs();
        for (File resourceSourceDir : resourcesSourceDirs) {
            Path descriptorPath = resourceSourceDir.toPath().resolve(BootstrapConstants.DESCRIPTOR_PATH);
            if (Files.isRegularFile(descriptorPath)) {
                return descriptorPath;
            }
        }

        return null;
    }

    private static Properties loadLocalExtensionDescriptor(Path descriptorPath) {
        Properties descriptor = new Properties();
        try (InputStream inputStream = Files.newInputStream(descriptorPath)) {
            descriptor.load(inputStream);
        } catch (IOException x) {
            throw new GradleException("Failed to load extension descriptor at " + descriptorPath, x);
        }

        return descriptor;
    }

    private static ProjectExtensionDependency createExtensionDependency(
            Project project,
            ModuleVersionIdentifier extensionArtifactId,
            Project extensionProject,
            @Nullable Object extensionConfiguration,
            @Nullable Properties extensionDescriptor,
            boolean isIncludedBuild) {
        if (extensionConfiguration == null && extensionDescriptor == null) {
            throw new IllegalArgumentException("both extensionConfiguration and extensionDescriptor are null");
        }

        Project deploymentProject = null;

        if (extensionConfiguration != null) {
            final String deploymentProjectPath = ConfigurationUtils.getDeploymentModule(extensionConfiguration).get();
            deploymentProject = ToolingUtils.findLocalProject(extensionProject, deploymentProjectPath);
            if (deploymentProject == null) {
                throw new GradleException("Cannot find deployment project for extension " + extensionArtifactId + " at path "
                        + deploymentProjectPath);
            }
        } else if (extensionDescriptor.containsKey(BootstrapConstants.PROP_DEPLOYMENT_ARTIFACT)) {
            final ArtifactCoords deploymentArtifact = ArtifactCoords
                    .fromString(extensionDescriptor.getProperty(BootstrapConstants.PROP_DEPLOYMENT_ARTIFACT));
            deploymentProject = ToolingUtils.findLocalProject(project, deploymentArtifact);

            if (deploymentProject == null) {
                throw new GradleException("Cannot find deployment project for extension " + extensionArtifactId
                        + " with artifact coordinates " + deploymentArtifact);
            }
        }

        List<Dependency> conditionalDependencies = List.of();
        Map<AppModelLaunchMode, List<Dependency>> launchModeConditionalDeps = Map.of();
        List<ArtifactKey> dependencyConditions = List.of();

        if (extensionConfiguration != null) {
            conditionalDependencies = collectConditionalDeps(project,
                    ConfigurationUtils.getConditionalDependencies(extensionConfiguration),
                    conditionalDependencies);
            final List<Dependency> devDeps = collectConditionalDeps(project,
                    ConfigurationUtils.getConditionalDevDependencies(extensionConfiguration),
                    List.of());
            if (!devDeps.isEmpty()) {
                launchModeConditionalDeps = new EnumMap<>(AppModelLaunchMode.class);
                launchModeConditionalDeps.put(AppModelLaunchMode.DEV, devDeps);
            }

            final MapProperty<String, List<String>> launchModeConditionalDepsProp = ConfigurationUtils
                    .getLaunchModeConditionalDependencies(extensionConfiguration);
            if (launchModeConditionalDepsProp.isPresent()) {
                final Map<String, List<String>> map = launchModeConditionalDepsProp.get();
                if (!map.isEmpty()) {
                    for (Map.Entry<String, List<String>> entry : map.entrySet()) {
                        final Dependency dep = create(project.getDependencies(), entry.getKey());
                        final List<String> entryModes = entry.getValue();
                        final EnumSet<AppModelLaunchMode> parsedModes = EnumSet.noneOf(AppModelLaunchMode.class);
                        if (entryModes != null) {
                            for (String rawMode : entryModes) {
                                parsedModes.add(toLaunchMode(rawMode, extensionArtifactId));
                            }
                        }
                        if (parsedModes.isEmpty() || parsedModes.size() == AppModelLaunchMode.values().length) {
                            if (conditionalDependencies.isEmpty()) {
                                conditionalDependencies = new ArrayList<>();
                            }
                            conditionalDependencies.add(dep);
                        } else {
                            if (launchModeConditionalDeps.isEmpty()) {
                                launchModeConditionalDeps = new EnumMap<>(AppModelLaunchMode.class);
                            }
                            for (AppModelLaunchMode mode : parsedModes) {
                                launchModeConditionalDeps.computeIfAbsent(mode, k -> new ArrayList<>()).add(dep);
                            }
                        }
                    }
                }
            }

            final ListProperty<String> dependencyConditionsProp = ConfigurationUtils
                    .getDependencyConditions(extensionConfiguration);
            if (dependencyConditionsProp.isPresent()) {
                final List<String> conds = dependencyConditionsProp.get();
                if (!conds.isEmpty()) {
                    dependencyConditions = new ArrayList<>(conds.size());
                    for (String rawCond : conds) {
                        dependencyConditions.add(ArtifactKey.fromString(rawCond));
                    }
                }
            }
        }

        if (extensionDescriptor != null) {
            conditionalDependencies = collectConditionalDeps(project,
                    extensionDescriptor.getProperty(BootstrapConstants.CONDITIONAL_DEPENDENCIES),
                    conditionalDependencies);
            for (AppModelLaunchMode mode : AppModelLaunchMode.values()) {
                final String propVal = extensionDescriptor.getProperty(mode.getConditionalDependenciesProperty());
                if (propVal != null) {
                    final List<Dependency> modeDeps = collectConditionalDeps(project, propVal,
                            launchModeConditionalDeps.getOrDefault(mode, List.of()));
                    if (!modeDeps.isEmpty()) {
                        if (launchModeConditionalDeps.isEmpty()) {
                            launchModeConditionalDeps = new EnumMap<>(AppModelLaunchMode.class);
                        }
                        launchModeConditionalDeps.put(mode, modeDeps);
                    }
                }
            }

            if (extensionDescriptor.containsKey(BootstrapConstants.DEPENDENCY_CONDITION)) {
                final ArtifactKey[] conditions = BootstrapUtils
                        .parseDependencyCondition(extensionDescriptor.getProperty(BootstrapConstants.DEPENDENCY_CONDITION));
                if (conditions != null && conditions.length > 0) {
                    if (dependencyConditions.isEmpty()) {
                        dependencyConditions = new ArrayList<>(conditions.length);
                    }
                    dependencyConditions.addAll(Arrays.asList(conditions));
                }
            }
        }

        return new ProjectExtensionDependency(
                extensionProject,
                deploymentProject,
                isIncludedBuild,
                conditionalDependencies,
                launchModeConditionalDeps,
                dependencyConditions);
    }

    /**
     * Maps a launch mode to the launch mode an application model is resolved for.
     *
     * @param mode launch mode
     * @return the corresponding application model launch mode
     */
    public static AppModelLaunchMode toAppModelLaunchMode(LaunchMode mode) {
        switch (mode) {
            case NORMAL:
                return AppModelLaunchMode.PROD;
            case RUN:
                return AppModelLaunchMode.RUN;
            case DEVELOPMENT:
                return AppModelLaunchMode.DEV;
            case TEST:
                return AppModelLaunchMode.TEST;
            default:
                throw new IllegalArgumentException("Unexpected launch mode " + mode);
        }
    }

    private static AppModelLaunchMode toLaunchMode(String name, ModuleVersionIdentifier extensionArtifactId) {
        try {
            return AppModelLaunchMode.of(name);
        } catch (IllegalArgumentException e) {
            throw new GradleException("Failed to parse launch mode in conditional dependencies of " + extensionArtifactId, e);
        }
    }

    private static List<Dependency> collectConditionalDeps(Project project, String conditionalDepsStr,
            List<Dependency> conditionalDependencies) {
        if (conditionalDepsStr != null) {
            final String[] deps = BootstrapUtils.splitByWhitespace(conditionalDepsStr);
            if (deps.length > 0) {
                if (conditionalDependencies.isEmpty()) {
                    conditionalDependencies = new ArrayList<>(deps.length);
                }
                for (String condDep : deps) {
                    conditionalDependencies.add(create(project.getDependencies(), condDep));
                }
            }
        }
        return conditionalDependencies;
    }

    private static List<Dependency> collectConditionalDeps(Project project, ListProperty<String> conditionalDependenciesProp,
            List<Dependency> conditionalDependencies) {
        if (conditionalDependenciesProp.isPresent()) {
            final List<String> list = conditionalDependenciesProp.get();
            if (!list.isEmpty()) {
                if (conditionalDependencies.isEmpty()) {
                    conditionalDependencies = new ArrayList<>(list.size());
                }
                for (String rawDep : list) {
                    conditionalDependencies.add(create(project.getDependencies(), rawDep));
                }
            }
        }
        return conditionalDependencies;
    }

    private static ArtifactExtensionDependency createExtensionDependency(
            Project project,
            ModuleVersionIdentifier extensionArtifactId,
            Path descriptorPath) {
        final Properties extensionProperties = loadLocalExtensionDescriptor(descriptorPath);

        final ArtifactCoords deploymentArtifact = ArtifactCoords
                .fromString(extensionProperties.getProperty(BootstrapConstants.PROP_DEPLOYMENT_ARTIFACT));

        List<ArtifactKey> dependencyConditions = List.of();
        if (extensionProperties.containsKey(BootstrapConstants.DEPENDENCY_CONDITION)) {
            final ArtifactKey[] conditions = BootstrapUtils
                    .parseDependencyCondition(extensionProperties.getProperty(BootstrapConstants.DEPENDENCY_CONDITION));
            if (conditions.length > 0) {
                dependencyConditions = Arrays.asList(conditions);
            }
        }

        Map<AppModelLaunchMode, List<Dependency>> launchModeConditionalDeps = Map.of();
        for (AppModelLaunchMode mode : AppModelLaunchMode.values()) {
            final List<Dependency> deps = parseConditionalDeps(project, extensionProperties,
                    mode.getConditionalDependenciesProperty());
            if (!deps.isEmpty()) {
                if (launchModeConditionalDeps.isEmpty()) {
                    launchModeConditionalDeps = new EnumMap<>(AppModelLaunchMode.class);
                }
                launchModeConditionalDeps.put(mode, deps);
            }
        }

        return new ArtifactExtensionDependency(
                extensionArtifactId,
                deploymentArtifact,
                parseConditionalDeps(project, extensionProperties, BootstrapConstants.CONDITIONAL_DEPENDENCIES),
                launchModeConditionalDeps,
                dependencyConditions);
    }

    private static List<Dependency> parseConditionalDeps(Project project, Properties extensionProperties, String propertyName) {
        var str = extensionProperties.getProperty(propertyName);
        if (str == null) {
            return List.of();
        }
        final String[] deps = BootstrapUtils.splitByWhitespace(extensionProperties.getProperty(propertyName));
        if (deps.length == 0) {
            return List.of();
        }
        var list = new ArrayList<Dependency>(deps.length);
        for (String condDep : deps) {
            list.add(create(project.getDependencies(), condDep));
        }
        return list;
    }

    public static Dependency create(DependencyHandler dependencies, String conditionalDependency) {
        final ArtifactCoords dependencyCoords = ArtifactCoords.fromString(conditionalDependency);
        return dependencies.create(String.join(":", dependencyCoords.getGroupId(), dependencyCoords.getArtifactId(),
                dependencyCoords.getVersion()));
    }

    public static Dependency createDeploymentDependency(
            DependencyHandler dependencyHandler,
            ExtensionDependency<?> dependency) {
        if (dependency instanceof ProjectExtensionDependency ped) {
            return createDeploymentProjectDependency(dependencyHandler, ped);
        } else if (dependency instanceof ArtifactExtensionDependency aed) {
            return createArtifactDeploymentDependency(dependencyHandler, aed);
        }

        throw new IllegalArgumentException("Unknown ExtensionDependency type: " + dependency.getClass().getName());
    }

    private static Dependency createDeploymentProjectDependency(DependencyHandler handler, ProjectExtensionDependency ped) {
        if (ped.isIncludedBuild()) {
            return new DefaultExternalModuleDependency(
                    ped.getDeploymentModule().getGroup().toString(),
                    ped.getDeploymentModule().getName(),
                    ped.getDeploymentModule().getVersion().toString());
        } else {
            return handler.create(handler.project(Map.of("path", ped.getDeploymentModule().getPath())));
        }
    }

    private static Dependency createArtifactDeploymentDependency(DependencyHandler handler,
            ArtifactExtensionDependency dependency) {
        return handler.create(dependency.getDeploymentModule().getGroupId() + ":"
                + dependency.getDeploymentModule().getArtifactId() + ":"
                + dependency.getDeploymentModule().getVersion());
    }

    public static ArtifactKey getKey(ResolvedArtifact artifact) {
        return ArtifactKey.of(artifact.getModuleVersion().getId().getGroup(), artifact.getName(),
                artifact.getClassifier() == null ? ArtifactCoords.DEFAULT_CLASSIFIER : artifact.getClassifier(),
                artifact.getExtension() == null ? ArtifactCoords.TYPE_JAR : artifact.getExtension());
    }

    public static ArtifactKey getKey(String groupId, String artifactId, String version, File file, String type) {
        String classifier = resolveClassifier(artifactId, version, file);
        return ArtifactKey.of(groupId, artifactId, classifier, type);
    }

    private static String resolveClassifier(String artifactId, String version, File file) {
        String artifactIdVersion = version == null || version.isEmpty() || "unspecified".equals(version)
                ? artifactId
                : artifactId + "-" + version;
        if ((file.getName().endsWith(".jar") || file.getName().endsWith(".pom") || file.getName().endsWith(".exe"))
                && file.getName().startsWith(artifactIdVersion + "-")) {
            return file.getName().substring(artifactIdVersion.length() + 1, file.getName().length() - 4);
        }
        return "";
    }

    public static ArtifactCoords getArtifactCoords(ResolvedArtifact artifact) {
        return ArtifactCoords.of(artifact.getModuleVersion().getId().getGroup(), artifact.getName(),
                artifact.getClassifier() == null ? ArtifactCoords.DEFAULT_CLASSIFIER : artifact.getClassifier(),
                artifact.getExtension() == null ? ArtifactCoords.TYPE_JAR : artifact.getExtension(),
                artifact.getModuleVersion().getId().getVersion());
    }
}
