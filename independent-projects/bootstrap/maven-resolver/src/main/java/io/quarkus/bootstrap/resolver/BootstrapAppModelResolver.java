package io.quarkus.bootstrap.resolver;

import static io.quarkus.bootstrap.util.DependencyUtils.getKey;
import static io.quarkus.bootstrap.util.DependencyUtils.toAppArtifact;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;

import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.graph.DependencyVisitor;
import org.eclipse.aether.graph.Exclusion;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactDescriptorException;
import org.eclipse.aether.resolution.ArtifactDescriptorRequest;
import org.eclipse.aether.resolution.ArtifactDescriptorResult;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.VersionRangeResult;
import org.eclipse.aether.util.artifact.JavaScopes;
import org.eclipse.aether.util.graph.visitor.TreeDependencyVisitor;
import org.eclipse.aether.version.Version;

import io.quarkus.bootstrap.BootstrapDependencyProcessingException;
import io.quarkus.bootstrap.model.AppModelLaunchMode;
import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.bootstrap.model.ApplicationModelBuilder;
import io.quarkus.bootstrap.resolver.maven.ApplicationDependencyResolver;
import io.quarkus.bootstrap.resolver.maven.ApplicationDependencyTreeResolver;
import io.quarkus.bootstrap.resolver.maven.BootstrapMavenException;
import io.quarkus.bootstrap.resolver.maven.DependencyLoggingConfig;
import io.quarkus.bootstrap.resolver.maven.MavenArtifactResolver;
import io.quarkus.bootstrap.util.DependencyUtils;
import io.quarkus.bootstrap.workspace.ArtifactSources;
import io.quarkus.bootstrap.workspace.SourceDir;
import io.quarkus.bootstrap.workspace.WorkspaceModule;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.maven.dependency.ResolvableDependency;
import io.quarkus.maven.dependency.ResolvedDependency;
import io.quarkus.maven.dependency.ResolvedDependencyBuilder;
import io.quarkus.paths.PathCollection;
import io.quarkus.paths.PathList;

/**
 * @author Alexey Loubyansky
 */
public class BootstrapAppModelResolver implements AppModelResolver {

    private static final String LEGACY_MODEL_RESOLVER_PROP = "quarkus.bootstrap.legacy-model-resolver";

    /**
     * Temporary method that will be removed once the legacy {@link ApplicationModel} resolver implementation gets removed.
     * <p>
     * Returns {@code true} if the system or POM property {@code quarkus.bootstrap.legacy-model-resolver}
     * is set to {@code true}.
     *
     * @return true if the legacy application model resolver should be used
     */
    public static boolean isLegacyModelResolver(Properties projectProperties) {
        return Boolean.parseBoolean(getLegacyModelResolverProperty(projectProperties));
    }

    /**
     * Temporary method that will be removed once the legacy {@link ApplicationModel} resolver implementation gets removed.
     * <p>
     * Returns value of the system or POM property {@code quarkus.bootstrap.legacy-model-resolver}.
     * The system property is checked first and if its value is not {@code null}, the value is returned.
     * Otherwise, the value of the POM property is returned as the result.
     *
     * @return value of the system or POM property {@code quarkus.bootstrap.legacy-model-resolver} or null if it's not set
     */
    private static String getLegacyModelResolverProperty(Properties projectProperties) {
        var value = System.getProperty(LEGACY_MODEL_RESOLVER_PROP);
        if (value != null || projectProperties == null) {
            return value;
        }
        return String.valueOf(projectProperties.get(LEGACY_MODEL_RESOLVER_PROP));
    }

    protected final MavenArtifactResolver mvn;
    private DependencyLoggingConfig depLogConfig;
    protected boolean devmode;
    protected boolean test;
    protected AppModelLaunchMode launchMode;
    private boolean collectReloadableDeps = true;
    private boolean legacyModelResolver;
    private boolean runtimeModelOnly;

    public BootstrapAppModelResolver(MavenArtifactResolver mvn) {
        this.mvn = mvn;
    }

    /**
     * Temporary method that will be removed once the legacy {@link ApplicationModel} resolver implementation gets removed.
     *
     * @return this application model resolver
     */
    public BootstrapAppModelResolver setLegacyModelResolver(boolean legacyModelResolver) {
        this.legacyModelResolver = legacyModelResolver;
        return this;
    }

    public void setBuildTreeLogger(Consumer<String> buildTreeConsumer) {
        if (buildTreeConsumer != null) {
            depLogConfig = DependencyLoggingConfig.builder().setMessageConsumer(buildTreeConsumer).build();
        }
    }

    public void setDepLogConfig(DependencyLoggingConfig depLogConfig) {
        this.depLogConfig = depLogConfig;
    }

    /**
     * Indicates whether the application should be resolved to set up dev mode.
     * The important difference between dev mode and a production build is that
     * in dev mode the user application will have to be compiled, so the classpath
     * will have to include dependencies of scope {@code provided}, and dev-mode
     * conditional dependencies are enabled.
     * <p>
     * Calling {@link #setLaunchMode(AppModelLaunchMode)} with {@link AppModelLaunchMode#DEV}
     * sets this flag automatically. This method may also be combined with {@link #setTest(boolean)}
     * when {@code test}-scoped dependencies are needed in dev mode.
     *
     * @param devmode whether the resolver is going to be used to set up dev mode
     * @return self
     */
    public BootstrapAppModelResolver setDevMode(boolean devmode) {
        this.devmode = devmode;
        return this;
    }

    /**
     * Indicates whether {@code test}-scoped dependencies should be included in the resolved
     * application model. When {@link #setLaunchMode(AppModelLaunchMode)} is not set and
     * {@link #setDevMode(boolean)} is {@code false}, setting this to {@code true} also resolves
     * the model for {@link AppModelLaunchMode#TEST}.
     * <p>
     * Calling {@link #setLaunchMode(AppModelLaunchMode)} with {@link AppModelLaunchMode#TEST}
     * sets this flag automatically. This method may also be combined with
     * {@link AppModelLaunchMode#DEV} (or {@link #setDevMode(boolean)}) when
     * {@code test}-scoped dependencies are needed alongside dev mode.
     *
     * @param test whether {@code test}-scoped dependencies should be included
     * @return self
     */
    public BootstrapAppModelResolver setTest(boolean test) {
        this.test = test;
        return this;
    }

    /**
     * Sets the launch mode to resolve the application model for, determining which launch mode
     * conditional dependencies are enabled.
     * <p>
     * Setting {@link AppModelLaunchMode#DEV} also enables {@link #setDevMode(boolean) dev mode},
     * and setting {@link AppModelLaunchMode#TEST} also enables {@link #setTest(boolean) test} scope
     * inclusion.
     * <p>
     * If not set explicitly, the launch mode is derived from {@link #setDevMode(boolean)} and
     * {@link #setTest(boolean)}. That derivation cannot distinguish {@link AppModelLaunchMode#RUN}
     * from {@link AppModelLaunchMode#PROD}, since both are production builds, so callers that launch
     * the application themselves, such as the {@code quarkus:run} goal, have to set it.
     *
     * @param launchMode launch mode to resolve the application model for
     * @return self
     */
    public BootstrapAppModelResolver setLaunchMode(AppModelLaunchMode launchMode) {
        this.launchMode = launchMode;
        if (launchMode == AppModelLaunchMode.DEV) {
            this.devmode = true;
        } else if (launchMode == AppModelLaunchMode.TEST) {
            this.test = true;
        }
        return this;
    }

    private AppModelLaunchMode getLaunchMode() {
        if (launchMode != null) {
            return launchMode;
        }
        // Check devmode before test: QuarkusDevModeTest sets both test=true (to include
        // test-scoped dependencies) and devMode=true (to launch in dev mode).
        if (devmode) {
            return AppModelLaunchMode.DEV;
        }
        return test ? AppModelLaunchMode.TEST : AppModelLaunchMode.PROD;
    }

    public BootstrapAppModelResolver setCollectReloadableDependencies(boolean collectReloadableDeps) {
        this.collectReloadableDeps = collectReloadableDeps;
        return this;
    }

    public BootstrapAppModelResolver setRuntimeModelOnly(boolean runtimeModelOnly) {
        this.runtimeModelOnly = runtimeModelOnly;
        return this;
    }

    public void addRemoteRepositories(List<RemoteRepository> repos) {
        mvn.addRemoteRepositories(repos);
    }

    @Override
    public void relink(ArtifactCoords artifact, Path path) throws AppModelResolverException {
        if (mvn.getLocalRepositoryManager() == null) {
            return;
        }
        mvn.getLocalRepositoryManager().relink(artifact.getGroupId(), artifact.getArtifactId(), artifact.getClassifier(),
                artifact.getType(), artifact.getVersion(), path);
        if (artifact instanceof ResolvableDependency) {
            ((ResolvableDependency) artifact).setResolvedPaths(PathList.of(path));
        }
    }

    @Override
    public ResolvedDependency resolve(ArtifactCoords coords) throws AppModelResolverException {
        final ResolvedDependency resolvedArtifact = ResolvedDependency.class.isAssignableFrom(coords.getClass())
                ? (ResolvedDependency) coords
                : null;
        if (resolvedArtifact != null
                && (resolvedArtifact.getWorkspaceModule() != null || mvn.getProjectModuleResolver() == null)) {
            return resolvedArtifact;
        }
        final WorkspaceModule resolvedModule = mvn.getProjectModuleResolver() == null ? null
                : mvn.getProjectModuleResolver().getProjectModule(coords.getGroupId(), coords.getArtifactId(),
                        coords.getVersion());
        if (resolvedArtifact != null && resolvedModule == null) {
            return resolvedArtifact;
        }
        return resolve(coords, toAetherArtifact(coords), mvn.getRepositories()).build();
    }

    @Override
    public Collection<ResolvedDependency> resolveUserDependencies(ArtifactCoords appArtifact,
            Collection<io.quarkus.maven.dependency.Dependency> deps)
            throws AppModelResolverException {
        final List<Dependency> mvnDeps;
        if (deps.isEmpty()) {
            mvnDeps = List.of();
        } else {
            mvnDeps = new ArrayList<>(deps.size());
            for (io.quarkus.maven.dependency.Dependency dep : deps) {
                mvnDeps.add(new Dependency(toAetherArtifact(dep), dep.getScope()));
            }
        }
        final List<ResolvedDependency> result = new ArrayList<>();
        final TreeDependencyVisitor visitor = new TreeDependencyVisitor(new DependencyVisitor() {
            @Override
            public boolean visitEnter(DependencyNode node) {
                return true;
            }

            @Override
            public boolean visitLeave(DependencyNode node) {
                final Dependency dep = node.getDependency();
                if (dep != null) {
                    result.add(toAppArtifact(dep.getArtifact(), null).setScope(dep.getScope()).setOptional(dep.isOptional())
                            .build());
                }
                return true;
            }
        });
        mvn.resolveDependencies(toAetherArtifact(appArtifact), mvnDeps).getRoot().accept(visitor);
        return result;
    }

    @Override
    public ApplicationModel resolveModel(ArtifactCoords appArtifact)
            throws AppModelResolverException {
        return resolveManagedModel(appArtifact, List.of(), Set.of(), null, Set.of());
    }

    @Override
    public ApplicationModel resolveModel(ArtifactCoords appArtifact,
            Collection<io.quarkus.maven.dependency.Dependency> directDeps)
            throws AppModelResolverException {
        return resolveManagedModel(appArtifact, directDeps, Set.of(), null, Set.of());
    }

    @Override
    public ApplicationModel resolveManagedModel(ArtifactCoords appArtifact,
            Collection<io.quarkus.maven.dependency.Dependency> directDeps,
            Set<ArtifactKey> excludedArtifacts,
            ArtifactCoords managingProject,
            Set<ArtifactKey> reloadableModules)
            throws AppModelResolverException {
        return doResolveModel(appArtifact, toAetherDeps(directDeps),
                excludedArtifacts, managingProject,
                reloadableModules);
    }

    /**
     * Resolve application mode for the main application module that might not have a POM file on disk.
     *
     * @param module main application module
     * @return resolved application model
     * @throws AppModelResolverException in case application model could not be resolved
     */
    public ApplicationModel resolveModel(WorkspaceModule module)
            throws AppModelResolverException {
        final PathList.Builder resolvedPaths = PathList.builder();
        if (module.hasMainSources()) {
            if (!module.getMainSources().isOutputAvailable()) {
                throw new AppModelResolverException("The application module hasn't been built yet");
            }
            module.getMainSources().getSourceDirs().forEach(s -> {
                if (!resolvedPaths.contains(s.getOutputDir())) {
                    resolvedPaths.add(s.getOutputDir());
                }
            });
            module.getMainSources().getResourceDirs().forEach(s -> {
                if (!resolvedPaths.contains(s.getOutputDir())) {
                    resolvedPaths.add(s.getOutputDir());
                }
            });
        }
        final Artifact mainArtifact = new DefaultArtifact(module.getId().getGroupId(), module.getId().getArtifactId(), null,
                ArtifactCoords.TYPE_JAR,
                module.getId().getVersion());
        final ResolvedDependencyBuilder mainDep = ResolvedDependencyBuilder.newInstance()
                .setGroupId(mainArtifact.getGroupId())
                .setArtifactId(mainArtifact.getArtifactId())
                .setClassifier(mainArtifact.getClassifier())
                .setType(mainArtifact.getExtension())
                .setVersion(mainArtifact.getVersion())
                .setResolvedPaths(resolvedPaths.build())
                .setWorkspaceModule(module);

        final Map<ArtifactKey, Dependency> managedDeps = new HashMap<>();
        for (io.quarkus.maven.dependency.Dependency d : module.getDirectDependencyConstraints()) {
            if (io.quarkus.maven.dependency.Dependency.SCOPE_IMPORT.equals(d.getScope())) {
                DependencyUtils.putAll(managedDeps, mvn.resolveDescriptor(toAetherArtifact(d)).getManagedDependencies());
            } else {
                managedDeps.put(d.getKey(), new Dependency(toAetherArtifact(d), d.getScope(), d.isOptional(),
                        toAetherExclusions(d.getExclusions())));
            }
        }
        final List<Dependency> directDeps = new ArrayList<>(module.getDirectDependencies().size());
        for (io.quarkus.maven.dependency.Dependency d : module.getDirectDependencies()) {
            String version = d.getVersion();
            if (version == null) {
                final Dependency constraint = managedDeps.get(d.getKey());
                if (constraint == null) {
                    throw new AppModelResolverException(
                            d.toCompactCoords() + " is missing version and is not found among the dependency constraints");
                }
                version = constraint.getArtifact().getVersion();
            }
            directDeps.add(new Dependency(
                    new DefaultArtifact(d.getGroupId(), d.getArtifactId(), d.getClassifier(), null, version,
                            mvn.getSession().getArtifactTypeRegistry().get(d.getType())),
                    d.getScope(), d.isOptional(), toAetherExclusions(d.getExclusions())));
        }

        return buildAppModel(mainDep, mainArtifact, directDeps, mvn.getRepositories(), Set.of(), managedDeps);
    }

    private ApplicationModel doResolveModel(ArtifactCoords coords,
            List<Dependency> directMvnDeps,
            Set<ArtifactKey> excludedArtifacts,
            ArtifactCoords managingProject,
            Set<ArtifactKey> reloadableModules)
            throws AppModelResolverException {
        if (coords == null) {
            throw new IllegalArgumentException("Application artifact is null");
        }
        Artifact mvnArtifact = toAetherArtifact(coords);

        Map<ArtifactKey, Dependency> managedDeps = null;
        List<RemoteRepository> managedRepos = List.of();
        if (managingProject != null) {
            final ArtifactDescriptorResult managingDescr = mvn.resolveDescriptor(toAetherArtifact(managingProject));
            managedDeps = DependencyUtils.toMap(managingDescr.getManagedDependencies());
            managedRepos = mvn.newResolutionRepositories(managingDescr.getRepositories());
        }

        List<RemoteRepository> aggregatedRepos = mvn.aggregateRepositories(managedRepos, mvn.getRepositories());
        final ResolvedDependencyBuilder appArtifact = resolve(coords, mvnArtifact, aggregatedRepos).setRuntimeCp();
        mvnArtifact = toAetherArtifact(appArtifact);
        final ArtifactDescriptorResult appArtifactDescr = resolveDescriptor(mvnArtifact, aggregatedRepos);

        if (managedDeps != null && !managedDeps.isEmpty()) {
            DependencyUtils.putAll(managedDeps, appArtifactDescr.getManagedDependencies());
        } else {
            managedDeps = DependencyUtils.toMap(appArtifactDescr.getManagedDependencies());
        }

        if (managingProject != null) {
            directMvnDeps = DependencyUtils.enforceManagedDependencies(directMvnDeps, appArtifactDescr.getDependencies(),
                    excludedArtifacts, managedDeps, Set.of());
        } else {
            directMvnDeps = DependencyUtils.mergeDependencies(directMvnDeps, appArtifactDescr.getDependencies(),
                    excludedArtifacts, managedDeps, Set.of());
        }

        aggregatedRepos = mvn.aggregateRepositories(aggregatedRepos,
                mvn.newResolutionRepositories(appArtifactDescr.getRepositories()));

        return buildAppModel(appArtifact, mvnArtifact, directMvnDeps, aggregatedRepos, reloadableModules, managedDeps);
    }

    private Set<String> getExcludedScopes() {
        if (test) {
            return Set.of();
        }
        if (devmode) {
            return Set.of(JavaScopes.TEST);
        }
        return Set.of(JavaScopes.PROVIDED, JavaScopes.TEST);
    }

    private ApplicationModel buildAppModel(ResolvedDependencyBuilder appArtifact,
            Artifact artifact, List<Dependency> directDeps, List<RemoteRepository> repos,
            Set<ArtifactKey> reloadableModules, Map<ArtifactKey, Dependency> managedDeps)
            throws AppModelResolverException {

        final ApplicationModelBuilder appBuilder = new ApplicationModelBuilder().setAppArtifact(appArtifact);
        if (appArtifact.getWorkspaceModule() != null) {
            appBuilder.addReloadableWorkspaceModule(appArtifact.getKey());
        }
        if (!reloadableModules.isEmpty()) {
            appBuilder.addReloadableWorkspaceModules(reloadableModules);
        }

        var filteredProvidedDeps = new ArrayList<Dependency>(0);
        var excludedScopes = getExcludedScopes();
        if (!excludedScopes.isEmpty()) {
            var filtered = new ArrayList<Dependency>(directDeps.size());
            for (var d : directDeps) {
                if (!excludedScopes.contains(d.getScope())) {
                    filtered.add(d);
                } else if (JavaScopes.PROVIDED.equals(d.getScope())) {
                    filteredProvidedDeps.add(d);
                }
            }
            directDeps = filtered;
        }
        var collectRtDepsRequest = MavenArtifactResolver.newCollectRequest(artifact, directDeps,
                new ArrayList<>(managedDeps.values()), List.of(), repos);
        try {
            long start = 0;
            boolean logTime = false;
            if (logTime) {
                start = System.currentTimeMillis();
            }
            if (legacyModelResolver) {
                ApplicationDependencyTreeResolver.newInstance()
                        .setArtifactResolver(mvn)
                        .setApplicationModelBuilder(appBuilder)
                        .setCollectReloadableModules(collectReloadableDeps && reloadableModules.isEmpty())
                        .setCollectCompileOnly(filteredProvidedDeps)
                        .setBuildTreeConsumer(depLogConfig == null ? null : depLogConfig.getMessageConsumer())
                        .setRuntimeModelOnly(runtimeModelOnly)
                        .setLaunchMode(getLaunchMode())
                        .setManagedDependencies(managedDeps)
                        .resolve(collectRtDepsRequest);
            } else {
                ApplicationDependencyResolver.newInstance()
                        .setArtifactResolver(mvn)
                        .setApplicationModelBuilder(appBuilder)
                        .setCollectReloadableModules(collectReloadableDeps && reloadableModules.isEmpty())
                        .setCollectCompileOnly(filteredProvidedDeps)
                        .setDependencyLogging(depLogConfig)
                        .setRuntimeModelOnly(runtimeModelOnly)
                        .setLaunchMode(getLaunchMode())
                        .setManagedDependencies(managedDeps)
                        .resolve(collectRtDepsRequest);
            }
            if (logTime) {
                System.err.println(
                        "Application model resolved in " + (System.currentTimeMillis() - start) + "ms, legacy="
                                + legacyModelResolver);
            }
        } catch (BootstrapDependencyProcessingException e) {
            throw new AppModelResolverException(
                    "Failed to inject extension deployment dependencies for " + appArtifact.toCompactCoords(), e);
        }

        return appBuilder.build();
    }

    private io.quarkus.maven.dependency.ResolvedDependencyBuilder resolve(ArtifactCoords coords, Artifact artifact,
            List<RemoteRepository> aggregatedRepos) throws BootstrapMavenException {

        final ResolvedDependencyBuilder depBuilder;
        if (ResolvedDependencyBuilder.class.isAssignableFrom(coords.getClass())) {
            depBuilder = (ResolvedDependencyBuilder) coords;
        } else {
            depBuilder = ResolvedDependencyBuilder.newInstance().setCoords(coords);
            if (coords instanceof ResolvedDependency resolved) {
                depBuilder.setResolvedPaths(resolved.getResolvedPaths());
            }
        }

        WorkspaceModule wsModule = depBuilder.getWorkspaceModule();
        if (wsModule == null && mvn.getProjectModuleResolver() != null) {
            wsModule = mvn.getProjectModuleResolver().getProjectModule(coords.getGroupId(), coords.getArtifactId(),
                    coords.getVersion());
            depBuilder.setWorkspaceModule(wsModule);
        }

        PathCollection resolvedPaths = depBuilder.getResolvedPaths();
        if ((devmode || test) && wsModule != null) {
            final ArtifactSources artifactSources = wsModule.getSources(coords.getClassifier());
            if (artifactSources != null) {
                final PathList.Builder pathBuilder = PathList.builder();
                collectSourceDirs(pathBuilder, artifactSources.getSourceDirs());
                collectSourceDirs(pathBuilder, artifactSources.getResourceDirs());
                if (!pathBuilder.isEmpty()) {
                    resolvedPaths = pathBuilder.build();
                    depBuilder.setResolvedPaths(resolvedPaths);
                }
            }
        }
        if (resolvedPaths == null || resolvedPaths.isEmpty()) {
            depBuilder.setResolvedPaths(PathList.of(resolve(artifact, aggregatedRepos).getArtifact().getFile().toPath()));
        }
        return depBuilder;
    }

    private static void collectSourceDirs(final PathList.Builder pathBuilder, Collection<SourceDir> resources) {
        for (SourceDir src : resources) {
            if (Files.exists(src.getOutputDir())) {
                final Path p = src.getOutputDir();
                if (!pathBuilder.contains(p)) {
                    pathBuilder.add(p);
                }
            }
        }
    }

    @Override
    public List<String> listLaterVersions(ArtifactCoords appArtifact, String upToVersion, boolean inclusive)
            throws AppModelResolverException {
        final VersionRangeResult rangeResult = resolveVersionRangeResult(appArtifact, appArtifact.getVersion(),
                false,
                upToVersion, inclusive);
        final List<Version> resolvedVersions = rangeResult.getVersions();
        final List<String> versions = new ArrayList<>(resolvedVersions.size());
        for (Version v : resolvedVersions) {
            versions.add(v.toString());
        }
        return versions;
    }

    @Override
    public String getNextVersion(ArtifactCoords appArtifact, String fromVersion,
            boolean fromVersionIncluded, String upToVersion,
            boolean upToVersionInclusive) throws AppModelResolverException {
        final VersionRangeResult rangeResult = resolveVersionRangeResult(appArtifact, fromVersion, fromVersionIncluded,
                upToVersion, upToVersionInclusive);
        return getEarliest(rangeResult);
    }

    @Override
    public String getLatestVersion(ArtifactCoords appArtifact, String upToVersion,
            boolean inclusive)
            throws AppModelResolverException {
        final VersionRangeResult rangeResult = resolveVersionRangeResult(appArtifact, appArtifact.getVersion(),
                false,
                upToVersion, inclusive);
        final String latest = getLatest(rangeResult);
        return latest == null ? appArtifact.getVersion() : latest;
    }

    @Override
    public String getLatestVersionFromRange(ArtifactCoords appArtifact, String range)
            throws AppModelResolverException {
        final VersionRangeResult rangeResult = resolveVersionRangeResult(appArtifact, range);
        return getLatest(rangeResult);
    }

    public List<RemoteRepository> resolveArtifactRepos(ArtifactCoords appArtifact) throws AppModelResolverException {
        return mvn.resolveDescriptor(toAetherArtifact(appArtifact)).getRepositories();
    }

    public void install(ArtifactCoords artifact, Path localPath)
            throws AppModelResolverException {
        mvn.install(new DefaultArtifact(artifact.getGroupId(), artifact.getArtifactId(), artifact.getClassifier(),
                artifact.getType(),
                artifact.getVersion(), Map.of(), localPath.toFile()));
    }

    private String getEarliest(final VersionRangeResult rangeResult) {
        final List<Version> versions = rangeResult.getVersions();
        if (versions.isEmpty()) {
            return null;
        }
        Version next = versions.get(0);
        for (int i = 1; i < versions.size(); ++i) {
            final Version candidate = versions.get(i);
            if (next.compareTo(candidate) > 0) {
                next = candidate;
            }
        }
        return next.toString();
    }

    private String getLatest(final VersionRangeResult rangeResult) {
        final List<Version> versions = rangeResult.getVersions();
        if (versions.isEmpty()) {
            return null;
        }
        Version next = versions.get(0);
        for (int i = 1; i < versions.size(); ++i) {
            final Version candidate = versions.get(i);
            if (candidate.compareTo(next) > 0) {
                next = candidate;
            }
        }
        return next.toString();
    }

    private VersionRangeResult resolveVersionRangeResult(ArtifactCoords appArtifact,
            String fromVersion,
            boolean fromVersionIncluded, String upToVersion, boolean upToVersionIncluded)
            throws AppModelResolverException {
        return resolveVersionRangeResult(appArtifact,
                (fromVersionIncluded ? '[' : '(')
                        + (fromVersion == null ? "" : fromVersion + ',')
                        + (upToVersion == null ? ')' : upToVersion + (upToVersionIncluded ? ']' : ')')));
    }

    private VersionRangeResult resolveVersionRangeResult(ArtifactCoords appArtifact, String range)
            throws AppModelResolverException {
        return mvn.resolveVersionRange(new DefaultArtifact(appArtifact.getGroupId(),
                appArtifact.getArtifactId(), appArtifact.getType(), range));
    }

    private static Artifact toAetherArtifact(ArtifactCoords artifact) {
        return new DefaultArtifact(artifact.getGroupId(), artifact.getArtifactId(),
                artifact.getClassifier(), artifact.getType(), artifact.getVersion());
    }

    private static List<Dependency> toAetherDeps(Collection<io.quarkus.maven.dependency.Dependency> directDeps) {
        if (directDeps.isEmpty()) {
            return List.of();
        }
        final List<Dependency> directMvnDeps = new ArrayList<>(directDeps.size());
        for (io.quarkus.maven.dependency.Dependency dep : directDeps) {
            directMvnDeps.add(new Dependency(toAetherArtifact(dep), dep.getScope()));
        }
        return directMvnDeps;
    }

    private static List<Exclusion> toAetherExclusions(Collection<ArtifactKey> keys) {
        if (keys.isEmpty()) {
            return List.of();
        }
        var result = new ArrayList<Exclusion>(keys.size());
        for (ArtifactKey key : keys) {
            result.add(new Exclusion(key.getGroupId(), key.getArtifactId(), key.getClassifier(),
                    key.getType() == null || key.getType().isBlank() ? ArtifactCoords.TYPE_JAR : key.getType()));
        }
        return result;
    }

    private ArtifactResult resolve(Artifact artifact, List<RemoteRepository> aggregatedRepos)
            throws BootstrapMavenException {
        try {
            return mvn.getSystem().resolveArtifact(mvn.getSession(),
                    new ArtifactRequest()
                            .setArtifact(artifact)
                            .setRepositories(aggregatedRepos));
        } catch (ArtifactResolutionException e) {
            throw new BootstrapMavenException("Failed to resolve artifact " + artifact, e);
        }
    }

    private ArtifactDescriptorResult resolveDescriptor(Artifact artifact, List<RemoteRepository> aggregatedRepos)
            throws BootstrapMavenException {
        try {
            return mvn.getSystem().readArtifactDescriptor(mvn.getSession(),
                    new ArtifactDescriptorRequest()
                            .setArtifact(artifact)
                            .setRepositories(aggregatedRepos));
        } catch (ArtifactDescriptorException e) {
            throw new BootstrapMavenException("Failed to read descriptor of " + artifact, e);
        }
    }
}
