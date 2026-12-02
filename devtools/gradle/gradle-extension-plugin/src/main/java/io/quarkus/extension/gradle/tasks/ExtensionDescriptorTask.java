package io.quarkus.extension.gradle.tasks;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ModuleVersionIdentifier;
import org.gradle.api.artifacts.ResolvedArtifact;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import io.quarkus.bootstrap.BootstrapConstants;
import io.quarkus.bootstrap.model.AppModelLaunchMode;
import io.quarkus.bootstrap.model.ApplicationModelBuilder;
import io.quarkus.bootstrap.util.PropertyUtils;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.extensions.ScmInfoProvider;
import io.quarkus.extension.gradle.QuarkusExtensionConfiguration;
import io.quarkus.extension.gradle.dsl.Capability;
import io.quarkus.extension.gradle.dsl.RemovedResource;
import io.quarkus.fs.util.ZipUtils;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.maven.dependency.GACT;
import io.quarkus.platform.tools.ExtensionCategoryChecker;
import io.quarkus.platform.tools.ExtensionMetadataValidator;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Task that generates extension descriptor files.
 */
@DisableCachingByDefault(because = "Not cacheable")
public class ExtensionDescriptorTask extends DefaultTask {

    private final QuarkusExtensionConfiguration quarkusExtensionConfiguration;
    private final Configuration classpath;
    private final FileCollection inputResourcesDirs;
    private final File outputResourcesDir;

    private static final String GROUP_ID = "group-id";
    private static final String ARTIFACT_ID = "artifact-id";
    private static final String METADATA = "metadata";

    private final Map<String, String> projectInfo;

    @Inject
    public ExtensionDescriptorTask(QuarkusExtensionConfiguration quarkusExtensionConfiguration, SourceSet mainSourceSet,
            Configuration runtimeClasspath) {

        setDescription("Generate extension descriptor file");
        setGroup("quarkus");

        this.quarkusExtensionConfiguration = quarkusExtensionConfiguration;
        this.outputResourcesDir = mainSourceSet.getOutput().getResourcesDir();
        this.inputResourcesDirs = mainSourceSet.getResources().getSourceDirectories();
        this.classpath = runtimeClasspath;

        // Calling this method tells Gradle that it should not fail the build. Side effect is that the configuration
        // cache will be at least degraded, but the build will not fail.
        notCompatibleWithConfigurationCache("The Quarkus Extension Plugin isn't compatible with the configuration cache");

        projectInfo = new HashMap<>();
        projectInfo.put("name", getProject().getName());
        if (getProject().getDescription() != null) {
            projectInfo.put("description", getProject().getDescription());
        }
        projectInfo.put("group", getProject().getGroup().toString());
        projectInfo.put("version", getProject().getVersion().toString());
    }

    @Classpath
    public Configuration getClasspath() {
        return classpath;
    }

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public FileCollection getInputResourcesDirs() {
        return inputResourcesDirs;
    }

    @OutputFile
    public File getExtensionPropertiesFile() {
        return outputResourcesDir.toPath()
                .resolve(BootstrapConstants.META_INF)
                .resolve(BootstrapConstants.DESCRIPTOR_FILE_NAME)
                .toFile();
    }

    @OutputFile
    public File getExtensionDescriptorFile() {
        return outputResourcesDir.toPath()
                .resolve(BootstrapConstants.EXTENSION_METADATA_PATH)
                .toFile();
    }

    @OutputFile
    public File getExtensionJsonDescriptorFile() {
        return outputResourcesDir.toPath()
                .resolve(BootstrapConstants.EXTENSION_JSON_METADATA_PATH)
                .toFile();
    }

    @Input
    public Map<String, String> getProjectInfo() {
        return projectInfo;
    }

    @Input
    @Optional
    public String getRequiresQuarkusCore() {
        return quarkusExtensionConfiguration.getRequiresQuarkusCore().getOrNull();
    }

    @InputFile
    @Optional
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public String getLocalPlatformOverridesFile() {
        return quarkusExtensionConfiguration.getLocalPlatformOverridesFile().getOrNull();
    }

    @Input
    public String getDeploymentArtifact() {
        return quarkusExtensionConfiguration.getDeploymentArtifact()
                .getOrElse(quarkusExtensionConfiguration.getDefaultDeployementArtifactName());
    }

    @Input
    public List<String> getConditionalDependencies() {
        return quarkusExtensionConfiguration.getConditionalDependencies().get();
    }

    @Input
    public List<String> getConditionalDevDependencies() {
        return quarkusExtensionConfiguration.getConditionalDevDependencies().get();
    }

    @Input
    public List<String> getDependencyConditions() {
        return quarkusExtensionConfiguration.getDependencyConditions().get();
    }

    @Input
    public Map<String, List<String>> getLaunchModeConditionalDependencies() {
        return quarkusExtensionConfiguration.getLaunchModeConditionalDependencies().get();
    }

    @Input
    public List<String> getParentFirstArtifacts() {
        return quarkusExtensionConfiguration.getParentFirstArtifacts().get();
    }

    @Input
    public List<String> getRunnerParentFirstArtifacts() {
        return quarkusExtensionConfiguration.getRunnerParentFirstArtifacts().get();
    }

    @Input
    public List<String> getExcludedArtifacts() {
        return quarkusExtensionConfiguration.getExcludedArtifacts().get();
    }

    @Input
    public List<String> getLesserPriorityArtifacts() {
        return quarkusExtensionConfiguration.getLesserPriorityArtifacts().get();
    }

    @Input
    public List<String> getProvidedCapabilities() {
        return capabilityInputs(quarkusExtensionConfiguration.getProvidedCapabilities());
    }

    @Input
    public List<String> getRequiredCapabilities() {
        return capabilityInputs(quarkusExtensionConfiguration.getRequiredCapabilities());
    }

    @Input
    public List<String> getRemovedResources() {
        List<String> removedResources = new ArrayList<>();
        for (RemovedResource removedResource : quarkusExtensionConfiguration.getRemoveResources()) {
            removedResources.add(removedResource.getArtifactName() + "="
                    + String.join(",", removedResource.getRemovedResources()));
        }
        return removedResources;
    }

    @TaskAction
    public void generateExtensionDescriptor() throws IOException {
        Path outputMetaInfDir = outputResourcesDir.toPath().resolve(BootstrapConstants.META_INF);

        generateQuarkusExtensionProperties(outputMetaInfDir);
        generateQuarkusExtensionDescriptor(outputMetaInfDir);
    }

    private void generateQuarkusExtensionProperties(Path metaInfDir) {
        final Properties props = new Properties();
        String deploymentArtifact = getDeploymentArtifact();

        props.setProperty(BootstrapConstants.PROP_DEPLOYMENT_ARTIFACT, deploymentArtifact);

        Set<String> allModesDeps = null;
        if (getConditionalDependencies() != null && !getConditionalDependencies().isEmpty()) {
            allModesDeps = new LinkedHashSet<>(getConditionalDependencies());
        }
        Map<AppModelLaunchMode, Set<String>> modeDeps = null;
        if (getConditionalDevDependencies() != null && !getConditionalDevDependencies().isEmpty()) {
            modeDeps = new EnumMap<>(AppModelLaunchMode.class);
            modeDeps.computeIfAbsent(AppModelLaunchMode.DEV, k -> new LinkedHashSet<>())
                    .addAll(getConditionalDevDependencies());
        }
        final Map<String, List<String>> launchModeConditionalDeps = getLaunchModeConditionalDependencies();
        if (launchModeConditionalDeps != null && !launchModeConditionalDeps.isEmpty()) {
            for (Map.Entry<String, List<String>> entry : launchModeConditionalDeps.entrySet()) {
                final String artifact = entry.getKey();
                final List<String> entryModes = entry.getValue();
                final EnumSet<AppModelLaunchMode> parsedModes = EnumSet.noneOf(AppModelLaunchMode.class);
                if (entryModes != null) {
                    for (String modeName : entryModes) {
                        parsedModes.add(toLaunchMode(modeName));
                    }
                }
                if (parsedModes.isEmpty() || parsedModes.size() == AppModelLaunchMode.values().length) {
                    if (allModesDeps == null) {
                        allModesDeps = new LinkedHashSet<>();
                    }
                    allModesDeps.add(artifact);
                } else {
                    if (modeDeps == null) {
                        modeDeps = new EnumMap<>(AppModelLaunchMode.class);
                    }
                    for (AppModelLaunchMode mode : parsedModes) {
                        modeDeps.computeIfAbsent(mode, k -> new LinkedHashSet<>()).add(artifact);
                    }
                }
            }
        }

        if (allModesDeps != null) {
            setConditionalDepsProperty(BootstrapConstants.CONDITIONAL_DEPENDENCIES, allModesDeps, props);
        }
        if (modeDeps != null) {
            for (Map.Entry<AppModelLaunchMode, Set<String>> entry : modeDeps.entrySet()) {
                setConditionalDepsProperty(entry.getKey().getConditionalDependenciesProperty(), entry.getValue(), props);
            }
        }

        List<String> dependencyConditions = getDependencyConditions();
        if (dependencyConditions != null && !dependencyConditions.isEmpty()) {
            final StringBuilder buf = new StringBuilder();
            int i = 0;
            buf.append(GACT.fromString(dependencyConditions.get(i++)).toGacString());
            while (i < dependencyConditions.size()) {
                buf.append(' ').append(GACT.fromString(dependencyConditions.get(i++)).toGacString());
            }
            props.setProperty(BootstrapConstants.DEPENDENCY_CONDITION, buf.toString());
        }

        List<String> parentFirstArtifacts = getParentFirstArtifacts();
        if (parentFirstArtifacts != null && !parentFirstArtifacts.isEmpty()) {
            String val = String.join(",", parentFirstArtifacts);
            props.put(ApplicationModelBuilder.PARENT_FIRST_ARTIFACTS, val);
        }

        List<String> runnerParentFirstArtifacts = getRunnerParentFirstArtifacts();
        if (runnerParentFirstArtifacts != null && !runnerParentFirstArtifacts.isEmpty()) {
            String val = String.join(",", runnerParentFirstArtifacts);
            props.put(ApplicationModelBuilder.RUNNER_PARENT_FIRST_ARTIFACTS, val);
        }

        List<String> excludedArtifacts = getExcludedArtifacts();
        if (excludedArtifacts != null && !excludedArtifacts.isEmpty()) {
            String val = String.join(",", excludedArtifacts);
            props.put(ApplicationModelBuilder.EXCLUDED_ARTIFACTS, val);
        }

        List<String> lesserPriorityArtifacts = getLesserPriorityArtifacts();
        if (lesserPriorityArtifacts != null && !lesserPriorityArtifacts.isEmpty()) {
            String val = String.join(",", lesserPriorityArtifacts);
            props.put(ApplicationModelBuilder.LESSER_PRIORITY_ARTIFACTS, val);
        }

        if (!quarkusExtensionConfiguration.getProvidedCapabilities().isEmpty()) {
            final StringBuilder buf = new StringBuilder();
            final Iterator<Capability> i = quarkusExtensionConfiguration.getProvidedCapabilities().iterator();
            appendCapability(i.next(), buf);
            while (i.hasNext()) {
                appendCapability(i.next(), buf.append(','));
            }
            props.setProperty(BootstrapConstants.PROP_PROVIDES_CAPABILITIES, buf.toString());
        }

        if (!quarkusExtensionConfiguration.getRequiredCapabilities().isEmpty()) {
            final StringBuilder buf = new StringBuilder();
            final Iterator<Capability> i = quarkusExtensionConfiguration.getRequiredCapabilities().iterator();
            appendCapability(i.next(), buf);
            while (i.hasNext()) {
                appendCapability(i.next(), buf.append(','));
            }
            props.setProperty(BootstrapConstants.PROP_REQUIRES_CAPABILITIES, buf.toString());
        }

        if (!quarkusExtensionConfiguration.getRemoveResources().isEmpty()) {
            for (RemovedResource removedResource : quarkusExtensionConfiguration.getRemoveResources()) {
                final ArtifactKey key;
                try {
                    key = ArtifactKey.fromString(removedResource.getArtifactName());
                } catch (IllegalArgumentException e) {
                    throw new GradleException(
                            "Failed to parse removed resource '" + removedResource.getArtifactName(), e);
                }
                if (removedResource.getRemovedResources().isEmpty()) {
                    continue;
                }
                final List<String> resources = removedResource.getRemovedResources();
                if (resources.size() == 0) {
                    continue;
                }
                final String value;
                if (resources.size() == 1) {
                    value = resources.get(0);
                } else {
                    final StringBuilder sb = new StringBuilder();
                    sb.append(resources.get(0));
                    for (int i = 1; i < resources.size(); ++i) {
                        final String resource = resources.get(i);
                        if (!resource.isBlank()) {
                            sb.append(',').append(resource);
                        }
                    }
                    value = sb.toString();
                }
                props.setProperty(ApplicationModelBuilder.REMOVED_RESOURCES_DOT + key, value);
            }
        }

        final String requiresQuarkusVersion = getRequiresQuarkusVersionRange();
        if (requiresQuarkusVersion != null) {
            props.setProperty(BootstrapConstants.PROP_REQUIRES_QUARKUS_VERSION, requiresQuarkusVersion);
        }

        try {
            Files.createDirectories(metaInfDir);
            PropertyUtils.store(props, metaInfDir.resolve(BootstrapConstants.DESCRIPTOR_FILE_NAME),
                    "Generated by extension-descriptor");
        } catch (IOException e) {
            throw new GradleException(
                    "Failed to persist extension descriptor " + metaInfDir.resolve(BootstrapConstants.DESCRIPTOR_FILE_NAME),
                    e);
        }
    }

    private void warnAboutUnknownCategories(ObjectNode extObject) {
        String localPlatformOverridesFile = getLocalPlatformOverridesFile();
        String quarkusCoreVersion = getQuarkusCoreVersionOrNull();
        final ExtensionCategoryChecker categoryChecker;
        try {
            categoryChecker = localPlatformOverridesFile == null
                    ? new ExtensionCategoryChecker(quarkusCoreVersion, new TaskLogMessageWriter())
                    : new ExtensionCategoryChecker(Path.of(localPlatformOverridesFile), quarkusCoreVersion,
                            new TaskLogMessageWriter());
        } catch (IOException e) {
            throw new GradleException("Failed to parse " + localPlatformOverridesFile, e);
        }
        for (String unknown : categoryChecker.findUnknownCategories(extObject)) {
            getLogger().warn(ExtensionCategoryChecker.warningFor(unknown)
                    + " Consider using one of the existing categories (run `quarkus ext categories` to see the categories in the recommended platform). You can also propose adding the ' "
                    + unknown + "' category. See the extension metadata documentation for instructions.");
        }
    }

    private final class TaskLogMessageWriter implements MessageWriter {
        @Override
        public void info(String msg) {
            getLogger().info(msg);
        }

        @Override
        public void error(String msg) {
            getLogger().error(msg);
        }

        @Override
        public boolean isDebugEnabled() {
            return getLogger().isDebugEnabled();
        }

        @Override
        public void debug(String msg) {
            getLogger().debug(msg);
        }

        @Override
        public void warn(String msg) {
            getLogger().warn(msg);
        }
    }

    private static void setConditionalDepsProperty(String propName, Collection<String> conditionalDependencies,
            Properties props) {
        if (conditionalDependencies != null && !conditionalDependencies.isEmpty()) {
            final StringBuilder buf = new StringBuilder();
            final Iterator<String> i = conditionalDependencies.iterator();
            buf.append(ArtifactCoords.fromString(i.next()));
            while (i.hasNext()) {
                buf.append(' ').append(ArtifactCoords.fromString(i.next()));
            }
            props.setProperty(propName, buf.toString());
        }
    }

    private static AppModelLaunchMode toLaunchMode(String name) {
        try {
            return AppModelLaunchMode.of(name);
        } catch (IllegalArgumentException e) {
            throw new GradleException("Failed to parse launch mode in launchModeConditionalDependencies", e);
        }
    }

    private void generateQuarkusExtensionDescriptor(Path outputMetaInfDirectory)
            throws IOException {
        File extensionFile = getInputExtensionDescriptorFile();

        ObjectMapper mapper = getMapper();
        ObjectNode extObject;
        if (extensionFile != null && extensionFile.exists()) {
            extObject = readExtensionFile(extensionFile.toPath(), mapper);
        } else {
            extObject = mapper.createObjectNode();
        }

        computeArtifactCoords(extObject);
        computeProjectName(extObject);
        computeSourceLocation(extObject);
        computeQuarkusCoreVersion(extObject);
        computeQuarkusExtensions(extObject);

        if (!extObject.has("description") && projectInfo.containsKey("description")) {
            extObject.put("description", projectInfo.get("description"));
        }

        try {
            ExtensionMetadataValidator.validate(extObject);
        } catch (IOException e) {
            throw new GradleException(e.getMessage(), e.getCause());
        }
        warnAboutUnknownCategories(extObject);

        final DefaultPrettyPrinter prettyPrinter = new DefaultPrettyPrinter();
        prettyPrinter.indentArraysWith(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE);

        try (BufferedWriter bw = Files
                .newBufferedWriter(outputMetaInfDirectory.resolve(BootstrapConstants.QUARKUS_EXTENSION_FILE_NAME))) {
            bw.write(getMapper().writer().with(prettyPrinter).writeValueAsString(extObject));
        } catch (IOException e) {
            throw new GradleException(
                    "Failed to persist " + outputMetaInfDirectory.resolve(BootstrapConstants.QUARKUS_EXTENSION_FILE_NAME), e);
        }

        ObjectMapper jsonMapper = getJsonMapper();
        try (BufferedWriter bw = Files
                .newBufferedWriter(outputMetaInfDirectory.resolve(BootstrapConstants.QUARKUS_EXTENSION_JSON_FILE_NAME))) {
            bw.write(jsonMapper.writer().with(prettyPrinter).writeValueAsString(extObject));
        } catch (IOException e) {
            throw new GradleException(
                    "Failed to persist "
                            + outputMetaInfDirectory.resolve(BootstrapConstants.QUARKUS_EXTENSION_JSON_FILE_NAME),
                    e);
        }
    }

    private void computeProjectName(ObjectNode extObject) {
        if (!extObject.has("name")) {
            if (projectInfo.containsKey("name")) {
                extObject.put("name", projectInfo.get("name"));
            } else {
                JsonNode node = extObject.get(ARTIFACT_ID);
                String defaultName = node.asString();
                int i = 0;
                if (defaultName.startsWith("quarkus-")) {
                    i = "quarkus-".length();
                }
                final StringBuilder buf = new StringBuilder();
                boolean startWord = true;
                while (i < defaultName.length()) {
                    final char c = defaultName.charAt(i++);
                    if (c == '-') {
                        if (!startWord) {
                            buf.append(' ');
                            startWord = true;
                        }
                    } else if (startWord) {
                        buf.append(Character.toUpperCase(c));
                        startWord = false;
                    } else {
                        buf.append(c);
                    }
                }
                defaultName = buf.toString();
                getLogger().warn("Extension name has not been provided for " + extObject.get(GROUP_ID).asString("") + ":"
                        + extObject.get(ARTIFACT_ID).asString("") + "! Using '" + defaultName
                        + "' as the default one.");
                extObject.put("name", defaultName);
            }
        }
    }

    private void computeArtifactCoords(ObjectNode extObject) {
        String groupId = null;
        String artifactId = null;
        String version = null;
        final JsonNode artifactNode = extObject.get("artifact");

        if (artifactNode == null) {
            groupId = extObject.has("groupId") ? extObject.get("groupId").asString() : null;
            artifactId = extObject.has("artifactId") ? extObject.get("artifactId").asString() : null;
            version = extObject.has("version") ? extObject.get("version").asString() : null;
        } else {
            final String[] coordsArr = artifactNode.asString().split(":");
            if (coordsArr.length > 0) {
                groupId = coordsArr[0];
                if (coordsArr.length > 1) {
                    artifactId = coordsArr[1];
                    if (coordsArr.length > 2) {
                        version = coordsArr[2];
                    }
                }
            }
        }
        if (artifactNode == null || groupId == null || artifactId == null || version == null) {
            final ArtifactCoords coords = ArtifactCoords.jar(
                    groupId == null ? projectInfo.get("group") : groupId,
                    artifactId == null ? projectInfo.get("name") : artifactId,
                    version == null ? projectInfo.get("version") : version);
            extObject.put("artifact", coords.toString());
        }
    }

    private void computeSourceLocation(ObjectNode extObject) {
        Map<String, String> repo = new ScmInfoProvider(null).getSourceRepo();
        if (repo != null) {
            ObjectNode metadata = getMetadataNode(extObject);

            for (Map.Entry<String, String> e : repo.entrySet()) {
                metadata.put("scm-" + e.getKey(), e.getValue());

            }
        }
    }

    private void computeQuarkusCoreVersion(ObjectNode extObject) {
        String coreVersion = getQuarkusCoreVersionOrNull();
        if (coreVersion != null) {
            ObjectNode metadata = getMetadataNode(extObject);
            metadata.put("built-with-quarkus-core", coreVersion);
        }
        String versionRange = getRequiresQuarkusVersionRange();
        if (versionRange != null) {
            ObjectNode metadata = getMetadataNode(extObject);
            if (!metadata.has("requires-quarkus-core")) {
                metadata.put("requires-quarkus-core", versionRange);
            }
        }
    }

    private String getRequiresQuarkusVersionRange() {
        final String explicitRange = getRequiresQuarkusCore();
        return explicitRange != null ? explicitRange : toVersionRange(getQuarkusCoreVersionOrNull());
    }

    private static String toVersionRange(String version) {
        if (version == null) {
            return null;
        }
        String[] versionItems = version.split("\\.");

        // Pre-release qualifier e.g. 4.0.0.Beta1: use the full version as the lower bound
        // because Maven considers pre-release versions lower than the release (4.0.0.Beta1 < 4.0)
        if (!versionItems[versionItems.length - 1].chars().allMatch(Character::isDigit)) {
            return "[" + version + ",)";
        }

        return "[" + versionItems[0] + "." + (versionItems.length > 1 ? versionItems[1] : "0") + ",)";
    }

    private static void appendCapability(Capability capability, StringBuilder buf) {
        buf.append(capability.getName());
        if (!capability.getOnlyIf().isEmpty()) {
            for (String onlyIf : capability.getOnlyIf()) {
                buf.append('?').append(onlyIf);
            }
        }
        if (!capability.getOnlyIfNot().isEmpty()) {
            for (String onlyIfNot : capability.getOnlyIfNot()) {
                buf.append("?!").append(onlyIfNot);
            }
        }
    }

    private static List<String> capabilityInputs(List<Capability> capabilities) {
        List<String> inputs = new ArrayList<>(capabilities.size());
        for (Capability capability : capabilities) {
            StringBuilder input = new StringBuilder();
            appendCapability(capability, input);
            inputs.add(input.toString());
        }
        return inputs;
    }

    private File getInputExtensionDescriptorFile() {
        for (File inputResourcesDir : getInputResourcesDirs().getFiles()) {
            File extensionDescriptor = inputResourcesDir.toPath()
                    .resolve(BootstrapConstants.META_INF)
                    .resolve(BootstrapConstants.QUARKUS_EXTENSION_FILE_NAME)
                    .toFile();
            if (extensionDescriptor.exists()) {
                return extensionDescriptor;
            }
        }
        return null;
    }

    private void computeQuarkusExtensions(ObjectNode extObject) {
        ObjectNode metadataNode = getMetadataNode(extObject);
        Set<ResolvedArtifact> extensions = new HashSet<>();
        for (ResolvedArtifact resolvedArtifact : getClasspath().getResolvedConfiguration().getResolvedArtifacts()) {
            if (resolvedArtifact.getExtension().equals("jar")) {
                Path p = resolvedArtifact.getFile().toPath();
                if (Files.isDirectory(p) && isExtension(p)) {
                    extensions.add(resolvedArtifact);
                } else {
                    try (FileSystem fs = ZipUtils.newFileSystem(p)) {
                        if (isExtension(fs.getPath(""))) {
                            extensions.add(resolvedArtifact);
                        }
                    } catch (IOException e) {
                        throw new RuntimeException("Failed to read " + p, e);
                    }
                }
            }
        }
        ArrayNode extensionArray = metadataNode.putArray("extension-dependencies");
        for (ResolvedArtifact extension : extensions) {
            ModuleVersionIdentifier id = extension.getModuleVersion().getId();
            extensionArray
                    .add(ArtifactKey.of(id.getGroup(), id.getName(), extension.getClassifier(), extension.getExtension())
                            .toGacString());
        }
    }

    private String getQuarkusCoreVersionOrNull() {
        for (ResolvedArtifact resolvedArtifact : getClasspath().getResolvedConfiguration().getResolvedArtifacts()) {
            ModuleVersionIdentifier artifactId = resolvedArtifact.getModuleVersion().getId();
            if (artifactId.getGroup().equals("io.quarkus") && artifactId.getName().equals("quarkus-core")) {
                return artifactId.getVersion();
            }
        }
        return null;
    }

    private static boolean isExtension(Path extensionFile) {
        final Path p = extensionFile.resolve(BootstrapConstants.DESCRIPTOR_PATH);
        return Files.exists(p);
    }

    private ObjectMapper getMapper() {
        return YAMLMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
                .build();
    }

    private ObjectMapper getJsonMapper() {
        return JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
                .build();
    }

    private ObjectNode getMetadataNode(ObjectNode extObject) {
        JsonNode mvalue = extObject.get(METADATA);
        if (mvalue != null && mvalue.isObject()) {
            return (ObjectNode) mvalue;
        } else {
            return extObject.putObject(METADATA);
        }
    }

    private ObjectNode readExtensionFile(Path extensionFile, ObjectMapper mapper) throws IOException {
        try (InputStream is = Files.newInputStream(extensionFile)) {
            return mapper.readValue(is, ObjectNode.class);
        } catch (IOException io) {
            throw new IOException("Failed to parse " + extensionFile, io);
        }
    }
}
