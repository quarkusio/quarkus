package io.quarkus.bootstrap.resolver.maven;

import static io.quarkus.bootstrap.util.BootstrapUtils.matches;
import static io.quarkus.bootstrap.util.DependencyUtils.getCoords;
import static io.quarkus.bootstrap.util.DependencyUtils.getKey;
import static io.quarkus.bootstrap.util.DependencyUtils.getWinner;
import static io.quarkus.bootstrap.util.DependencyUtils.hasWinner;
import static io.quarkus.bootstrap.util.DependencyUtils.newDependencyBuilder;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.BiConsumer;

import org.apache.maven.model.Model;
import org.apache.maven.model.Relocation;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.collection.DependencyCollectionException;
import org.eclipse.aether.collection.DependencySelector;
import org.eclipse.aether.graph.DefaultDependencyNode;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.graph.Exclusion;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactDescriptorResult;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.util.artifact.JavaScopes;
import org.eclipse.aether.util.graph.selector.ExclusionDependencySelector;
import org.jboss.logging.Logger;

import io.quarkus.bootstrap.BootstrapConstants;
import io.quarkus.bootstrap.BootstrapDependencyProcessingException;
import io.quarkus.bootstrap.model.AppModelLaunchMode;
import io.quarkus.bootstrap.model.ApplicationModelBuilder;
import io.quarkus.bootstrap.model.PlatformImportsImpl;
import io.quarkus.bootstrap.resolver.AppModelResolverException;
import io.quarkus.bootstrap.resolver.maven.workspace.ModelUtils;
import io.quarkus.bootstrap.util.DependencyUtils;
import io.quarkus.bootstrap.workspace.WorkspaceModule;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactCoordsPattern;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.maven.dependency.DependencyBuilder;
import io.quarkus.maven.dependency.DependencyFlags;
import io.quarkus.maven.dependency.ResolvedDependency;
import io.quarkus.maven.dependency.ResolvedDependencyBuilder;
import io.quarkus.paths.PathTree;
import io.quarkus.paths.PathVisit;

public class ApplicationDependencyResolver {

    private static final Logger log = Logger.getLogger(ApplicationDependencyResolver.class);

    private static final String QUARKUS_RUNTIME_ARTIFACT = "quarkus.runtime";
    private static final String QUARKUS_EXTENSION_DEPENDENCY = "quarkus.ext";

    /* @formatter:off */
    private static final byte COLLECT_TOP_EXTENSION_RUNTIME_NODES = 0b0001;
    private static final byte COLLECT_DIRECT_DEPS =                 0b0010;
    private static final byte COLLECT_RELOADABLE_MODULES =          0b0100;
    private static final byte COLLECT_DEPLOYMENT_INJECTION_POINTS = 0b1000;
    /* @formatter:on */

    public static ApplicationDependencyResolver newInstance() {
        return new ApplicationDependencyResolver();
    }

    /**
     * Returns a task runner.
     *
     * @return task runner
     */
    private static ModelResolutionTaskRunner getTaskRunner() {
        return ModelResolutionTaskRunnerFactory.newTaskRunner();
    }

    private final ExtensionInfo EXT_INFO_NONE = new ExtensionInfo();

    private ApplicationDependencyMap dependencyMap;

    private List<AppDep> deploymentInjectionPoints = new ArrayList<>();
    private final Map<ArtifactKey, ExtensionInfo> allExtensions = new ConcurrentHashMap<>();
    private Collection<ConditionalDependency> conditionalDepsToProcess = new ConcurrentLinkedDeque<>();
    /**
     * The number of indexed {@link AppDep}s, the next {@link AppDep#index} to assign.
     * It is only accessed by the thread walking the dependency tree, never by the dependency visiting tasks.
     */
    private int appDepCount;
    /**
     * Session collecting the dependencies of activated conditional dependencies, see {@link #getConditionalDepsSession()}.
     * It is only accessed by the thread activating conditional dependencies.
     */
    private RepositorySystemSession conditionalDepsSession;

    private MavenArtifactResolver resolver;
    private Map<ArtifactKey, Dependency> managedDeps;
    /**
     * Values of {@link #managedDeps} shared by the collect requests, see {@link #getManagedDependencyList()}.
     * Reset whenever {@link #managedDeps} is modified.
     */
    private List<Dependency> managedDepList;
    private ApplicationModelBuilder appBuilder;

    private final Map<ArtifactKey, ArtifactCoords> relocationCache = new ConcurrentHashMap<>();
    private boolean collectReloadableModules;
    private DependencyLoggingConfig depLogging;
    private List<Dependency> collectCompileOnly;
    private boolean runtimeModelOnly;
    private AppModelLaunchMode launchMode = AppModelLaunchMode.PROD;

    /**
     * Maven artifact resolver that should be used to resolve application dependencies
     *
     * @param resolver Maven artifact resolver
     * @return self
     */
    public ApplicationDependencyResolver setArtifactResolver(MavenArtifactResolver resolver) {
        this.resolver = resolver;
        return this;
    }

    /**
     * Application model builder to add the resolved dependencies to.
     *
     * @param appBuilder application model builder
     * @return self
     */
    public ApplicationDependencyResolver setApplicationModelBuilder(ApplicationModelBuilder appBuilder) {
        this.appBuilder = appBuilder;
        return this;
    }

    /**
     * Whether to indicate which resolved dependencies are reloadable.
     *
     * @param collectReloadableModules whether indicate which resolved dependencies are reloadable
     * @return self
     */
    public ApplicationDependencyResolver setCollectReloadableModules(boolean collectReloadableModules) {
        this.collectReloadableModules = collectReloadableModules;
        return this;
    }

    /**
     * Dependency logging configuration. For example to log the resolved dependency tree.
     *
     * @param depLogging dependency logging configuration
     * @return self
     */
    public ApplicationDependencyResolver setDependencyLogging(DependencyLoggingConfig depLogging) {
        this.depLogging = depLogging;
        return this;
    }

    /**
     * In addition to resolving dependencies for the build classpath, also resolve these compile-only dependencies
     * and add them to the application model as {@link DependencyFlags#COMPILE_ONLY}.
     *
     * @param collectCompileOnly compile-only dependencies to add to the model
     * @return self
     */
    public ApplicationDependencyResolver setCollectCompileOnly(List<Dependency> collectCompileOnly) {
        this.collectCompileOnly = collectCompileOnly;
        return this;
    }

    /**
     * Whether to limit the resulting {@link io.quarkus.bootstrap.model.ApplicationModel} to the runtime dependencies.
     *
     * @param runtimeModelOnly whether to limit the resulting application model to the runtime dependencies
     * @return self
     */
    public ApplicationDependencyResolver setRuntimeModelOnly(boolean runtimeModelOnly) {
        this.runtimeModelOnly = runtimeModelOnly;
        return this;
    }

    /**
     * Sets the launch mode an application model is resolved for.
     *
     * @param launchMode the launch mode an application model is resolved for
     * @return self
     */
    public ApplicationDependencyResolver setLaunchMode(AppModelLaunchMode launchMode) {
        this.launchMode = launchMode;
        return this;
    }

    /**
     * Managed dependency version constraints.
     *
     * @param managedDeps managed dependency version constraints
     * @return self
     */
    public ApplicationDependencyResolver setManagedDependencies(Map<ArtifactKey, Dependency> managedDeps) {
        this.managedDeps = managedDeps;
        return this;
    }

    /**
     * Resolves application dependencies and adds the to the application model builder.
     *
     * @param collectRtDepsRequest request to collect runtime dependencies
     * @throws AppModelResolverException in case of a failure
     */
    public void resolve(CollectRequest collectRtDepsRequest) throws AppModelResolverException {

        dependencyMap = new ApplicationDependencyMap();

        collectPlatformProperties();

        DependencyNode root = resolveRuntimeDeps(collectRtDepsRequest);
        processRuntimeDeps(root);
        final Map<ArtifactKey, List<DependencyNode>> conditionalDeps = activateConditionalDeps();
        // resolve and inject deployment dependency branches for the top (first met) runtime extension nodes
        if (!runtimeModelOnly) {
            injectDeploymentDeps(conditionalDeps);
        }
        DependencyTreeConflictResolver.resolveWithConditionalDeps(root, conditionalDeps);
        populateModelBuilder(root);

        if (!runtimeModelOnly) {
            collectCompileOnly(collectRtDepsRequest, root);
        }
    }

    private void setDirectDeps(ResolvedDependencyBuilder builder) {
        final ArtifactDependencyMap depsMap = dependencyMap.get(builder);
        if (depsMap == null) {
            return;
        }
        final Collection<Dependency> collectedDeps = depsMap.getDependencies();
        final List<io.quarkus.maven.dependency.Dependency> directDeps = new ArrayList<>(collectedDeps.size());
        final List<ArtifactCoords> depCoords = new ArrayList<>(collectedDeps.size());
        // Track resolved keys to avoid duplicates (Maven's dependency collector may include both
        // original and relocated artifacts in collectedDeps)
        final Set<ArtifactKey> resolvedKeys = new HashSet<>(collectedDeps.size());
        for (Dependency dep : collectedDeps) {
            final Artifact a = dep.getArtifact();
            var depBuilder = DependencyBuilder.newInstance()
                    .setGroupId(a.getGroupId())
                    .setArtifactId(a.getArtifactId())
                    .setClassifier(a.getClassifier())
                    .setType(DependencyUtils.getType(a))
                    .setVersion(a.getVersion())
                    .setScope(dep.getScope());
            var depKey = depBuilder.getKey();
            var appDep = appBuilder.getDependency(depKey);
            if (appDep == null) {
                appDep = resolveRelocation(a, depBuilder);
            }
            // Determine the final resolved key (after relocation if any)
            final ArtifactKey resolvedKey;
            if (appDep != null) {
                resolvedKey = appDep.getKey();
            } else {
                resolvedKey = depKey;
            }
            // Skip if we've already processed this resolved dependency
            if (!resolvedKeys.add(resolvedKey)) {
                continue;
            }
            if (appDep == null) {
                depBuilder.setFlags(DependencyFlags.MISSING_FROM_APPLICATION);
            } else {
                depBuilder.setVersion(appDep.getVersion())
                        .setFlags(appDep.getFlags());
            }
            depBuilder.setOptional(dep.isOptional())
                    .setFlags(DependencyFlags.DIRECT);
            var directDep = depBuilder.build();
            directDeps.add(directDep);
            if (appDep != null) {
                depCoords.add(toPlainArtifactCoords(directDep));
            }
        }
        builder.setDependencies(depCoords)
                .setDirectDependencies(directDeps);
    }

    /**
     * When a dependency is not found in the application model, check if it was relocated
     * by resolving its artifact descriptor. If a relocation is found and the relocation target
     * exists in the application model, update the dependency builder coordinates and return
     * the target dependency.
     */
    private ResolvedDependencyBuilder resolveRelocation(Artifact artifact, DependencyBuilder depBuilder) {
        var artifactKey = getKey(artifact);
        var cached = relocationCache.get(artifactKey);
        if (cached != null) {
            var cachedKey = cached.getKey();
            if (!cachedKey.equals(artifactKey)) {
                depBuilder.setGroupId(cached.getGroupId())
                        .setArtifactId(cached.getArtifactId());
                var managedVersion = getManagedVersion(cachedKey);
                depBuilder.setVersion(managedVersion != null ? managedVersion : cached.getVersion());
                return appBuilder.getDependency(cachedKey);
            }
            return null;
        }

        Artifact targetArtifact = resolveTargetArtifact(artifact, getManagedVersion(artifactKey));
        depBuilder.setVersion(targetArtifact.getVersion());
        var targetCoords = getCoords(targetArtifact);
        if (!targetCoords.getKey().equals(artifactKey)) {
            relocationCache.put(artifactKey, targetCoords);
            depBuilder.setGroupId(targetCoords.getGroupId());
            depBuilder.setArtifactId(targetCoords.getArtifactId());
            return appBuilder.getDependency(targetCoords.getKey());
        }
        relocationCache.put(artifactKey, targetCoords);
        return null;
    }

    private String getManagedVersion(ArtifactKey artifactKey) {
        var managed = managedDeps != null ? managedDeps.get(artifactKey) : null;
        return managed != null ? managed.getArtifact().getVersion() : null;
    }

    /**
     * Checks whether the artifact has a configured relocation and, if so, returns the target artifact.
     * Otherwise, returns the original artifact.
     *
     * @param artifact artifact to resolve the POM for
     * @return relocation target or the original artifact in case relocation was not configured or could not be resolved
     */
    private Artifact resolveTargetArtifact(Artifact artifact, String managedVersion) {
        if (managedVersion != null && !managedVersion.equals(artifact.getVersion())) {
            artifact = artifact.setVersion(managedVersion);
        }
        try {
            Artifact pomArtifact = new DefaultArtifact(artifact.getGroupId(), artifact.getArtifactId(),
                    ArtifactCoords.DEFAULT_CLASSIFIER, ArtifactCoords.TYPE_POM,
                    artifact.getVersion());

            var pomResult = resolver.resolve(pomArtifact);
            if (pomResult.getArtifact().getFile() == null) {
                return artifact;
            }

            Model model = ModelUtils.readModel(pomResult.getArtifact().getFile().toPath());
            Relocation relocation = model.getDistributionManagement() == null ? null
                    : model.getDistributionManagement().getRelocation();
            if (relocation == null) {
                return artifact;
            }

            String targetGroupId = relocation.getGroupId() == null ? artifact.getGroupId() : relocation.getGroupId();
            String targetArtifactId = relocation.getArtifactId() == null ? artifact.getArtifactId()
                    : relocation.getArtifactId();
            String targetVersion = relocation.getVersion() == null ? artifact.getVersion() : relocation.getVersion();

            if (containsPropertyExpr(targetGroupId) || containsPropertyExpr(targetArtifactId)
                    || containsPropertyExpr(targetVersion)) {
                Artifact target = resolver.resolveDescriptor(artifact).getArtifact();
                managedVersion = getManagedVersion(getKey(target));
                if (managedVersion != null) {
                    target = target.setVersion(managedVersion);
                }
                return target;
            }

            managedVersion = getManagedVersion(ArtifactKey.of(targetGroupId, targetArtifactId,
                    artifact.getClassifier(), artifact.getExtension()));

            Artifact target = new DefaultArtifact(
                    targetGroupId,
                    targetArtifactId,
                    artifact.getClassifier(),
                    artifact.getExtension(),
                    managedVersion == null ? targetVersion : managedVersion);

            return resolveTargetArtifact(target, null);
        } catch (BootstrapMavenException | IOException e) {
            log.debugf("Failed to resolve POM for relocation check %s:%s:%s: %s",
                    artifact.getGroupId(), artifact.getArtifactId(), artifact.getVersion(), e.getMessage());
            return artifact;
        }
    }

    private static boolean containsPropertyExpr(String s) {
        return s != null && s.contains("${");
    }

    private static ArtifactCoords toPlainArtifactCoords(io.quarkus.maven.dependency.Dependency dep) {
        return ArtifactCoords.of(dep.getGroupId(), dep.getArtifactId(), dep.getClassifier(), dep.getType(), dep.getVersion());
    }

    /**
     * Activates satisfied conditional dependencies.
     * <p>
     * Conditional dependencies are activated in rounds. In each round, the queued conditional dependencies are visited
     * in the order they should be activated in, see {@link #copySortedByDeclaringDependency(Collection)}, and those whose
     * dependency conditions are satisfied by the application model are activated. A conditional dependency activated
     * in a round may satisfy the dependency conditions of the ones that follow it in the same round, as well as
     * add new conditional dependencies to the queue. The rounds stop once no conditional dependency could be activated.
     * <p>
     * Conditional dependencies declared by a conditional extension are queued only once the extension is activated.
     * A satisfied conditional dependency whose artifact is already present in the application is not activated again,
     * see {@link ConditionalDependency#addAsDirectDependency()}.
     * <p>
     * Activated conditional dependency nodes are not added to the dependency tree here. Instead, they are returned
     * keyed by the runtime artifact key of the extensions that declared them, so that during version conflict resolution
     * they are added as children of the extension nodes that win, see
     * {@link DependencyTreeConflictResolver#resolveWithConditionalDeps(DependencyNode, Map)}.
     *
     * @return activated conditional dependency nodes keyed by the runtime artifact key of the extensions that declared them
     */
    private Map<ArtifactKey, List<DependencyNode>> activateConditionalDeps() {
        if (conditionalDepsToProcess.isEmpty()) {
            return Map.of();
        }
        Map<ArtifactKey, List<DependencyNode>> activated = Map.of();
        boolean checkDependencyConditions = true;
        while (!conditionalDepsToProcess.isEmpty() && checkDependencyConditions) {
            checkDependencyConditions = false;
            final List<ConditionalDependency> unsatisfiedConditionalDeps = copySortedByDeclaringDependency(
                    conditionalDepsToProcess);
            conditionalDepsToProcess = new ConcurrentLinkedDeque<>();
            for (ConditionalDependency cd : unsatisfiedConditionalDeps) {
                if (!cd.isSatisfied()) {
                    conditionalDepsToProcess.add(cd);
                } else if (cd.isPresentInApplication()) {
                    // it keeps its current location in the dependency tree
                    cd.addAsDirectDependency();
                } else {
                    cd.activate();
                    if (activated.isEmpty()) {
                        activated = new HashMap<>();
                    }
                    activated.computeIfAbsent(getKey(cd.conditionalDep.parent.ext.runtimeNode.getArtifact()),
                            k -> new ArrayList<>(1)).add(cd.conditionalDep.node);
                    // if a dependency was activated, the remaining not satisfied conditions should be checked again
                    checkDependencyConditions = true;
                }
            }
        }
        conditionalDepsToProcess = List.of();
        return activated;
    }

    /**
     * Returns conditional dependencies in the order they should be activated: the conditional dependencies
     * of the dependencies closer to the root of the dependency tree first, according to {@link AppDep#index}.
     * <p>
     * Conditional dependencies are queued concurrently by dependency visiting tasks, so the order of the queue
     * is not deterministic, while the activation order determines which conditional dependency wins
     * if more than one of them depends on the same artifact.
     * The conditional dependencies of the same dependency are queued by a single task in the order they are declared in,
     * which is preserved, since the sort is stable.
     *
     * @param conditionalDeps conditional dependencies to sort
     * @return conditional dependencies in the order they should be activated
     */
    private static List<ConditionalDependency> copySortedByDeclaringDependency(
            Collection<ConditionalDependency> conditionalDeps) {
        if (conditionalDeps.size() == 1) {
            return List.of(conditionalDeps.iterator().next());
        }
        final List<ConditionalDependency> sorted = new ArrayList<>(conditionalDeps);
        sorted.sort(Comparator.comparingInt(cd -> cd.conditionalDep.parent.index));
        return sorted;
    }

    /**
     * Initializes resolved dependencies that haven't been initialized and adds them to the application model builder.
     *
     * @param root the root node of the dependency tree
     */
    private void populateModelBuilder(DependencyNode root) {
        var app = new AppDep(root);
        app.resolvedDep = appBuilder.getApplicationArtifact();
        initMissingDependencies(app);
        for (var d : app.children) {
            d.addToModel();
        }

        // clear reloadable flags for local dependencies that aren't reloadable
        for (var d : appBuilder.getDependencies()) {
            if (!d.isFlagSet(DependencyFlags.RELOADABLE) && !d.isFlagSet(DependencyFlags.VISITED)) {
                d.setFlags(DependencyFlags.VISITED);
                clearReloadableFlag(d);
            }
        }

        for (var d : appBuilder.getDependencies()) {
            d.clearFlag(DependencyFlags.VISITED);
            if (d.isFlagSet(DependencyFlags.RELOADABLE)) {
                appBuilder.addReloadableWorkspaceModule(d.getKey());
            }
        }

        handleExcludedArtifacts();

        // set collected direct dependencies
        setDirectDeps();

        if (depLogging != null) {
            new AppDepLogger().log(app);
        }
    }

    private void setDirectDeps() {
        ModelResolutionTaskRunner taskRunner = getTaskRunner();
        taskRunner.run(() -> setDirectDeps(appBuilder.getApplicationArtifact()));
        for (var d : appBuilder.getDependencies()) {
            taskRunner.run(() -> setDirectDeps(d));
        }
        taskRunner.waitForCompletion();
    }

    private void handleExcludedArtifacts() {
        if (appBuilder.getExcludedArtifacts().isEmpty()) {
            return;
        }
        final ArtifactCoordsPattern[] excludePatterns = appBuilder.getExcludedArtifacts().toArray(new ArtifactCoordsPattern[0]);
        final Iterator<ResolvedDependencyBuilder> depIterator = appBuilder.getDependencies().iterator();
        while (depIterator.hasNext()) {
            final ResolvedDependencyBuilder dep = depIterator.next();
            if (matches(dep, excludePatterns)) {
                depIterator.remove();
            }
        }
        // since we've just applied the configured exclusions,
        // clear excluded artifacts to avoid extra matching later
        appBuilder.clearExcludedArtifacts();
    }

    /**
     * Initializes dependencies that haven't been initialized yet.
     *
     * @param app the root of the application
     */
    private void initMissingDependencies(AppDep app) {
        final ModelResolutionTaskRunner taskRunner = getTaskRunner();
        app.scheduleDependencyVisits(taskRunner, AppDep::initMissingDependencies);
        taskRunner.waitForCompletion();
    }

    /**
     * Collects and injects deployment dependencies into the application dependency graph
     */
    private void injectDeploymentDeps(Map<ArtifactKey, List<DependencyNode>> conditionalDeps) {
        for (var dep : collectDeploymentDeps()) {
            dep.injectDeploymentDependency(conditionalDeps);
        }
    }

    private Collection<AppDep> collectDeploymentDeps() {
        final ConcurrentLinkedDeque<AppDep> injectQueue = new ConcurrentLinkedDeque<>();
        final ModelResolutionTaskRunner taskRunner;
        if (deploymentInjectionPoints.size() == 1 || ModelResolutionTaskRunnerFactory.isDefaultRunnerBlocking()) {
            taskRunner = ModelResolutionTaskRunnerFactory.getBlockingTaskRunner();
        } else {
            // We've been running into Maven resolver failures to acquire a lock to a local fail when resolving dependencies lately.
            // This error handler will catch those errors and will re-try the corresponding tasks with the blocking task runner.
            taskRunner = ModelResolutionTaskRunnerFactory.getNonBlockingTaskRunner(new RetryLockAcquisitionErrorHandler());
        }
        // initialize the managed dependency list shared by the tasks collecting deployment dependencies
        getManagedDependencyList();
        for (AppDep extDep : deploymentInjectionPoints) {
            extDep.scheduleCollectDeploymentDeps(taskRunner, injectQueue);
        }
        deploymentInjectionPoints = List.of();
        taskRunner.waitForCompletion();
        return injectQueue;
    }

    /**
     * Resolves and adds compile-only dependencies to the application model with the {@link DependencyFlags#COMPILE_ONLY} flag.
     * Compile-only dependencies are resolved as direct dependencies of the root with all the previously resolved dependencies
     * enforced as version constraints to make sure compile-only dependencies do not override runtime dependencies of the final
     * application.
     *
     * @param collectRtDepsRequest original runtime dependencies collection request
     * @param root the root node of the Quarkus build time dependency tree
     * @throws BootstrapMavenException in case of a failure
     */
    private void collectCompileOnly(CollectRequest collectRtDepsRequest, DependencyNode root) throws BootstrapMavenException {
        if (collectCompileOnly.isEmpty()) {
            return;
        }
        // add all the build time dependencies as version constraints
        var depStack = new ArrayDeque<List<DependencyNode>>();
        var children = root.getChildren();
        while (children != null) {
            for (DependencyNode node : children) {
                managedDeps.putIfAbsent(DependencyUtils.getKey(node.getArtifact()), node.getDependency());
                if (!node.getChildren().isEmpty()) {
                    depStack.add(node.getChildren());
                }
            }
            children = depStack.poll();
        }
        managedDepList = null;
        final CollectRequest request = new CollectRequest()
                .setDependencies(collectCompileOnly)
                .setManagedDependencies(getManagedDependencyList())
                .setRepositories(collectRtDepsRequest.getRepositories());
        if (collectRtDepsRequest.getRoot() != null) {
            request.setRoot(collectRtDepsRequest.getRoot());
        } else {
            request.setRootArtifact(collectRtDepsRequest.getRootArtifact());
        }

        try {
            root = resolver.getSystem().collectDependencies(resolver.getSession(), request).getRoot();
        } catch (DependencyCollectionException e) {
            throw new BootstrapDependencyProcessingException(
                    "Failed to collect compile-only dependencies of " + root.getArtifact(), e);
        }
        children = root.getChildren();
        int flags = DependencyFlags.DIRECT | DependencyFlags.COMPILE_ONLY;
        while (children != null) {
            for (DependencyNode node : children) {
                if (hasWinner(node)) {
                    continue;
                }
                var dep = appBuilder.getDependency(getKey(node.getArtifact()));
                if (dep == null) {
                    dep = newDependencyBuilder(node, resolver).setFlags(flags);
                    if (getExtensionInfoOrNull(node.getArtifact(), node.getRepositories()) != null) {
                        dep.setFlags(DependencyFlags.RUNTIME_EXTENSION_ARTIFACT);
                        if (dep.isFlagSet(DependencyFlags.DIRECT)) {
                            dep.setFlags(DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
                        }
                    }
                    appBuilder.addDependency(dep);
                } else {
                    dep.setFlags(DependencyFlags.COMPILE_ONLY);
                }
                if (!node.getChildren().isEmpty()) {
                    depStack.add(node.getChildren());
                }
            }
            flags = DependencyFlags.COMPILE_ONLY;
            children = depStack.poll();
        }
    }

    /**
     * Collects platform release information and platform build properties by looking for platform properties
     * artifacts among the dependency version constraints of the project (it's not a direct dependency).
     *
     * @throws AppModelResolverException in case a properties artifact could not be resolved
     */
    private void collectPlatformProperties() throws AppModelResolverException {
        final PlatformImportsImpl platformReleases = new PlatformImportsImpl();
        for (Dependency d : managedDeps.values()) {
            final Artifact artifact = d.getArtifact();
            final String extension = artifact.getExtension();
            if ("json".equals(extension)
                    && artifact.getArtifactId().endsWith(BootstrapConstants.PLATFORM_DESCRIPTOR_ARTIFACT_ID_SUFFIX)) {
                platformReleases.addPlatformDescriptor(artifact.getGroupId(), artifact.getArtifactId(),
                        artifact.getClassifier(), extension,
                        artifact.getVersion());
            } else if ("properties".equals(extension)
                    && artifact.getArtifactId().endsWith(BootstrapConstants.PLATFORM_PROPERTIES_ARTIFACT_ID_SUFFIX)) {
                platformReleases.addPlatformProperties(artifact.getGroupId(), artifact.getArtifactId(),
                        artifact.getClassifier(), extension,
                        artifact.getVersion(), resolver.resolve(artifact).getArtifact().getFile().toPath());
            }
        }
        appBuilder.setPlatformImports(platformReleases);
    }

    private void clearReloadableFlag(ResolvedDependencyBuilder dep) {
        final ArtifactDependencyMap depMap = dependencyMap.get(dep);
        if (depMap != null) {
            for (var depKey : depMap.getKeys()) {
                final ResolvedDependencyBuilder child = appBuilder.getDependency(depKey);
                if (child != null && !child.isFlagSet(DependencyFlags.VISITED)) {
                    child.setFlags(DependencyFlags.VISITED);
                    child.clearFlag(DependencyFlags.RELOADABLE);
                    clearReloadableFlag(child);
                }
            }
        }
    }

    /**
     * Resolves a project's runtime dependencies. This is the first step in the Quarkus application model resolution.
     * These dependencies do not include Quarkus conditional dependencies.
     *
     * @param request collect dependencies request
     * @return the root of the resolved dependency tree
     * @throws AppModelResolverException in case dependencies could not be resolved
     */
    private DependencyNode resolveRuntimeDeps(CollectRequest request)
            throws AppModelResolverException {

        var ctx = new BootstrapMavenContext(BootstrapMavenContext.config()
                .setRepositorySystem(resolver.getSystem())
                .setRepositorySystemSession(getSessionWithDirectDepsCollector())
                .setRemoteRepositories(resolver.getRepositories())
                .setRemoteRepositoryManager(resolver.getRemoteRepositoryManager())
                .setCurrentProject(resolver.getMavenContext().getCurrentProject())
                // no need to discover the workspace in case the current project isn't available
                .setWorkspaceDiscovery(resolver.getMavenContext().getCurrentProject() != null));
        resolver = new MavenArtifactResolver(ctx);

        try {
            return resolver.getSystem().collectDependencies(resolver.getSession(), request).getRoot();
        } catch (DependencyCollectionException e) {
            final Artifact a = request.getRoot() == null ? request.getRootArtifact() : request.getRoot().getArtifact();
            throw new BootstrapMavenException("Failed to resolve dependencies for " + a, e);
        }
    }

    private DefaultRepositorySystemSession getSessionWithDirectDepsCollector() {
        final RepositorySystemSession session = resolver.getSession();
        final DefaultRepositorySystemSession mutableSession = new DefaultRepositorySystemSession(session);
        mutableSession.setDependencySelector(
                new DirectDependencyCollectorFactory(session.getDependencySelector(), dependencyMap));
        return mutableSession;
    }

    private boolean isRuntimeArtifact(ArtifactKey key) {
        final ResolvedDependencyBuilder dep = appBuilder.getDependency(key);
        return dep != null && dep.isFlagSet(DependencyFlags.RUNTIME_CP);
    }

    private void processRuntimeDeps(DependencyNode root) {
        final AppDep appRoot = new AppDep(root);
        visitRuntimeDeps(appRoot);
        appRoot.setChildFlags((byte) (COLLECT_TOP_EXTENSION_RUNTIME_NODES
                | COLLECT_DIRECT_DEPS
                | COLLECT_DEPLOYMENT_INJECTION_POINTS
                | (collectReloadableModules ? COLLECT_RELOADABLE_MODULES : 0)));
    }

    private void visitRuntimeDeps(AppDep appRoot) {
        final ModelResolutionTaskRunner taskRunner = getTaskRunner();
        appRoot.scheduleDependencyVisits(taskRunner, AppDep::scheduleRuntimeVisit);
        taskRunner.waitForCompletion();
    }

    private class AppDep {
        final AppDep parent;
        final DependencyNode node;
        ExtensionDependency ext;
        ResolvedDependencyBuilder resolvedDep;
        final List<AppDep> children;
        /**
         * Position of this dependency in the breadth-first order the dependency tree is walked in.
         * The dependencies of the runtime dependency tree are indexed first, followed by the dependencies
         * added by each activated conditional dependency, in the order of activation.
         * It determines the order in which conditional dependencies are activated, see
         * {@link #copySortedByDeclaringDependency(Collection)}.
         */
        int index;

        AppDep(DependencyNode node) {
            this(null, node, -1);
        }

        AppDep(AppDep parent, DependencyNode node, int index) {
            this.parent = parent;
            this.node = node;
            this.index = index;
            this.children = new ArrayList<>(node.getChildren().size());
        }

        /**
         * Makes sure this dependency and its dependencies are added to the application model builder.
         * The method will add this dependency to the model builder if {@link DependencyFlags#VISITED} isn't set.
         * If {@link DependencyFlags#VISITED} is set, the method will clear it.
         */
        void addToModel() {
            for (var child : children) {
                child.addToModel();
            }
            // this node is added after its children to stay compatible with the legacy impl
            if (resolvedDep.isFlagSet(DependencyFlags.VISITED)) {
                resolvedDep.clearFlag(DependencyFlags.VISITED);
            } else {
                appBuilder.addDependency(resolvedDep);
            }
        }

        /**
         * Checks whether this dependency and its dependencies are present in the application model builder.
         * The method will set {@link DependencyFlags#VISITED} on the dependencies that are already present in the model
         * builder.
         * Dependencies that are missing from the model builder will be resolved but not added to the model builder.
         * They are not added to the model here yet, just for backwards compatibility of dependency ordering in the model.
         *
         * @param taskRunner task runner
         */
        void initMissingDependencies(ModelResolutionTaskRunner taskRunner) {
            resolvedDep = appBuilder.getDependency(getKey(node.getArtifact()));
            if (resolvedDep != null) {
                resolvedDep.setFlags(DependencyFlags.VISITED);
            } else {
                taskRunner.run(this::initResolvedDependency);
            }
        }

        /**
         * Creates a dependency (resolving the artifact if necessary) that will be later added to the application model.
         */
        void initResolvedDependency() {
            try {
                resolvedDep = newDependencyBuilder(node, resolver);
            } catch (BootstrapMavenException e) {
                throw new RuntimeException(e);
            }
            if (!runtimeModelOnly) {
                resolvedDep.setDeploymentCp();
            }
        }

        void scheduleRuntimeVisit(ModelResolutionTaskRunner taskRunner) {
            taskRunner.run(this::visitRuntimeDependency);
        }

        void visitRuntimeDependency() {
            final Artifact artifact = node.getArtifact();
            if (resolvedDep == null) {
                resolvedDep = appBuilder.getDependency(getKey(artifact));
            }

            // in case it was relocated it might not survive conflict resolution in the deployment graph
            if (!node.getRelocations().isEmpty()) {
                ((DefaultDependencyNode) node).setRelocations(List.of());
            }
            if (resolvedDep == null) {
                WorkspaceModule module = null;
                if (resolver.getProjectModuleResolver() != null) {
                    module = resolver.getProjectModuleResolver().getProjectModule(artifact.getGroupId(),
                            artifact.getArtifactId(), artifact.getVersion());
                }
                try {
                    resolvedDep = DependencyUtils.toAppArtifact(getResolvedArtifact(), module)
                            .setType(DependencyUtils.getType(artifact))
                            .setOptional(node.getDependency().isOptional())
                            .setScope(node.getDependency().getScope())
                            .setFlags(DependencyFlags.RUNTIME_CP | DependencyFlags.DEPLOYMENT_CP);
                    if (JavaScopes.PROVIDED.equals(resolvedDep.getScope())) {
                        resolvedDep.setFlags(DependencyFlags.COMPILE_ONLY);
                    }
                    var ext = getExtensionDependencyOrNull();
                    if (ext != null) {
                        resolvedDep.setRuntimeExtensionArtifact();
                        collectConditionalDependencies();
                    }
                } catch (DeploymentInjectionException e) {
                    throw e;
                } catch (Exception t) {
                    throw new DeploymentInjectionException("Failed to inject extension deployment dependencies", t);
                }
            }
        }

        /**
         * Walks the dependencies of this dependency, and their dependencies, in breadth-first order,
         * calling the visitor for each of them. The visited dependencies are indexed in the same order.
         *
         * @param taskRunner task runner
         * @param visitor dependency visitor, which may schedule tasks but must not walk the dependencies of
         *        the visited one
         */
        void scheduleDependencyVisits(ModelResolutionTaskRunner taskRunner,
                BiConsumer<AppDep, ModelResolutionTaskRunner> visitor) {
            filterChildren();
            final Deque<AppDep> queue = new ArrayDeque<>(children);
            while (!queue.isEmpty()) {
                final AppDep dep = queue.poll();
                visitor.accept(dep, taskRunner);
                dep.filterChildren();
                queue.addAll(dep.children);
            }
        }

        /**
         * Filters out dependency nodes that point out to nodes that survived version conflict resolution.
         */
        private void filterChildren() {
            var childNodes = node.getChildren();
            List<DependencyNode> filtered = null;
            for (int i = 0; i < childNodes.size(); ++i) {
                var childNode = childNodes.get(i);
                if (getWinner(childNode) == null) {
                    children.add(new AppDep(this, childNode, appDepCount++));
                    if (filtered != null) {
                        filtered.add(childNode);
                    }
                } else {
                    if (filtered == null) {
                        filtered = new ArrayList<>(childNodes.size());
                        for (int j = 0; j < i; ++j) {
                            filtered.add(childNodes.get(j));
                        }
                    }
                }
            }
            if (filtered != null) {
                node.setChildren(filtered);
            }
        }

        void setChildFlags(byte walkingFlags) {
            for (var c : children) {
                c.setFlags(walkingFlags);
            }
        }

        void setFlags(byte walkingFlags) {

            var existingDep = appBuilder.getDependency(resolvedDep.getKey());
            if (existingDep == null) {
                appBuilder.addDependency(resolvedDep);
                if (ext != null) {
                    final ArtifactKey deploymentKey = getKey(ext.info.deploymentArtifact);
                    if (!managedDeps.containsKey(deploymentKey)) {
                        managedDeps.put(deploymentKey, new Dependency(ext.info.deploymentArtifact, JavaScopes.COMPILE));
                        managedDepList = null;
                    }
                }
            } else if (existingDep != resolvedDep) {
                throw new IllegalStateException(node.getArtifact() + " is already present in the application model");
            }

            resolvedDep.setDirect(isFlagOn(walkingFlags, COLLECT_DIRECT_DEPS));
            if (ext != null) {
                ext.info.ensureActivated(appBuilder);
                if (isFlagOn(walkingFlags, COLLECT_TOP_EXTENSION_RUNTIME_NODES)) {
                    walkingFlags = clearFlag(walkingFlags, COLLECT_TOP_EXTENSION_RUNTIME_NODES);
                    resolvedDep.setFlags(DependencyFlags.TOP_LEVEL_RUNTIME_EXTENSION_ARTIFACT);
                }
                if (isFlagOn(walkingFlags, COLLECT_DEPLOYMENT_INJECTION_POINTS)) {
                    walkingFlags = clearFlag(walkingFlags, COLLECT_DEPLOYMENT_INJECTION_POINTS);
                    ext.extDeps = new ArrayList<>();
                    deploymentInjectionPoints.add(this);
                } else if (!ext.presentInTargetGraph) {
                    var parentExtDep = parent;
                    while (parentExtDep != null) {
                        if (parentExtDep.ext != null && parentExtDep.ext.extDeps != null) {
                            parentExtDep.ext.addExtensionDependency(ext);
                            break;
                        }
                        parentExtDep = parentExtDep.parent;
                    }
                }
            }
            if (isFlagOn(walkingFlags, COLLECT_RELOADABLE_MODULES)) {
                if (resolvedDep.getWorkspaceModule() != null
                        && !resolvedDep.isFlagSet(DependencyFlags.RUNTIME_EXTENSION_ARTIFACT)) {
                    resolvedDep.setReloadable();
                } else {
                    walkingFlags = clearFlag(walkingFlags, COLLECT_RELOADABLE_MODULES);
                }
            }

            walkingFlags = clearFlag(walkingFlags, COLLECT_DIRECT_DEPS);
            setChildFlags(walkingFlags);
        }

        private ExtensionDependency getExtensionDependencyOrNull() {
            if (ext != null) {
                return ext;
            }
            ext = ExtensionDependency.get(node);
            if (ext == null) {
                final ExtensionInfo extInfo = getExtensionInfoOrNull(node.getArtifact(), node.getRepositories());
                if (extInfo != null) {
                    ext = new ExtensionDependency(extInfo, node, collectExclusions());
                }
            }
            return ext;
        }

        private Collection<Exclusion> collectExclusions() {
            if (parent == null) {
                return List.of();
            }
            Collection<Exclusion> exclusions = null;
            var next = this;
            while (next != null) {
                if (next.ext != null) {
                    if (exclusions == null) {
                        return next.ext.exclusions;
                    }
                    exclusions.addAll(next.ext.exclusions);
                    return exclusions;
                }
                var nextExcl = next.node.getDependency() == null ? null : next.node.getDependency().getExclusions();
                if (nextExcl != null && !nextExcl.isEmpty()) {
                    if (exclusions == null) {
                        exclusions = new ArrayList<>(nextExcl);
                    } else {
                        exclusions.addAll(nextExcl);
                    }
                }
                next = next.parent;
            }
            return exclusions == null ? List.of() : exclusions;
        }

        Artifact getResolvedArtifact() {
            var result = node.getArtifact();
            if (result.getFile() == null) {
                result = resolve(result, node.getRepositories());
                node.setArtifact(result);
            }
            return result;
        }

        /**
         * Collects information about the conditional dependencies and adds them to the processing queue.
         */
        private void collectConditionalDependencies() {
            if (ext == null || ext.info.conditionalDeps.length == 0 || ext.conditionalDepsQueued) {
                return;
            }
            ext.conditionalDepsQueued = true;

            final DependencySelector selector = ext.exclusions == null ? null
                    : new ExclusionDependencySelector(ext.exclusions);
            for (Artifact conditionalArtifact : ext.info.conditionalDeps) {
                if (selector != null && !selector.selectDependency(new Dependency(conditionalArtifact, JavaScopes.RUNTIME))) {
                    continue;
                }
                conditionalArtifact = resolve(conditionalArtifact, ext.runtimeNode.getRepositories());
                final ExtensionInfo condExtInfo = getExtensionInfoOrNull(conditionalArtifact,
                        ext.runtimeNode.getRepositories());
                if (condExtInfo != null && condExtInfo.activated) {
                    continue;
                }
                // conditional dependencies of a conditional extension are queued only once it is activated
                conditionalDepsToProcess.add(new ConditionalDependency(conditionalArtifact, condExtInfo, this));
            }
        }

        private void scheduleCollectDeploymentDeps(ModelResolutionTaskRunner taskRunner,
                ConcurrentLinkedDeque<AppDep> injectQueue) {
            var resolvedDep = appBuilder.getDependency(getKey(ext.info.deploymentArtifact));
            if (resolvedDep == null) {
                taskRunner.run(this::collectDeploymentDeps);
                injectQueue.add(this);
            } else {
                // if resolvedDep isn't null, it means the deployment artifact is on the runtime classpath
                // in which case we also clear the reloadable flag on it, in case it's coming from the workspace
                resolvedDep.clearFlag(DependencyFlags.RELOADABLE);
            }
        }

        private void collectDeploymentDeps() {
            ext.collectDeploymentDeps();
        }

        private void injectDeploymentDependency(Map<ArtifactKey, List<DependencyNode>> conditionalDeps) {
            ext.injectDeploymentDependency(parent, conditionalDeps);
        }
    }

    private static byte clearFlag(byte flags, byte flag) {
        return (flags & flag) > 0 ? (byte) (flags ^ flag) : flags;
    }

    private static boolean isFlagOn(byte flags, byte flag) {
        return (flags & flag) > 0;
    }

    private ExtensionInfo getExtensionInfoOrNull(Artifact artifact, List<RemoteRepository> repos) {
        if (!artifact.getExtension().equals(ArtifactCoords.TYPE_JAR)) {
            return null;
        }
        ExtensionInfo ext = allExtensions.computeIfAbsent(getKey(artifact), k -> resolveExtensionInfo(artifact, repos));
        return ext == EXT_INFO_NONE ? null : ext;
    }

    private ExtensionInfo resolveExtensionInfo(Artifact artifact, List<RemoteRepository> repos) {
        artifact = resolve(artifact, repos);
        final Properties descriptor = PathTree.ofDirectoryOrArchive(artifact.getFile().toPath())
                .apply(BootstrapConstants.DESCRIPTOR_PATH, ApplicationDependencyResolver::readExtensionProperties);
        if (descriptor == null) {
            return EXT_INFO_NONE;
        }
        try {
            return new ExtensionInfo(artifact, descriptor, launchMode);
        } catch (BootstrapDependencyProcessingException e) {
            throw new RuntimeException("Failed to collect extension information for " + artifact, e);
        }
    }

    private static Properties readExtensionProperties(PathVisit visit) {
        if (visit == null) {
            return null;
        }
        try {
            final Properties rtProps = new Properties();
            try (BufferedReader reader = Files.newBufferedReader(visit.getPath())) {
                rtProps.load(reader);
            }
            return rtProps;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private DependencyNode collectDependencies(Artifact artifact, Collection<Exclusion> exclusions,
            List<RemoteRepository> repos) {
        return collectDependencies(resolver.getSession(), artifact, exclusions, repos);
    }

    /**
     * Returns a session collecting the dependencies of activated conditional dependencies.
     * <p>
     * An activated conditional dependency only adds dependencies that are new to the application,
     * it never overrides the ones that have already been resolved, regardless of how close to the root of the
     * dependency tree its nodes appear. So the dependencies already present in the application model are not collected,
     * together with their dependencies, see {@link NewDependencySelector}. Otherwise, the dependencies of a node
     * losing to the one present in the model, e.g. the ones excluded from the latter, would be added to the model.
     *
     * @return session collecting the dependencies of activated conditional dependencies
     */
    private RepositorySystemSession getConditionalDepsSession() {
        if (conditionalDepsSession == null) {
            final RepositorySystemSession session = resolver.getSession();
            conditionalDepsSession = new DefaultRepositorySystemSession(session)
                    .setDependencySelector(new NewDependencySelector(session.getDependencySelector(), appBuilder));
        }
        return conditionalDepsSession;
    }

    private DependencyNode collectDependencies(RepositorySystemSession session, Artifact artifact,
            Collection<Exclusion> exclusions, List<RemoteRepository> repos) {
        final CollectRequest collectRequest = getCollectRequest(artifact, exclusions, repos);
        final DependencyNode root;
        try {
            root = resolver.getSystem()
                    .collectDependencies(session, collectRequest)
                    .getRoot();
        } catch (DependencyCollectionException e) {
            throw new DeploymentInjectionException("Failed to collect dependencies for " + artifact, e);
        }
        if (root.getChildren().size() != 1) {
            throw new DeploymentInjectionException("Only one child expected but got " + root.getChildren());
        }
        return root.getChildren().get(0);
    }

    /**
     * Returns the managed dependencies as an immutable list, which is created once and shared by the collect requests
     * until the managed dependencies are modified.
     * <p>
     * The managed dependencies are modified only by the thread walking the dependency tree. The list is created
     * before the deployment dependencies are collected concurrently, see {@link #collectDeploymentDeps()}.
     *
     * @return managed dependencies
     */
    private List<Dependency> getManagedDependencyList() {
        var list = managedDepList;
        if (list == null) {
            managedDepList = list = List.copyOf(managedDeps.values());
        }
        return list;
    }

    private CollectRequest getCollectRequest(Artifact artifact, Collection<Exclusion> exclusions,
            List<RemoteRepository> repos) {
        final ArtifactDescriptorResult descr;
        try {
            descr = resolver.resolveDescriptor(artifact, repos);
        } catch (BootstrapMavenException e) {
            throw new DeploymentInjectionException("Failed to resolve descriptor for " + artifact, e);
        }
        final List<Dependency> effectiveConstraints;
        if (descr.getManagedDependencies().isEmpty()) {
            effectiveConstraints = getManagedDependencyList();
        } else {
            final Map<ArtifactKey, Dependency> effecctiveMap = new HashMap<>(managedDeps);
            DependencyUtils.putAll(effecctiveMap, descr.getManagedDependencies());
            effectiveConstraints = new ArrayList<>(effecctiveMap.values());
        }
        return new CollectRequest()
                .setManagedDependencies(effectiveConstraints)
                .setRepositories(repos)
                // formal root artifact
                .setRootArtifact(new DefaultArtifact("io.quarkus", "quarkus-root-artifact", ArtifactCoords.TYPE_JAR, "1.0"))
                .setDependencies(List.of(new Dependency(artifact, JavaScopes.COMPILE, false, exclusions)));
    }

    private Artifact resolve(Artifact artifact, List<RemoteRepository> repos) {
        if (artifact.getFile() != null) {
            return artifact;
        }
        try {
            return resolver.getSystem().resolveArtifact(resolver.getSession(),
                    new ArtifactRequest()
                            .setArtifact(artifact)
                            .setRepositories(repos))
                    .getArtifact();
        } catch (ArtifactResolutionException e) {
            throw new DeploymentInjectionException("Failed to resolve artifact " + artifact, e);
        }
    }

    private class ExtensionDependency {

        static ExtensionDependency get(DependencyNode node) {
            return (ExtensionDependency) node.getData().get(QUARKUS_EXTENSION_DEPENDENCY);
        }

        final ExtensionInfo info;
        final DependencyNode runtimeNode;
        final Collection<Exclusion> exclusions;
        boolean conditionalDepsQueued;
        private List<ExtensionDependency> extDeps;
        private DependencyNode deploymentNode;
        private boolean presentInTargetGraph;

        ExtensionDependency(ExtensionInfo info, DependencyNode node, Collection<Exclusion> exclusions) {
            this.runtimeNode = node;
            this.info = info;
            this.exclusions = exclusions;

            @SuppressWarnings("unchecked")
            final Map<Object, Object> data = (Map<Object, Object>) node.getData();
            if (data.isEmpty()) {
                node.setData(QUARKUS_EXTENSION_DEPENDENCY, this);
            } else if (data.put(QUARKUS_EXTENSION_DEPENDENCY, this) != null) {
                throw new IllegalStateException(
                        "Dependency node " + node + " has already been associated with an extension dependency");
            }
        }

        void addExtensionDependency(ExtensionDependency dep) {
            if (extDeps == null) {
                extDeps = new ArrayList<>();
            }
            extDeps.add(dep);
        }

        private void collectDeploymentDeps() {
            log.debugf("Collecting dependencies of %s", info.deploymentArtifact);
            deploymentNode = collectDependencies(info.deploymentArtifact, exclusions, runtimeNode.getRepositories());
            if (deploymentNode.getChildren().isEmpty()) {
                throw new RuntimeException(
                        "Failed to collect dependencies of " + deploymentNode.getArtifact()
                                + ": either its POM could not be resolved from the available Maven repositories "
                                + "or the artifact does not have any dependencies while at least a dependency on the runtime artifact "
                                + info.runtimeArtifact + " is expected");
            }
            ensureScopeAndOptionality(deploymentNode, runtimeNode.getDependency().getScope(),
                    runtimeNode.getDependency().isOptional());

            replaceRuntimeExtensionNodes(deploymentNode);
            if (!presentInTargetGraph) {
                throw new RuntimeException(
                        "Quarkus extension deployment artifact " + deploymentNode.getArtifact()
                                + " does not appear to depend on the corresponding runtime artifact "
                                + info.runtimeArtifact);
            }
        }

        private void injectDeploymentDependency(AppDep parent, Map<ArtifactKey, List<DependencyNode>> conditionalDeps) {
            // if the parent is an extension then add the deployment node as a dependency of the parent's deployment node
            // (that would happen when injecting conditional dependencies)
            // otherwise, the runtime module is going to be replaced with the deployment node
            final DependencyNode parentDeploymentNode = parent == null ? null
                    : (parent.ext == null ? null : parent.ext.deploymentNode);
            if (parentDeploymentNode == null) {
                runtimeNode.setData(QUARKUS_RUNTIME_ARTIFACT, runtimeNode.getArtifact());
                runtimeNode.setArtifact(deploymentNode.getArtifact());
                runtimeNode.setChildren(deploymentNode.getChildren());
                if (parent != null) {
                    dependencyMap.getOrCreate(parent.node.getArtifact()).putDependency(deploymentNode.getDependency());
                }
            } else {
                // Register as a conditional child of the parent deployment artifact key so that
                // DependencyTreeConflictResolver attaches it to the winning occurrence of that
                // deployment artifact (parentDeploymentNode itself may lose conflict resolution).
                conditionalDeps.computeIfAbsent(getKey(parentDeploymentNode.getArtifact()),
                        k -> new ArrayList<>(1)).add(deploymentNode);
                dependencyMap.getOrCreate(parentDeploymentNode.getDependency()).putDependency(deploymentNode.getDependency());
            }
        }

        void replaceRuntimeExtensionNodes(DependencyNode deploymentNode) {
            var deploymentVisitor = new OrderedDependencyVisitor(deploymentNode);
            // skip the root node
            deploymentVisitor.next();
            int nodesToReplace = extDeps == null ? 1 : extDeps.size() + 1;
            while (deploymentVisitor.hasNext() && nodesToReplace > 0) {
                var node = deploymentVisitor.next();
                if (hasWinner(node)) {
                    continue;
                }
                if (replaceRuntimeNode(deploymentVisitor)) {
                    --nodesToReplace;
                } else if (extDeps != null) {
                    for (int i = 0; i < extDeps.size(); ++i) {
                        if (extDeps.get(i).replaceRuntimeNode(deploymentVisitor)) {
                            --nodesToReplace;
                            break;
                        }
                    }
                }
            }
        }

        private boolean replaceRuntimeNode(OrderedDependencyVisitor depVisitor) {
            if (!presentInTargetGraph && isSameKey(runtimeNode.getArtifact(), depVisitor.getCurrent().getArtifact())) {
                // we are not comparing the version in the above condition because the runtime version
                // may appear to be different from the deployment one and that's ok
                // e.g. the version of the runtime artifact could be managed by a BOM
                // but overridden by the user in the project config. The way the deployment deps
                // are resolved here, the deployment version of the runtime artifact will be the one from the BOM.
                var inserted = new DefaultDependencyNode(runtimeNode);
                inserted.setChildren(runtimeNode.getChildren());
                depVisitor.replaceCurrent(inserted);
                presentInTargetGraph = true;
                return true;
            }
            return false;
        }
    }

    private class ConditionalDependency {

        final AppDep conditionalDep;
        private boolean activated;

        private ConditionalDependency(Artifact artifact, ExtensionInfo info, AppDep parent) {
            final DefaultDependencyNode rtNode = new DefaultDependencyNode(
                    new Dependency(artifact, JavaScopes.COMPILE));
            rtNode.setVersion(new BootstrapArtifactVersion(artifact.getVersion()));
            rtNode.setVersionConstraint(new BootstrapArtifactVersionConstraint(
                    new BootstrapArtifactVersion(artifact.getVersion())));
            rtNode.setRepositories(parent.ext.runtimeNode.getRepositories());
            // this constructor may be called from a dependency visiting task,
            // the index is assigned when the conditional dependency is activated
            conditionalDep = new AppDep(parent, rtNode, -1);
            conditionalDep.ext = info == null ? null : new ExtensionDependency(info, rtNode, parent.ext.exclusions);
        }

        void activate() {
            if (activated) {
                return;
            }
            activated = true;
            final AppDep parent = conditionalDep.parent;
            final DependencyNode originalNode = collectDependencies(getConditionalDepsSession(),
                    conditionalDep.node.getArtifact(),
                    parent.ext.exclusions,
                    parent.node.getRepositories());
            ensureScopeAndOptionality(originalNode, parent.ext.runtimeNode.getDependency().getScope(),
                    parent.ext.runtimeNode.getDependency().isOptional());

            final DefaultDependencyNode rtNode = (DefaultDependencyNode) conditionalDep.node;
            rtNode.setRepositories(originalNode.getRepositories());
            // conditional dependencies of this node, if any, are not added to its children here,
            // they are added to the winning node of this dependency during version conflict resolution
            rtNode.setChildren(originalNode.getChildren());
            if (conditionalDep.ext != null && conditionalDep.ext.extDeps == null) {
                conditionalDep.ext.extDeps = new ArrayList<>();
            }
            conditionalDep.index = appDepCount++;
            visitRuntimeDeps();
            conditionalDep.setFlags(
                    (byte) (COLLECT_DEPLOYMENT_INJECTION_POINTS | (collectReloadableModules ? COLLECT_RELOADABLE_MODULES : 0)));
            dependencyMap.getOrCreate(parent.node.getDependency()).putDependency(conditionalDep.node.getDependency());
        }

        /**
         * Visits the runtime dependencies of this conditional dependency, which were collected separately from the rest
         * of the dependency tree, without the dependencies already present in the application model,
         * see {@link #getConditionalDepsSession()}.
         */
        private void visitRuntimeDeps() {
            var taskRunner = getTaskRunner();
            conditionalDep.scheduleRuntimeVisit(taskRunner);
            conditionalDep.scheduleDependencyVisits(taskRunner, AppDep::scheduleRuntimeVisit);
            taskRunner.waitForCompletion();
        }

        /**
         * Checks whether the artifact of this conditional dependency is already present in the application,
         * e.g. it was activated as a conditional dependency of another extension or it is a regular dependency.
         *
         * @return true if the artifact of this conditional dependency is already present in the application
         */
        boolean isPresentInApplication() {
            return appBuilder.hasDependency(getKey(conditionalDep.node.getArtifact()));
        }

        /**
         * Records this conditional dependency as a direct dependency of the extension that declared it,
         * and, if it is an extension, its deployment artifact as a direct dependency of the deployment artifact
         * of the declaring extension, without activating it.
         * <p>
         * This is used instead of {@link #activate()} for conditional dependencies already present in the application.
         * Those keep their location in the dependency tree and the dependencies they were resolved with,
         * so they are neither collected nor added to the dependency tree again, which also makes sure the nodes
         * of their current location don't lose version conflict resolution to new ones.
         */
        void addAsDirectDependency() {
            final AppDep parent = conditionalDep.parent;
            final Dependency dep = conditionalDep.node.getDependency();
            dependencyMap.getOrCreate(parent.node.getDependency()).putDependency(dep);
            if (!runtimeModelOnly && conditionalDep.ext != null) {
                dependencyMap.getOrCreate(new Dependency(parent.ext.info.deploymentArtifact, JavaScopes.COMPILE))
                        .putDependency(new Dependency(conditionalDep.ext.info.deploymentArtifact, dep.getScope(),
                                dep.isOptional()));
            }
        }

        boolean isSatisfied() {
            var extInfo = conditionalDep.ext == null ? null : conditionalDep.ext.info;
            if (extInfo == null || extInfo.dependencyCondition == null) {
                return true;
            }
            for (ArtifactKey key : extInfo.dependencyCondition) {
                if (!isRuntimeArtifact(key)) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Makes sure the node's dependency scope and optionality (including its children) match the expected values.
     *
     * @param node dependency node
     * @param scope expected scope
     * @param optional expected optionality
     */
    private static void ensureScopeAndOptionality(DependencyNode node, String scope, boolean optional) {
        var dep = node.getDependency();
        if (optional == dep.isOptional() && scope.equals(dep.getScope())) {
            return;
        }
        var visitor = new OrderedDependencyVisitor(node);
        while (visitor.hasNext()) {
            dep = visitor.next().getDependency();
            if (optional != dep.isOptional()) {
                visitor.getCurrent().setOptional(optional);
            }
            if (!scope.equals(dep.getScope())) {
                visitor.getCurrent().setScope(scope);
            }
        }
    }

    private static boolean isSameKey(Artifact a1, Artifact a2) {
        return a2.getArtifactId().equals(a1.getArtifactId())
                && a2.getGroupId().equals(a1.getGroupId())
                && a2.getClassifier().equals(a1.getClassifier())
                && a2.getExtension().equals(a1.getExtension());
    }

    private class AppDepLogger {

        final List<Boolean> depth = new ArrayList<>();

        private AppDepLogger() {
        }

        void log(AppDep dep) {
            logInternal(dep);
            List<AppDep> children = getChildrenToLog(dep);
            if (!children.isEmpty()) {
                if (children.size() == 1) {
                    depth.add(false);
                    log(children.get(0));
                } else {
                    depth.add(true);
                    int childrenTotal = children.size();
                    int i = 0;
                    while (i < childrenTotal) {
                        log(children.get(i++));
                        if (i == childrenTotal - 1) {
                            depth.set(depth.size() - 1, false);
                        }
                    }
                }
                depth.remove(depth.size() - 1);
            }
        }

        private List<AppDep> getChildrenToLog(AppDep dep) {
            if (dep.resolvedDep.getDependencies().isEmpty() || dep.children.isEmpty()) {
                return List.of();
            }
            if (dep.children.size() == 1) {
                // some dependencies could be filtered out by applying user-configured exclusions
                if (dep.resolvedDep.getDependencies().contains(dep.children.get(0).resolvedDep.getArtifactCoords())) {
                    return dep.children;
                }
                return List.of();
            }
            final List<AppDep> children = new ArrayList<>(dep.children.size());
            for (var child : dep.children) {
                if (dep.resolvedDep.getDependencies().contains(child.resolvedDep.getArtifactCoords())) {
                    children.add(child);
                }
            }
            return children;
        }

        private void logInternal(AppDep dep) {
            var buf = new StringBuilder();
            if (!depth.isEmpty()) {
                for (int i = 0; i < depth.size() - 1; ++i) {
                    if (depth.get(i)) {
                        //buf.append("|  ");
                        buf.append('\u2502').append("  ");
                    } else {
                        buf.append("   ");
                    }
                }
                if (depth.get(depth.size() - 1)) {
                    //buf.append("|- ");
                    buf.append('\u251c').append('\u2500').append(' ');
                } else {
                    //buf.append("\\- ");
                    buf.append('\u2514').append('\u2500').append(' ');
                }
            }
            final ResolvedDependencyBuilder resolvedDep = dep.resolvedDep;
            buf.append(resolvedDep.toCompactCoords());
            if (!depth.isEmpty()) {
                appendFlags(buf, resolvedDep);
            }
            depLogging.getMessageConsumer().accept(buf.toString());

            if (depLogging.isGraph()) {
                var deps = resolvedDep.getDependencies();
                if (!deps.isEmpty() && deps.size() != dep.children.size()) {
                    final Map<ArtifactCoords, Object> versions = new HashMap<>(dep.children.size());
                    for (var c : dep.children) {
                        versions.put(getCoords(c.node.getArtifact()), null);
                    }
                    var list = new ArrayList<String>(deps.size() - dep.children.size());
                    for (var coords : deps) {
                        if (!versions.containsKey(coords)) {
                            var childDep = getResolvedDependency(coords.getKey());
                            var sb = new StringBuilder().append(childDep.toCompactCoords());
                            appendFlags(sb, childDep);
                            list.add(sb.append(" [+]").toString());
                        }
                    }
                    Collections.sort(list);
                    for (int j = 0; j < list.size(); ++j) {
                        buf = new StringBuilder();
                        if (!depth.isEmpty()) {
                            for (int i = 0; i < depth.size() - 1; ++i) {
                                if (depth.get(i)) {
                                    //buf.append("|  ");
                                    buf.append('\u2502').append("  ");
                                } else {
                                    buf.append("   ");
                                }
                            }
                            if (depth.get(depth.size() - 1)) {
                                //buf.append("|  ");
                                buf.append('\u2502').append("  ");
                            } else {
                                buf.append("   ");
                            }
                        }

                        if (j < list.size() - 1) {
                            //buf.append("|- ");
                            buf.append('\u251c').append('\u2500').append(' ');
                        } else if (dep.children.isEmpty()) {
                            //buf.append("\\- ");
                            buf.append('\u2514').append('\u2500').append(' ');
                        } else {
                            //buf.append("|- ");
                            buf.append('\u251c').append('\u2500').append(' ');
                        }
                        buf.append(list.get(j));
                        depLogging.getMessageConsumer().accept(buf.toString());
                    }
                }
            }
        }

        private void appendFlags(StringBuilder sb, ResolvedDependency d) {
            sb.append(" (").append(d.getScope());
            if (d.isFlagSet(DependencyFlags.OPTIONAL)) {
                sb.append(" optional");
            }
            if (depLogging.isVerbose()) {
                if (d.isFlagSet(DependencyFlags.RUNTIME_CP)) {
                    sb.append(", runtime classpath");
                } else {
                    sb.append(", build-time classpath");
                }
                if (d.isFlagSet(DependencyFlags.RUNTIME_EXTENSION_ARTIFACT)) {
                    sb.append(", extension");
                }
                if (d.isFlagSet(DependencyFlags.RELOADABLE)) {
                    sb.append(", reloadable");
                }
            }
            sb.append(')');
        }

        private ResolvedDependencyBuilder getResolvedDependency(ArtifactKey key) {
            var resolvedDep = appBuilder.getDependency(key);
            if (resolvedDep == null) {
                if (appBuilder.getApplicationArtifact().getKey().equals(key)) {
                    return appBuilder.getApplicationArtifact();
                }
                throw new IllegalArgumentException("Failed to locate " + key + " among application dependencies");
            }
            return resolvedDep;
        }
    }
}
