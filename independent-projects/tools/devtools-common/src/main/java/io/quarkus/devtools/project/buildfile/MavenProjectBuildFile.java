package io.quarkus.devtools.project.buildfile;

import static io.quarkus.devtools.project.CodestartResourceLoadersBuilder.codestartLoadersBuilder;
import static io.quarkus.devtools.project.extensions.Extensions.toKey;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.resolution.ArtifactDescriptorResult;

import io.quarkus.bootstrap.resolver.maven.BootstrapMavenException;
import io.quarkus.bootstrap.resolver.maven.MavenArtifactResolver;
import io.quarkus.bootstrap.resolver.maven.workspace.LocalProject;
import io.quarkus.bootstrap.resolver.maven.workspace.ModelUtils;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.JavaVersion;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.QuarkusProjectHelper;
import io.quarkus.devtools.project.extensions.ExtensionScope;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.maven.utilities.MojoUtils;
import io.quarkus.maven.utilities.MojoUtils.Element;
import io.quarkus.platform.descriptor.loader.json.ResourceLoader;
import io.quarkus.platform.tools.ToolsUtils;
import io.quarkus.registry.ExtensionCatalogResolver;
import io.quarkus.registry.RegistryResolutionException;
import io.quarkus.registry.catalog.ExtensionCatalog;
import io.quarkus.registry.config.RegistriesConfig;
import io.quarkus.registry.util.PlatformArtifacts;

public class MavenProjectBuildFile extends BuildFile {

    private static final Pattern PROPERTY_PATTERN = Pattern.compile("\\$\\{(.+)}");
    private static final String TEST = "test";

    public static QuarkusProject getProject(Path projectDir, MessageWriter log, Supplier<String> defaultQuarkusVersion)
            throws RegistryResolutionException {
        final MavenArtifactResolver mvnResolver = getMavenResolver(projectDir);
        final LocalProject currentProject = mvnResolver.getMavenContext().getCurrentProject();
        final Model projectModel;
        final Artifact projectPom;
        if (currentProject != null && isSameFile(projectDir, currentProject.getDir())) {
            projectPom = new DefaultArtifact(currentProject.getGroupId(), currentProject.getArtifactId(), null, "pom",
                    currentProject.getVersion());
            projectModel = currentProject.getRawModel();
        } else {
            projectPom = null;
            projectModel = null;
        }
        return getProject(projectPom, projectModel, projectDir,
                projectModel == null ? new Properties() : projectModel.getProperties(), mvnResolver, log,
                defaultQuarkusVersion);
    }

    public static QuarkusProject getProject(Artifact projectPom, Model projectModel, Path projectDir,
            Properties projectProps, MavenArtifactResolver artifactResolver, MessageWriter log,
            Supplier<String> defaultQuarkusVersion) throws RegistryResolutionException {
        final ExtensionCatalogResolver catalogResolver = QuarkusProjectHelper.isRegistryClientEnabled()
                ? QuarkusProjectHelper.getCatalogResolver(artifactResolver, log)
                : ExtensionCatalogResolver.empty();
        return getProject(projectPom, projectModel, projectDir, projectProps, artifactResolver, catalogResolver, log,
                defaultQuarkusVersion);
    }

    public static QuarkusProject getProject(Artifact projectPom, Model projectModel, Path projectDir,
            Properties projectProps, MavenArtifactResolver artifactResolver, ExtensionCatalogResolver catalogResolver,
            MessageWriter log, Supplier<String> defaultQuarkusVersion) throws RegistryResolutionException {
        final List<ArtifactCoords> managedDeps;
        final Supplier<List<ArtifactCoords>> deps;
        final List<ArtifactCoords> importedPlatforms;
        final String quarkusVersion;
        if (projectPom == null) {
            managedDeps = List.of();
            deps = List::of;
            importedPlatforms = Collections.emptyList();
            // TODO allow multiple streams in the same catalog for now
            quarkusVersion = null;// defaultQuarkusVersion.get();
        } else {
            final ArtifactDescriptorResult descriptor = describe(artifactResolver, projectPom);
            managedDeps = toArtifactCoords(descriptor.getManagedDependencies());
            deps = () -> toArtifactCoords(descriptor.getDependencies());
            importedPlatforms = collectPlatformDescriptors(managedDeps, log);
            quarkusVersion = getQuarkusVersion(managedDeps);
        }

        final ExtensionCatalog extensionCatalog;
        if (catalogResolver.hasRegistries()) {
            try {
                if (!importedPlatforms.isEmpty()) {
                    extensionCatalog = catalogResolver.resolveExtensionCatalog(importedPlatforms);
                } else {
                    extensionCatalog = quarkusVersion == null ? catalogResolver.resolveExtensionCatalog()
                            : catalogResolver.resolveExtensionCatalog(quarkusVersion);
                }
            } catch (RegistryResolutionException e) {
                throw new RuntimeException("Failed to resolve extension catalog", e);
            }
        } else {
            if (importedPlatforms.isEmpty()) {
                extensionCatalog = ToolsUtils.resolvePlatformDescriptorDirectly(null, null, quarkusVersion, artifactResolver,
                        log);
            } else {
                extensionCatalog = ToolsUtils.mergePlatforms(importedPlatforms, artifactResolver);
            }
        }
        final MavenProjectBuildFile extensionManager = new MavenProjectBuildFile(projectDir, extensionCatalog,
                projectModel, deps, managedDeps, projectProps, projectPom == null ? null : artifactResolver);
        final List<ResourceLoader> codestartResourceLoaders = codestartLoadersBuilder(log).catalog(extensionCatalog)
                .artifactResolver(artifactResolver).build();
        final JavaVersion javaVersion = resolveJavaVersion(projectProps);
        return QuarkusProject.of(projectDir, extensionCatalog,
                codestartResourceLoaders, log, extensionManager, javaVersion);
    }

    public static JavaVersion resolveJavaVersion(Properties projectProps) {
        if (projectProps.containsKey("maven.compiler.release")) {
            return new JavaVersion(projectProps.getProperty("maven.compiler.release"));
        }
        if (projectProps.containsKey("maven.compiler.target")) {
            return new JavaVersion(projectProps.getProperty("maven.compiler.target"));
        }
        if (projectProps.containsKey("maven.compiler.source")) {
            return new JavaVersion(projectProps.getProperty("maven.compiler.source"));
        }
        return JavaVersion.NA;
    }

    private static MavenArtifactResolver getMavenResolver(Path projectDir) {
        final RegistriesConfig toolsConfig = QuarkusProjectHelper.toolsConfig();
        try {
            return MavenArtifactResolver.builder()
                    .setArtifactTransferLogging(toolsConfig.isDebug())
                    .setCurrentProject(projectDir.toAbsolutePath().toString())
                    .setPreferPomsFromWorkspace(true)
                    .build();
        } catch (BootstrapMavenException e) {
            throw new RuntimeException("Failed to initialize Maven artifact resolver", e);
        }
    }

    private static String getQuarkusVersion(List<ArtifactCoords> managedDeps) {
        for (ArtifactCoords a : managedDeps) {
            if (a.getArtifactId().endsWith("quarkus-core") && a.getGroupId().equals("io.quarkus")) {
                return a.getVersion();
            }
        }
        return null;
    }

    private static List<ArtifactCoords> toArtifactCoords(List<org.eclipse.aether.graph.Dependency> deps) {
        final List<ArtifactCoords> result = new ArrayList<>(deps.size());
        for (org.eclipse.aether.graph.Dependency dep : deps) {
            org.eclipse.aether.artifact.Artifact a = dep.getArtifact();
            result.add(ArtifactCoords.of(a.getGroupId(), a.getArtifactId(), a.getClassifier(),
                    a.getExtension(), a.getVersion()));
        }
        return result;
    }

    private static ArtifactDescriptorResult describe(MavenArtifactResolver resolver, Artifact projectArtifact) {
        try {
            return resolver.resolveDescriptor(projectArtifact);
        } catch (BootstrapMavenException e) {
            throw new RuntimeException("Failed to resolve descriptor for " + projectArtifact, e);
        }
    }

    private static List<ArtifactCoords> collectPlatformDescriptors(List<ArtifactCoords> managedDeps, MessageWriter log) {
        if (managedDeps.isEmpty()) {
            return Collections.emptyList();
        }
        final List<ArtifactCoords> result = new ArrayList<>(4);
        for (ArtifactCoords c : managedDeps) {
            if (PlatformArtifacts.isCatalogArtifact(c)) {
                result.add(c);
            }
        }
        return result;
    }

    private static boolean isSameFile(Path p1, Path p2) {
        try {
            return Files.isSameFile(p1, p2);
        } catch (IOException e) {
            throw new RuntimeException("Failed to compare " + p1 + " to " + p2, e);
        }
    }

    private Model model;
    private List<ArtifactCoords> managedDependencies;
    private Properties projectProps;
    private Supplier<List<ArtifactCoords>> projectDepsSupplier;
    private List<ArtifactCoords> dependencies;
    private List<ArtifactCoords> importedPlatforms;
    private MavenArtifactResolver resolver;

    private MavenProjectBuildFile(Path projectDirPath, ExtensionCatalog extensionsCatalog, Model model,
            Supplier<List<ArtifactCoords>> projectDeps,
            List<ArtifactCoords> projectManagedDeps,
            Properties projectProps, MavenArtifactResolver resolver) {
        super(projectDirPath, extensionsCatalog);
        this.model = model;
        this.projectDepsSupplier = projectDeps;
        this.managedDependencies = projectManagedDeps;
        this.projectProps = projectProps;
        this.resolver = resolver;
    }

    @Override
    public BuildTool getBuildTool() {
        return BuildTool.MAVEN;
    }

    @Override
    protected boolean importBom(ArtifactCoords coords) {
        if (!ArtifactCoords.TYPE_POM.equals(coords.getType())) {
            throw new IllegalArgumentException(coords + " is not a POM");
        }
        final String depKey = depKey(coords.getGroupId(), coords.getArtifactId(), coords.getClassifier(), coords.getType());
        if (coords.getGroupId().equals(getProperty("quarkus.platform.group-id"))
                && coords.getVersion().equals(getProperty("quarkus.platform.version"))) {
            coords = ArtifactCoords.pom("${quarkus.platform.group-id}",
                    coords.getArtifactId().equals(getProperty("quarkus.platform.artifact-id"))
                            ? "${quarkus.platform.artifact-id}"
                            : coords.getArtifactId(),
                    "${quarkus.platform.version}");
        }

        final Dependency d = new Dependency();
        d.setGroupId(coords.getGroupId());
        d.setArtifactId(coords.getArtifactId());
        d.setType(coords.getType());
        d.setScope(io.quarkus.maven.dependency.Dependency.SCOPE_IMPORT);
        d.setVersion(coords.getVersion());
        DependencyManagement dependencyManagement = model().getDependencyManagement();
        if (dependencyManagement == null) {
            dependencyManagement = new DependencyManagement();
            model().setDependencyManagement(dependencyManagement);
        }
        if (dependencyManagement.getDependencies()
                .stream()
                .filter(t -> t.getScope().equals(io.quarkus.maven.dependency.Dependency.SCOPE_IMPORT))
                .noneMatch(thisDep -> depKey.equals(resolveKey(thisDep)))) {
            dependencyManagement.addDependency(d);
            // the effective managed dependencies set may already include it
            if (!getManagedDependencies().contains(coords)) {
                getManagedDependencies().add(coords);
            }
            return true;
        }
        return false;
    }

    @Override
    protected boolean addDependency(ArtifactCoords coords, boolean managed, ExtensionScope scope) {
        final Dependency d = new Dependency();
        d.setGroupId(coords.getGroupId());
        d.setArtifactId(coords.getArtifactId());
        if (!managed) {
            d.setVersion(coords.getVersion());
        }
        // When classifier is empty, you get  <classifier></classifier> in the pom.xml
        if (coords.getClassifier() != null && !coords.getClassifier().isEmpty()) {
            d.setClassifier(coords.getClassifier());
        }
        d.setType(coords.getType());
        if (ArtifactCoords.TYPE_POM.equals(coords.getType())) {
            d.setScope(io.quarkus.maven.dependency.Dependency.SCOPE_IMPORT);
            DependencyManagement dependencyManagement = model().getDependencyManagement();
            if (dependencyManagement == null) {
                dependencyManagement = new DependencyManagement();
                model().setDependencyManagement(dependencyManagement);
            }
            if (dependencyManagement.getDependencies()
                    .stream()
                    .noneMatch(thisDep -> d.getManagementKey().equals(resolveKey(thisDep)))) {
                dependencyManagement.addDependency(d);
                // the effective managed dependencies set may already include it
                if (!getManagedDependencies().contains(coords)) {
                    getManagedDependencies().add(coords);
                }
                return true;
            }
        } else if (model().getDependencies()
                .stream()
                .noneMatch(thisDep -> d.getManagementKey().equals(thisDep.getManagementKey()))) {
            if (scope == ExtensionScope.TEST) {
                // test-scoped dependencies go after all the existing dependencies
                d.setScope(TEST);
                model().getDependencies().add(d);
            } else {
                final int index = getIndexToAddExtension();
                if (index >= 0) {
                    model().getDependencies().add(index, d);
                } else {
                    model().getDependencies().add(d);
                }
            }

            // it could still be a transitive dependency or inherited from the parent
            if (!getDependencies().contains(coords)) {
                getDependencies().add(coords);
            }
            return true;
        }
        return false;
    }

    @Override
    protected void addAnnotationProcessors(Collection<ArtifactCoords> processors, Collection<ArtifactCoords> platforms) {
        if (model().getBuild() == null) {
            model().setBuild(new Build());
        }
        Build build = model().getBuild();
        Plugin compiler = build.getPlugins().stream()
                .filter(p -> "org.apache.maven.plugins:maven-compiler-plugin".equals(p.getKey()))
                .findFirst().orElse(null);
        if (compiler == null) {
            compiler = MojoUtils.plugin("org.apache.maven.plugins", "maven-compiler-plugin");
            build.addPlugin(compiler);
        }
        Xpp3Dom pluginConfig = (Xpp3Dom) compiler.getConfiguration();
        Xpp3Dom pluginPaths = pluginConfig == null ? null : pluginConfig.getChild("annotationProcessorPaths");
        if (pluginPaths != null) {
            processors = processors.stream().filter(p -> !hasAnnotationProcessor(pluginPaths, p)).toList();
            if (processors.isEmpty()) {
                return;
            }
        }
        Xpp3Dom config = mainCompileConfiguration(compiler);
        if (config.getChild("annotationProcessorPathsUseDepMgmt") == null
                && (pluginConfig == null || pluginConfig.getChild("annotationProcessorPathsUseDepMgmt") == null)) {
            config.addChild(new Element("annotationProcessorPathsUseDepMgmt", "true").toDom());
        }
        Xpp3Dom paths = config.getChild("annotationProcessorPaths");
        if (paths == null) {
            paths = new Xpp3Dom("annotationProcessorPaths");
            // Keep paths inherited from a parent POM or supplied by pluginManagement.
            paths.setAttribute("combine.children", "append");
            config.addChild(paths);
        }
        for (ArtifactCoords processor : processors) {
            if (!hasAnnotationProcessor(paths, processor)) {
                paths.addChild(new Element("path", new Element("groupId", processor.getGroupId()),
                        new Element("artifactId", processor.getArtifactId())).toDom());
            }
        }
    }

    private static Xpp3Dom mainCompileConfiguration(Plugin compiler) {
        // Match the codestart without enabling the processor for testCompile.
        PluginExecution execution = compiler.getExecutionsAsMap().get("default-compile");
        if (execution == null) {
            execution = new PluginExecution();
            execution.setId("default-compile");
            compiler.addExecution(execution);
        }
        if (execution.getConfiguration() == null) {
            execution.setConfiguration(MojoUtils.configuration());
        }
        return (Xpp3Dom) execution.getConfiguration();
    }

    private static boolean hasAnnotationProcessor(Xpp3Dom paths, ArtifactCoords processor) {
        // Maven accepts both <path> and <annotationProcessorPath>.
        for (Xpp3Dom path : paths.getChildren()) {
            Xpp3Dom group = path.getChild("groupId");
            Xpp3Dom artifact = path.getChild("artifactId");
            if (group != null && processor.getGroupId().equals(group.getValue())
                    && artifact != null && processor.getArtifactId().equals(artifact.getValue())) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void removeDependency(ArtifactKey key) throws IOException {
        if (model() != null) {
            final Iterator<ArtifactCoords> i = getDependencies().iterator();
            while (i.hasNext()) {
                final ArtifactCoords a = i.next();
                if (a.getKey().equals(key)) {
                    i.remove();
                    break;
                }
            }
            model().getDependencies().removeIf(d -> Objects.equals(toKey(d), key));
        }
    }

    @Override
    protected List<ArtifactCoords> getDependencies() {
        if (dependencies == null) {
            dependencies = projectDepsSupplier.get();
            projectDepsSupplier = null;
        }
        return dependencies;
    }

    @Override
    public final Collection<ArtifactCoords> getInstalledPlatforms() throws IOException {
        if (importedPlatforms == null) {
            final List<ArtifactCoords> tmp = new ArrayList<>();
            for (ArtifactCoords c : getManagedDependencies()) {
                if (PlatformArtifacts.isCatalogArtifact(c)) {
                    tmp.add(PlatformArtifacts.getBomArtifactForCatalog(c));
                }
            }
            importedPlatforms = tmp;
        }
        return importedPlatforms;
    }

    protected List<ArtifactCoords> getManagedDependencies() {
        return managedDependencies;
    }

    @Override
    protected void writeToDisk() throws IOException {
        if (model == null) {
            return;
        }
        try (ByteArrayOutputStream pomOutputStream = new ByteArrayOutputStream()) {
            MojoUtils.write(model(), pomOutputStream);
            writeToProjectFile(BuildTool.MAVEN.getDependenciesFile(), pomOutputStream.toByteArray());
        }
    }

    @Override
    protected String getProperty(String propertyName) {
        return projectProps.getProperty(propertyName);
    }

    @Override
    protected void refreshData() {
        final Path projectPom = getProjectDirPath().resolve("pom.xml");
        if (!Files.exists(projectPom)) {
            return;
        }
        try {
            model = MojoUtils.readPom(projectPom.toFile());
        } catch (IOException e) {
            throw new RuntimeException("Failed to read " + projectPom, e);
        }
        projectProps = model.getProperties();
        final ArtifactDescriptorResult descriptor = describe(resolver(), new DefaultArtifact(
                ModelUtils.getGroupId(model), model.getArtifactId(), "pom", ModelUtils.getVersion(model)));
        managedDependencies = toArtifactCoords(descriptor.getManagedDependencies());
        projectDepsSupplier = () -> toArtifactCoords(descriptor.getDependencies());
        dependencies = null;
    }

    private MavenArtifactResolver resolver() {
        return resolver == null ? resolver = getMavenResolver(getProjectDirPath()) : resolver;
    }

    private int getIndexToAddExtension() {
        final List<Dependency> dependencies = model().getDependencies();
        for (int i = 0; i < dependencies.size(); i++) {
            if (TEST.equals(dependencies.get(i).getScope())) {
                return i;
            }
        }
        return -1;
    }

    private Model model() {
        return model;
    }

    /**
     * Resolves dependencies containing property references in the GAV
     */
    private String resolveKey(Dependency dependency) {
        String resolvedGroupId = toResolvedProperty(dependency.getGroupId());
        String resolvedArtifactId = toResolvedProperty(dependency.getArtifactId());
        String resolvedVersion = toResolvedProperty(dependency.getVersion());
        if (!resolvedGroupId.equals(dependency.getGroupId())
                || !resolvedArtifactId.equals(dependency.getArtifactId())
                || !resolvedVersion.equals(dependency.getVersion())) {
            return depKey(resolvedGroupId, resolvedArtifactId, dependency.getClassifier(), dependency.getType());
        }
        return dependency.getManagementKey();
    }

    private static String depKey(String groupId, String artifactId, String classifier, String type) {
        final StringBuilder buf = new StringBuilder();
        buf.append(groupId).append(':').append(artifactId).append(':').append(type);
        if (classifier != null && !classifier.isEmpty()) {
            buf.append(':').append(classifier);
        }
        return buf.toString();
    }

    /**
     * Resolves properties as ${quarkus.platform.version}
     */
    private String toResolvedProperty(String value) {
        Matcher matcher = PROPERTY_PATTERN.matcher(value);
        if (matcher.matches()) {
            String property = getProperty(matcher.group(1));
            return property == null ? value : property;
        }
        return value;
    }
}
