package io.quarkus.gradle.dependency;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.gradle.api.GradleException;
import org.gradle.api.NamedDomainObjectProvider;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ModuleDependency;
import org.gradle.api.artifacts.ModuleIdentifier;
import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.ModuleVersionSelector;
import org.gradle.api.artifacts.ResolvedArtifact;
import org.gradle.api.artifacts.ResolvedDependency;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.artifacts.dependencies.DefaultDependencyArtifact;
import org.gradle.api.internal.artifacts.dependencies.DefaultExternalModuleDependency;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;

import io.quarkus.bootstrap.BootstrapConstants;
import io.quarkus.bootstrap.model.PlatformImports;
import io.quarkus.bootstrap.model.PlatformImportsImpl;
import io.quarkus.bootstrap.resolver.AppModelResolverException;
import io.quarkus.gradle.tooling.ToolingUtils;
import io.quarkus.gradle.tooling.dependency.DependencyUtils;
import io.quarkus.gradle.tooling.dependency.ExtensionDependency;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.runtime.LaunchMode;

public class ApplicationDeploymentClasspathBuilder {

    public static final String QUARKUS_BOOTSTRAP_RESOLVER_CONFIGURATION = "quarkusBootstrapResolverConfiguration";
    private static final String QUARKUS_PLATFORM_PROPERTIES = "quarkusPlatformProperties";

    /**
     * Project property that controls whether Quarkus-specific component variants should be added and used
     * for enabling conditional and deployment dependencies.
     * <p/>
     * Quarkus component variants are enabled by default. Disabling component variants will make the plugin use
     * the previous approach to resolve conditional and deployment dependencies, which had issues related to
     * not respecting dependency exclusions for transitive dependencies and leaking dev-only dependencies into non-dev
     * classpaths.
     */
    private static final String DISABLE_QUARKUS_COMPONENT_VARIANTS = "disableQuarkusComponentVariants";

    public static boolean isDisableComponentVariants(Project project) {
        // Use gradleProperty rather than Project.getProperties().get(...): the latter is not allowed
        // under Isolated Projects, while the former resolves a single named property in a way that is
        // configuration-cache and Isolated-Projects friendly.
        final String value = project.getProviders().gradleProperty(DISABLE_QUARKUS_COMPONENT_VARIANTS).getOrNull();
        return value != null && Boolean.parseBoolean(value);
    }

    public static String getLaunchModeAlias(LaunchMode mode) {
        if (mode == LaunchMode.DEVELOPMENT) {
            return "Dev";
        }
        if (mode == LaunchMode.TEST) {
            return "Test";
        }
        if (mode == LaunchMode.RUN) {
            return "Run";
        }
        return "Prod";
    }

    private static String getRuntimeConfigName(LaunchMode mode, boolean base) {
        final StringBuilder sb = new StringBuilder();
        sb.append("quarkus").append(getLaunchModeAlias(mode));
        if (base) {
            sb.append("Base");
        }
        sb.append("RuntimeClasspathConfiguration");
        return sb.toString();
    }

    public static String getBaseRuntimeConfigName(LaunchMode mode) {
        return getRuntimeConfigName(mode, true);
    }

    public static String getFinalRuntimeConfigName(LaunchMode mode) {
        return getRuntimeConfigName(mode, false);
    }

    public static void initConfigurations(Project project) {
        final ConfigurationContainer configContainer = project.getConfigurations();

        // Custom configuration for dev mode
        configContainer
                .register(ToolingUtils.DEV_MODE_CONFIGURATION_NAME, config -> {
                    config.extendsFrom(configContainer.getByName(JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME));
                    config.setCanBeConsumed(false);
                    if (!isDisableComponentVariants(project)) {
                        QuarkusComponentVariants.setConditionalAttributes(config, project, LaunchMode.DEVELOPMENT);
                    }
                });

        // Base runtime configurations for every launch mode
        configContainer
                .register(ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.TEST), config -> {
                    config.extendsFrom(configContainer.getByName(JavaPlugin.TEST_RUNTIME_CLASSPATH_CONFIGURATION_NAME));
                    config.setCanBeConsumed(false);
                    if (!isDisableComponentVariants(project)) {
                        QuarkusComponentVariants.setConditionalAttributes(config, project, LaunchMode.TEST);
                    }
                });

        configContainer
                .register(ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.NORMAL), config -> {
                    config.extendsFrom(configContainer.getByName(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME));
                    config.setCanBeConsumed(false);
                    if (!isDisableComponentVariants(project)) {
                        QuarkusComponentVariants.setConditionalAttributes(config, project, LaunchMode.NORMAL);
                    }
                });

        // The runtime classpath of an application launched by the build tool. It matches the production one,
        // except that extensions enabling themselves in the run launch mode, such as dev services, are included.
        configContainer
                .register(ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.RUN), config -> {
                    config.extendsFrom(configContainer.getByName(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME));
                    config.setCanBeConsumed(false);
                    if (!isDisableComponentVariants(project)) {
                        QuarkusComponentVariants.setConditionalAttributes(config, project, LaunchMode.RUN);
                    }
                });

        configContainer
                .register(ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.DEVELOPMENT), config -> {
                    config.extendsFrom(
                            configContainer.getByName(ToolingUtils.DEV_MODE_CONFIGURATION_NAME),
                            configContainer.getByName(JavaPlugin.COMPILE_CLASSPATH_CONFIGURATION_NAME),
                            configContainer.getByName(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME));
                    config.setCanBeConsumed(false);
                    if (!isDisableComponentVariants(project)) {
                        QuarkusComponentVariants.setConditionalAttributes(config, project, LaunchMode.DEVELOPMENT);
                    }
                });
    }

    private static Configuration[] getOriginalRuntimeClasspaths(Project project, LaunchMode mode) {
        List<String> configurationNames;
        switch (mode) {
            case TEST:
                configurationNames = List.of(JavaPlugin.TEST_RUNTIME_CLASSPATH_CONFIGURATION_NAME);
                break;
            case NORMAL:
            case RUN:
                configurationNames = List.of(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME);
                break;
            case DEVELOPMENT:
                configurationNames = List.of(
                        ToolingUtils.DEV_MODE_CONFIGURATION_NAME,
                        JavaPlugin.COMPILE_CLASSPATH_CONFIGURATION_NAME,
                        JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME);
                break;
            default:
                throw new IllegalArgumentException("Unexpected mode: " + mode);
        }
        ConfigurationContainer configContainer = project.getConfigurations();
        return configurationNames.stream()
                .map(configContainer::getByName)
                .toArray(Configuration[]::new);
    }

    private final Project project;
    private final LaunchMode mode;

    private final String runtimeConfigurationName;
    private final String platformConfigurationName;
    private final String deploymentConfigurationName;
    private final String compileOnlyConfigurationName;
    private Provider<List<Dependency>> directDeploymentDeps;

    /**
     * The platform configuration updates the PlatformImports, but since the PlatformImports don't
     * have a place to be stored in the project, they're stored here. The way that extensions are
     * tracked and conditional dependencies needs some attention, which will likely resolve this.
     */
    private static final HashMap<String, PlatformImportsImpl> platformImports = new HashMap<>();
    /**
     * The key used to look up the correct PlatformImports that matches the platformConfigurationName
     */
    private final String platformImportName;

    private final List<Dependency> platformDataDeps = new ArrayList<>();
    private final Map<ArtifactKey, PlatformSpec.Constraint> platformConstraints = new HashMap<>();

    public ApplicationDeploymentClasspathBuilder(Project project, LaunchMode mode) {
        this.project = project;
        this.mode = mode;
        this.runtimeConfigurationName = getFinalRuntimeConfigName(mode);
        this.platformConfigurationName = ToolingUtils.toPlatformConfigurationName(this.runtimeConfigurationName);
        this.deploymentConfigurationName = ToolingUtils.toDeploymentConfigurationName(this.runtimeConfigurationName);
        this.platformImportName = project.getPath() + ":" + this.platformConfigurationName;
        this.compileOnlyConfigurationName = "quarkus" + getLaunchModeAlias(mode) + "CompileOnlyConfiguration";

        setUpPlatformConfiguration();
        setUpPlatformPropertiesConfiguration();
        setUpRuntimeConfiguration();
        setUpDeploymentConfiguration();
        setUpCompileOnlyConfiguration();
    }

    private void setUpPlatformConfiguration() {
        if (project.getConfigurations().findByName(this.platformConfigurationName) == null) {
            project.getConfigurations().register(this.platformConfigurationName, configuration -> {
                configuration.setCanBeConsumed(false);
                // Platform configuration is just implementation, filtered to platform dependencies
                ListProperty<Dependency> dependencyListProperty = project.getObjects().listProperty(Dependency.class);
                configuration.getDependencies()
                        .addAllLater(dependencyListProperty.value(project.provider(() -> project.getConfigurations()
                                .getByName(JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME)
                                .getAllDependencies()
                                .stream()
                                .filter(dependency -> dependency instanceof ModuleDependency &&
                                        ToolingUtils.isEnforcedPlatform((ModuleDependency) dependency))
                                .collect(Collectors.toList()))));
                final PlatformImportsImpl platformImports = ApplicationDeploymentClasspathBuilder.platformImports
                        .computeIfAbsent(this.platformImportName, (ignored) -> new PlatformImportsImpl());
                // Configures PlatformImportsImpl once the platform configuration is resolved
                configuration.getResolutionStrategy().eachDependency(d -> {
                    final ModuleIdentifier identifier = d.getTarget().getModule();
                    final String name = identifier.getName();
                    if (name.endsWith(BootstrapConstants.PLATFORM_DESCRIPTOR_ARTIFACT_ID_SUFFIX)) {
                        platformDataDeps.add(toDependency(d.getTarget(), d.getTarget().getVersion(), "json"));
                        platformImports.addPlatformDescriptor(identifier.getGroup(), name, d.getTarget().getVersion(), "json",
                                d.getTarget().getVersion());
                    } else if (name.endsWith(BootstrapConstants.PLATFORM_PROPERTIES_ARTIFACT_ID_SUFFIX)) {
                        final Dependency gradleDep = toDependency(d.getTarget(), ArtifactCoords.DEFAULT_CLASSIFIER,
                                "properties");
                        platformDataDeps.add(gradleDep);

                        for (ResolvedArtifact a : project.getConfigurations().detachedConfiguration(gradleDep)
                                .getResolvedConfiguration().getResolvedArtifacts()) {
                            if (a.getName().equals(name)) {
                                try {
                                    platformImports.addPlatformProperties(identifier.getGroup(), name, null, "properties",
                                            d.getTarget().getVersion(),
                                            a.getFile().toPath());
                                } catch (AppModelResolverException e) {
                                    throw new GradleException("Failed to import platform properties " + a.getFile(), e);
                                }
                                break;
                            }
                        }
                    } else {
                        ArtifactKey artifactKey = ArtifactKey.ga(d.getTarget().getGroup(), name);
                        platformConstraints.computeIfAbsent(artifactKey,
                                k -> new PlatformSpec.Constraint(
                                        d.getTarget().getGroup(),
                                        name,
                                        d.getTarget().getVersion()));
                    }
                });
            });
        }
    }

    private static Dependency toDependency(ModuleVersionSelector versionSelector, String classifier, String type) {
        final DefaultDependencyArtifact dep = new DefaultDependencyArtifact();
        dep.setExtension(type);
        dep.setType(type);
        if (classifier != null) {
            dep.setClassifier(classifier);
        }
        dep.setName(versionSelector.getName());
        final DefaultExternalModuleDependency gradleDep = new DefaultExternalModuleDependency(
                versionSelector.getGroup(), versionSelector.getName(), versionSelector.getVersion(), null);
        gradleDep.addArtifact(dep);
        return gradleDep;
    }

    private void setUpPlatformPropertiesConfiguration() {
        if (!project.getConfigurations().getNames().contains(QUARKUS_PLATFORM_PROPERTIES)) {
            project.getConfigurations().register(QUARKUS_PLATFORM_PROPERTIES, config -> {
                config.setCanBeConsumed(false);
                config.setTransitive(false);
                ListProperty<Dependency> dependencyListProperty = project.getObjects().listProperty(Dependency.class);
                config.getDependencies()
                        .addAllLater(dependencyListProperty.value(project.provider(this::resolvePlatformDependencies)));
            });
        }
    }

    private List<Dependency> resolvePlatformDependencies() {
        getPlatformConfiguration().resolve();
        return platformDataDeps;
    }

    private PlatformSpec resolvePlatformSpec() {
        getPlatformConfiguration().resolve();
        return new PlatformSpec(platformConstraints, getPlatformConfiguration().getExcludeRules());
    }

    private void setUpRuntimeConfiguration() {
        if (!project.getConfigurations().getNames().contains(this.runtimeConfigurationName)) {
            final boolean disableComponentVariants = isDisableComponentVariants(project);
            final String baseConfig = disableComponentVariants
                    ? ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(mode)
                    : QuarkusComponentVariants.getConditionalConfigurationName(mode);

            // The configuration extended below has to exist first: a plugin that calls configurations.all(...), such
            // as eclipse, realizes configurations as soon as they are registered.
            if (!disableComponentVariants) {
                QuarkusComponentVariants.registerConditionalConfiguration(project, mode);
            }

            // This configuration is the resolution root used by the application tasks. It is registered before the
            // variants are configured, so that the metadata rules backing its conditional and deployment variants
            // can be registered from its beforeResolve hook.
            final NamedDomainObjectProvider<Configuration> runtimeConfig = project.getConfigurations()
                    .register(this.runtimeConfigurationName, configuration -> {
                        configuration.setCanBeConsumed(false);
                        configuration.extendsFrom(project.getConfigurations().getByName(baseConfig));
                        if (!disableComponentVariants) {
                            QuarkusComponentVariants.setConditionalAttributes(configuration, project, mode);
                        }
                    });

            if (!disableComponentVariants) {
                final Property<PlatformSpec> platformSpecProperty = project.getObjects()
                        .property(PlatformSpec.class);
                this.directDeploymentDeps = QuarkusComponentVariants.configureVariants(project, mode,
                        platformSpecProperty.value(project.provider(this::resolvePlatformSpec)), runtimeConfig);
            }
        }
    }

    private void setUpDeploymentConfiguration() {

        if (!project.getConfigurations().getNames().contains(this.deploymentConfigurationName)) {
            if (isDisableComponentVariants(project)) {
                project.getConfigurations().register(this.deploymentConfigurationName, configuration -> {
                    configuration.setCanBeConsumed(false);
                    Configuration enforcedPlatforms = this.getPlatformConfiguration();
                    configuration.extendsFrom(enforcedPlatforms);
                    Map<String, Set<Dependency>> calculatedDependenciesByModeAndConfiguration = new HashMap<>();
                    ListProperty<Dependency> dependencyListProperty = project.getObjects().listProperty(Dependency.class);
                    configuration.getDependencies().addAllLater(dependencyListProperty.value(project.provider(() -> {
                        String key = String.format("%s%s%s", mode, configuration.getName(), project.getName());
                        if (!calculatedDependenciesByModeAndConfiguration.containsKey(key)) {
                            ConditionalDependenciesEnabler cdEnabler = new ConditionalDependenciesEnabler(project, mode,
                                    enforcedPlatforms);
                            final Collection<ExtensionDependency<?>> allExtensions = cdEnabler.getAllExtensions();
                            Set<ExtensionDependency<?>> extensions = collectFirstMetQuarkusExtensions(
                                    getRawRuntimeConfiguration(),
                                    allExtensions);
                            // Add conditional extensions
                            for (ExtensionDependency<?> knownExtension : allExtensions) {
                                if (knownExtension.isConditional()) {
                                    extensions.add(knownExtension);
                                }
                            }

                            final Set<ModuleVersionIdentifier> alreadyProcessed = new HashSet<>(extensions.size());
                            final DependencyHandler dependencies = project.getDependencies();
                            final Set<Dependency> deploymentDependencies = new HashSet<>();
                            for (ExtensionDependency<?> extension : extensions) {
                                if (!alreadyProcessed.add(extension.getExtensionId())) {
                                    continue;
                                }

                                deploymentDependencies.add(
                                        DependencyUtils.createDeploymentDependency(dependencies, extension));
                            }
                            calculatedDependenciesByModeAndConfiguration.put(key, deploymentDependencies);
                            return deploymentDependencies;
                        } else {
                            return calculatedDependenciesByModeAndConfiguration.get(key);
                        }
                    })));
                });
            } else {
                if (directDeploymentDeps == null) {
                    // the provider is initialized when the runtime configuration is registered, which is expected
                    // to happen before the deployment configuration is set up
                    throw new IllegalStateException(
                            "Direct deployment dependencies have not been initialized by configuration "
                                    + runtimeConfigurationName + " that is required to register configuration "
                                    + deploymentConfigurationName);
                }
                DeploymentConfigurationResolver.registerDeploymentConfiguration(project, mode, deploymentConfigurationName,
                        directDeploymentDeps);
            }
        }
    }

    private void setUpCompileOnlyConfiguration() {
        if (!project.getConfigurations().getNames().contains(compileOnlyConfigurationName)) {
            project.getConfigurations().register(compileOnlyConfigurationName, config -> {
                config.extendsFrom(project.getConfigurations().getByName(platformConfigurationName),
                        project.getConfigurations().getByName(JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME));
                config.shouldResolveConsistentlyWith(getDeploymentConfiguration());
                config.setCanBeConsumed(false);
                if (!isDisableComponentVariants(project)) {
                    QuarkusComponentVariants.setCommonAttributes(config.getAttributes(), project.getObjects());
                }
            });
        }
    }

    public FileCollection getOriginalRuntimeClasspathAsInput() {
        return project.files((Object[]) getOriginalRuntimeClasspaths(project, mode));
    }

    public Configuration getPlatformConfiguration() {
        return project.getConfigurations().getByName(this.platformConfigurationName);
    }

    public Configuration getPlatformPropertiesConfiguration() {
        return project.getConfigurations().getByName(QUARKUS_PLATFORM_PROPERTIES);
    }

    public Configuration getRawRuntimeConfiguration() {
        return project.getConfigurations().getByName(this.runtimeConfigurationName);
    }

    /**
     * Forces deployment configuration to resolve to discover conditional dependencies.
     */
    public Configuration getRuntimeConfiguration() {
        this.getDeploymentConfiguration().resolve();
        return project.getConfigurations().getByName(this.runtimeConfigurationName);
    }

    public Configuration getRuntimeConfigurationWithoutResolvingDeployment() {
        return project.getConfigurations().getByName(this.runtimeConfigurationName);
    }

    public Configuration getDeploymentConfiguration() {
        return project.getConfigurations().getByName(this.deploymentConfigurationName);
    }

    /**
     * Compile-only configuration which is consistent with the deployment one
     */
    public Configuration getCompileOnly() {
        this.getDeploymentConfiguration().resolve();
        return project.getConfigurations().getByName(compileOnlyConfigurationName);
    }

    /**
     * Returns the compile-only configuration without eagerly resolving the deployment configuration.
     * This is used by {@code QuarkusApplicationModelTask} which resolves lazily.
     */
    public Configuration getCompileOnlyWithoutResolvingDeployment() {
        return project.getConfigurations().getByName(compileOnlyConfigurationName);
    }

    /**
     * Forces the platform configuration to resolve and then uses that to populate platform imports.
     */
    public PlatformImports getPlatformImports() {
        this.getPlatformConfiguration().getResolvedConfiguration();
        return platformImports.get(this.platformImportName);
    }

    private Set<ExtensionDependency<?>> collectFirstMetQuarkusExtensions(Configuration configuration,
            Collection<ExtensionDependency<?>> knownExtensions) {

        Set<ExtensionDependency<?>> firstLevelExtensions = new HashSet<>();
        Set<ResolvedDependency> firstLevelModuleDependencies = configuration.getResolvedConfiguration()
                .getFirstLevelModuleDependencies();

        Set<String> visitedArtifacts = new HashSet<>();
        for (ResolvedDependency firstLevelModuleDependency : firstLevelModuleDependencies) {
            firstLevelExtensions
                    .addAll(collectQuarkusExtensions(firstLevelModuleDependency, visitedArtifacts, knownExtensions));
        }
        return firstLevelExtensions;
    }

    private Set<ExtensionDependency<?>> collectQuarkusExtensions(ResolvedDependency dependency, Set<String> visitedArtifacts,
            Collection<ExtensionDependency<?>> knownExtensions) {
        String artifactKey = String.format("%s:%s", dependency.getModuleGroup(), dependency.getModuleName());
        if (!visitedArtifacts.add(artifactKey)) {
            return Collections.emptySet();
        }

        Set<ExtensionDependency<?>> extensions = new LinkedHashSet<>();
        ExtensionDependency<?> extension = getExtensionOrNull(dependency.getModuleGroup(), dependency.getModuleName(),
                dependency.getModuleVersion(), knownExtensions);
        if (extension != null) {
            extensions.add(extension);
        } else {
            for (ResolvedDependency child : dependency.getChildren()) {
                extensions.addAll(collectQuarkusExtensions(child, visitedArtifacts, knownExtensions));
            }
        }
        return extensions;
    }

    private ExtensionDependency<?> getExtensionOrNull(String group, String artifact, String version,
            Collection<ExtensionDependency<?>> knownExtensions) {
        for (ExtensionDependency<?> knownExtension : knownExtensions) {
            if (group.equals(knownExtension.getGroup()) && artifact.equals(knownExtension.getName())
                    && version.equals(knownExtension.getVersion())) {
                return knownExtension;
            }
        }
        return null;
    }
}
