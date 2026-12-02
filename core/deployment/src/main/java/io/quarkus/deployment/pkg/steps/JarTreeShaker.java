package io.quarkus.deployment.pkg.steps;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.function.Supplier;

import org.jboss.logging.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;

import io.quarkus.deployment.pkg.TreeShakeConfig;
import io.quarkus.deployment.pkg.builditem.JarTreeShakeBuildItem;
import io.quarkus.deployment.pkg.builditem.JarTreeShakeDeclaredClassesBuildItem;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.paths.OpenPathTree;
import io.smallrye.classfile.Attributes;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.ClassModel;
import io.smallrye.classfile.attribute.InnerClassInfo;
import io.smallrye.classfile.attribute.InnerClassesAttribute;
import io.smallrye.classfile.constantpool.ClassEntry;

class JarTreeShaker {

    private static final String BOOTSTRAPS_INTERNAL_NAME = "io/quarkus/core/Bootstraps";

    private static final Logger log = Logger.getLogger(JarTreeShaker.class.getName());

    private static final String SERVICE_LOADER_INTERNAL = "java/util/ServiceLoader";
    private static final String SISU_NAMED_RESOURCE = "META-INF/sisu/javax.inject.Named";

    /**
     * Prefixes (other than {@code java/}) of packages exported by JDK modules.
     * Some of them are also used by non-JDK libraries (e.g. {@code javax/inject/}, {@code com/sun/mail/}),
     * which is fine since packages that don't belong to a JDK module are ignored by module tree shaking.
     */
    private static final String[] JDK_PACKAGE_PREFIXES = {
            "javax/", "jdk/", "com/sun/", "sun/misc/", "sun/reflect/",
            "org/w3c/dom/", "org/xml/sax/", "org/ietf/jgss/", "netscape/javascript/"
    };

    /**
     * Suffixes for JBoss Logging companion classes that are loaded reflectively
     * via name concatenation in {@code Logger.getMessageLogger()}.
     */
    private static final String[] JBOSS_LOGGING_SUFFIXES = { "_$logger", "_$bundle", "_impl" };

    private final JarTreeShakeInput input;

    /**
     * Reverse call graph built during BFS: maps each callee method to the set of methods
     * that call it. Used by {@link ClassLoadingChainAnalyzer} to discover classes that
     * dynamically load other classes at runtime.
     *
     * <p>
     * <b>Seeds</b> are JDK methods that load classes by name:
     * {@code ClassLoader.loadClass()}, {@code Class.forName()}, and
     * {@code MethodHandles.Lookup.findClass()}. The analyzer propagates backwards
     * from these seeds through the caller index to find every application method
     * that transitively invokes dynamic class loading.
     *
     * <p>
     * <b>Entry points</b> are {@code <init>} or {@code <clinit>} methods found
     * along these call chains — classes whose construction or static initialization
     * ultimately triggers the dynamic loading. These entry points are then executed
     * in an isolated classloader to capture which classes are actually loaded at runtime.
     */
    private final Map<MethodKey, Set<MethodKey>> callerIndex = new HashMap<>();

    private final Set<String> referencedJdkPackages = new HashSet<>();

    /**
     * Classes that must be loadable but whose code isn't traced, such as the declared classes {@code native-image}
     * loads to resolve {@code innerClass} substitution targets. Kept together with their superclasses and interfaces.
     */
    private final Set<String> loadable = new HashSet<>();
    /** Member classes declared by the classes reached by the BFS */
    private final Set<String> memberClasses = new HashSet<>();

    JarTreeShaker(JarTreeShakeInput input) {
        this.input = input;
    }

    /**
     * Runs the tree-shake analysis: traces reachable classes from roots via BFS,
     * evaluates conditional roots to a fixed point, computes removal stats,
     * and returns a {@link JarTreeShakeBuildItem} with the reachable set and per-dependency removals.
     */
    JarTreeShakeBuildItem run() {
        final long startTime = System.currentTimeMillis();
        final boolean debug = log.isDebugEnabled();

        // Trace all reachable classes using bytecode analysis for full method-body coverage
        Set<String> visited = new HashSet<>();
        Set<String> reachable = traceReachableClasses(input.roots, visited);
        for (String holder : input.declaredClassesHolders) {
            keepDeclaredClassesLoadable(holder, reachable);
        }
        if (debug) {
            log.debugf("BFS reachability: %d classes reached from %d roots, %d caller index entries",
                    reachable.size(), input.roots.size(), callerIndex.size());
        }

        // Analyze class-loading chains (fixed-point loop) — skip if no seed methods
        // (ClassLoader.loadClass, Class.forName, etc.) were called by any reachable code
        if (hasCallerIndexSeedEntries()) {
            reachable = analyzeClassLoadingChains(reachable);
        } else {
            if (debug) {
                log.debug("Class-loading chain analysis skipped: no seed method calls found");
            }
            callerIndex.clear();
        }

        // Classes reached so far have had their JDK references collected by the BFS.
        // Remember them, so the JDK references of classes added below can be collected too.
        final Set<String> bfsScanned = input.excludedArtifacts.isEmpty() && input.higherVersionBytecode.isEmpty()
                && loadable.isEmpty() ? null : new HashSet<>(reachable);

        // Mark all classes from excluded artifacts as reachable (after analysis,
        // so they don't act as roots for transitive tracing). This preserves
        // JARs that perform self-integrity checks (e.g. BouncyCastle FIPS).
        if (!input.excludedArtifacts.isEmpty()) {
            for (var entry : input.classToDep.entrySet()) {
                if (input.excludedArtifacts.contains(entry.getValue())) {
                    reachable.add(entry.getKey());
                }
            }
        }

        // Trace references from higher-version multi-release bytecode of reachable classes.
        // These variants may reference classes not present in the analyzed version
        // (e.g. BouncyCastle's version-25 SSLSessionUtil references ImportSSLSession_25).
        if (!input.higherVersionBytecode.isEmpty()) {
            traceHigherVersionReferences(reachable);
        }

        reachable.addAll(loadable);

        if (bfsScanned != null) {
            collectJdkPackagesOfUnscanned(reachable, bfsScanned);
        }

        if (debug && !input.declaredRoots.isEmpty()) {
            log.debugf("Roots declared by metadata bundled in %d unreachable dependencies were not applied: %s",
                    input.declaredRoots.size(), input.declaredRoots.keySet());
        }

        // Compute removal stats before releasing analysis data
        int totalDepClasses = input.depBytecode.size();
        int removedClassCount = 0;
        long removedBytes = 0;
        final Map<ArtifactKey, List<String>> removedClassesPerDep = new HashMap<>();
        for (var entry : input.depBytecode.entrySet()) {
            if (!reachable.contains(entry.getKey())) {
                removedClassCount++;
                removedBytes += bytecodeSize(entry.getValue());
                ArtifactKey dep = input.classToDep.get(entry.getKey());
                if (dep != null) {
                    removedClassesPerDep.computeIfAbsent(dep, k -> new ArrayList<>())
                            .add(entry.getKey().replace('.', '/') + ".class");
                }
            }
        }
        // Sort each list for stable pedigree output
        for (List<String> list : removedClassesPerDep.values()) {
            Collections.sort(list);
        }

        // Release all analysis data structures
        input.releaseAnalysisData();

        // Report
        long elapsedMs = System.currentTimeMillis() - startTime;
        log.infof("Tree-shaking removed %d unreachable classes from %d dependencies,"
                + " saving %s (%.1f%%) of bytecode in %dms",
                removedClassCount,
                removedClassesPerDep.size(),
                formatSize(removedBytes),
                totalDepClasses > 0 ? (removedClassCount * 100.0 / totalDepClasses) : 0.0,
                elapsedMs);

        if (log.isDebugEnabled()) {
            int reachableClasses = totalDepClasses - removedClassCount;
            log.debug("============================================================");
            log.debug("  Dependency Classes Usage Analysis");
            log.debug("============================================================");
            log.debugf("  Total classes    : %d", totalDepClasses);
            log.debugf("  Reachable classes: %d", reachableClasses);
            log.debug("------------------------------------------------------------");
            log.debug("  DEPENDENCIES WITH REMOVED CLASSES:");
            removedClassesPerDep.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey(Comparator.comparing(ArtifactKey::toGacString)))
                    .forEach(e -> log.debugf("    - %s  (%d classes removed)",
                            e.getKey().toGacString(), e.getValue().size()));
            log.debug("------------------------------------------------------------");
            log.debugf("  Done in %dms", System.currentTimeMillis() - startTime);
            log.debug("============================================================");
        }

        return new JarTreeShakeBuildItem(input.treeShakeMode == TreeShakeConfig.TreeShakeMode.CLASSES, reachable,
                removedClassesPerDep, referencedJdkPackages);
    }

    /**
     * Returns {@code true} if the caller index contains at least one entry for a
     * class-loading seed method. When no seeds are present, the entire
     * {@link ClassLoadingChainAnalyzer} phase produces no results and can be skipped.
     */
    private boolean hasCallerIndexSeedEntries() {
        for (MethodKey seed : MethodKey.SEED_METHOD_KEYS) {
            if (callerIndex.containsKey(seed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Runs class-loading chain analysis in a fixed-point loop, discovering classes
     * that are loaded dynamically via ClassLoader.loadClass() or Class.forName()
     * during static initialization or construction of reachable classes.
     */
    private Set<String> analyzeClassLoadingChains(Set<String> reachable) {
        final boolean debug = log.isDebugEnabled();

        // Build the transformed bytecode map once (optimization B)
        Map<String, Supplier<byte[]>> transformedBytecode = new HashMap<>();
        for (String name : input.transformedClassNames) {
            Supplier<byte[]> supplier = input.depBytecode.get(name);
            if (supplier != null) {
                transformedBytecode.put(name, supplier);
            }
        }

        ClassLoadingChainAnalyzer analyzer = new ClassLoadingChainAnalyzer(callerIndex, input.classToDep.keySet());
        Set<String> allPhase3Discovered = new HashSet<>();
        int iteration = 0;

        try (var env = ForkedJvmEnvironment.create(
                input.generatedBytecode, transformedBytecode,
                input.depJarPaths, input.appPaths)) {

            while (true) {
                iteration++;
                Set<String> newEntryPoints = analyzer.findEntryPoints();
                if (newEntryPoints.isEmpty()) {
                    if (debug) {
                        log.debugf("Class-loading chain iteration %d: no new entry points, stopping", iteration);
                    }
                    break;
                }

                // Skip fork if all new entry points were already discovered by prior forks —
                // their transitive class loads were already captured
                if (allPhase3Discovered.containsAll(newEntryPoints)) {
                    if (debug) {
                        log.debugf("Class-loading chain iteration %d: %d entry points already covered, stopping",
                                iteration, newEntryPoints.size());
                    }
                    break;
                }

                // Phase 3: execute only new entry points in a forked JVM
                Set<String> discovered = env.executeEntryPoints(newEntryPoints, input.allKnownClasses);

                allPhase3Discovered.addAll(discovered);

                // Filter to non-reachable classes
                discovered.removeAll(reachable);
                if (debug) {
                    log.debugf("Class-loading chain iteration %d: %d entry points, forked JVM discovered %d classes"
                            + " (%d new)",
                            iteration, newEntryPoints.size(), allPhase3Discovered.size(),
                            discovered.size());
                }
                if (discovered.isEmpty()) {
                    break;
                }
                traceReachableClasses(discovered, reachable);
            }
        } catch (IOException | InterruptedException e) {
            log.warnf(e, "Failed to run class-loading chain analysis in forked JVM, skipping Phase 3");
        }
        if (debug) {
            log.debugf("Class-loading chain analysis completed: %d iterations, %d total discovered classes",
                    iteration, allPhase3Discovered.size());
        }
        analyzer.release();
        callerIndex.clear();
        return reachable;
    }

    // ---- Reachability tracing ----

    /**
     * BFS traversal from {@code startingRoots}, following bytecode references, service provider
     * relationships, and string-constant class names. Populates and returns the {@code visited} set.
     * Can be called multiple times with the same {@code visited} set to resume from new roots.
     * Also builds the {@link #callerIndex} as a side effect during bytecode scanning.
     */
    private Set<String> traceReachableClasses(Set<String> startingRoots, Set<String> visited) {
        final Queue<String> queue = new ArrayDeque<>();
        for (String root : startingRoots) {
            if (visited.add(root)) {
                queue.add(root);
            }
        }
        boolean sisuActivated = false;
        final Map<ArtifactKey, Integer> depDeserializationFlags = new HashMap<>();
        final BfsScanResult scan = new BfsScanResult();

        while (!queue.isEmpty()) {
            String name = queue.poll();

            enqueueConditionalRoots(name, visited, queue);
            enqueueDeclaredRoots(name, visited, queue);
            keepConditionalDeclaredClassesLoadable(name, visited);
            enqueueJBossLoggingCompanions(name, visited, queue);
            enqueueServiceProviders(name, visited, queue);

            byte[] bytecode = input.readBytecode(name);
            if (bytecode == null) {
                continue; // JDK class or not available
            }

            // Single-pass ASM scan: extracts all class references, string class refs,
            // ServiceLoader calls, sisu detection, and resource/OIS detection in one pass
            scan.clear();
            scanBytecode(name, bytecode, sisuActivated, scan);

            // Aggregate JDK package references for module tree shaking
            referencedJdkPackages.addAll(scan.jdkPackages);

            // Enqueue discovered class references — only those we have bytecode for.
            // Skips JDK/platform classes that we'll never find, avoiding thousands of
            // no-op queue iterations and wasted lookups.
            for (String ref : scan.refs) {
                if (ref != null && input.hasBytecode(ref) && visited.add(ref)) {
                    queue.add(ref);
                }
            }

            // These classes only have to be loadable, their code isn't traced, so they aren't enqueued
            memberClasses.addAll(scan.memberClasses);

            // Process ServiceLoader calls
            if (!scan.serviceLoaderServices.isEmpty()) {
                input.serviceLoaderCalls.put(name, scan.serviceLoaderServices);
                for (String serviceInterface : scan.serviceLoaderServices) {
                    Set<String> providers = input.serviceProviders.get(serviceInterface);
                    if (providers != null) {
                        for (String provider : providers) {
                            if (visited.add(provider)) {
                                queue.add(provider);
                            }
                        }
                    }
                }
            }

            // Process sisu detection
            if (!sisuActivated && scan.sisuDetected) {
                sisuActivated = true;
                enqueueNotVisited(input.sisuNamedClasses, visited, queue);
            }

            // Process deserialization detection
            ArtifactKey depKey = input.classToDep.get(name);
            if (depKey != null) {
                int flags = depDeserializationFlags.getOrDefault(depKey, 0);
                if ((flags & FLAG_SCANNED) == 0) {
                    flags |= scan.deserializationFlags;
                    depDeserializationFlags.put(depKey, flags);
                    if ((flags & FLAG_RESOURCE_DESERIALIZATION) == FLAG_RESOURCE_DESERIALIZATION) {
                        depDeserializationFlags.put(depKey, flags | FLAG_SCANNED);
                        OpenPathTree openTree = input.openTrees.get(depKey);
                        if (openTree != null) {
                            Set<String> classNames = extractClassNamesFromSerializedResources(openTree);
                            if (!classNames.isEmpty()) {
                                log.debugf("ObjectInputStream + resource access detected in %s, "
                                        + "found %d serialized classes in %s",
                                        name, classNames.size(), depKey);
                                for (String className : classNames) {
                                    if (visited.add(className)) {
                                        queue.add(className);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Classes that only have to be loadable are handled once the queue is drained, so that the classes
        // reached by this pass are known. Every pass handles the ones its own scans discovered.
        for (String member : memberClasses) {
            keepLoadable(member, visited);
        }
        memberClasses.clear();
        return visited;
    }

    /**
     * Enqueues the conditional roots (from
     * {@link io.quarkus.deployment.builditem.nativeimage.ReflectiveClassConditionBuildItem}
     * and {@link io.quarkus.deployment.pkg.builditem.JarTreeShakeConditionalRootClassBuildItem}) whose condition
     * is the given, just reached, class. Each condition is consumed once.
     */
    private void enqueueConditionalRoots(String name, Set<String> visited, Queue<String> queue) {
        if (input.conditionalRoots.isEmpty()) {
            return;
        }
        final Set<String> conditional = input.conditionalRoots.remove(name);
        if (conditional != null) {
            enqueueNotVisited(conditional, visited, queue);
        }
    }

    /**
     * Enqueues the roots declared by metadata bundled in the dependency the given class belongs to,
     * such as the classes listed in its {@code META-INF/native-image} reflection and JNI configuration.
     * Reaching any class of a dependency means its code may run, so the dynamic access its metadata describes
     * may happen too. The roots of a dependency are enqueued once, by the first of its classes reached.
     *
     * @param name dot-separated name of the class just reached
     * @param visited classes already visited, which aren't enqueued again
     * @param queue the BFS queue receiving the roots that haven't been visited yet
     */
    private void enqueueDeclaredRoots(String name, Set<String> visited, Queue<String> queue) {
        final Set<String> declaredRoots = releaseDeclaredRoots(name);
        if (declaredRoots != null) {
            enqueueNotVisited(declaredRoots, visited, queue);
        }
    }

    /**
     * Removes the roots declared by metadata bundled in the dependency the given class belongs to
     * from {@link JarTreeShakeInput#declaredRoots}, so they are released only once.
     *
     * @param name dot-separated name of a reachable class
     * @return the roots declared by the dependency of the class, or {@code null} if the class doesn't belong to a
     *         dependency or the roots of its dependency were already released or never existed
     */
    private Set<String> releaseDeclaredRoots(String name) {
        if (input.declaredRoots.isEmpty()) {
            return null;
        }
        final ArtifactKey dep = input.classToDep.get(name);
        return dep == null ? null : input.declaredRoots.remove(dep);
    }

    /**
     * Collects JDK package references from the bytecode of reachable classes that were not
     * scanned by the BFS (classes of excluded artifacts and classes discovered only from
     * multi-release bytecode), so module tree shaking keeps the JDK modules they need.
     */
    private void collectJdkPackagesOfUnscanned(Set<String> reachable, Set<String> bfsScanned) {
        for (String name : reachable) {
            if (!bfsScanned.contains(name)) {
                byte[] bytecode = input.readBytecode(name);
                if (bytecode != null) {
                    extractReferencesFromBytecode(bytecode);
                }
            }
        }
    }

    /**
     * For each reachable class that has multi-release bytecode targeting newer Java versions,
     * extracts class references from that bytecode and marks them reachable. This ensures
     * classes referenced only by higher-version variants are preserved (e.g. BouncyCastle's
     * version-25 SSLSessionUtil references ImportSSLSession_25 which doesn't exist in
     * the analyzed version-9 bytecode). Iterates to a fixed point.
     */
    private void traceHigherVersionReferences(Set<String> reachable) {
        // Process reachable entries, removing them as we go to avoid re-scanning.
        // When new classes become reachable, they may have higher-version entries
        // that need processing too, so we loop until no new classes are discovered.
        int preSize = reachable.size();
        boolean changed = true;
        int iteration = 0;
        while (changed) {
            changed = false;
            iteration++;
            var it = input.higherVersionBytecode.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                if (!reachable.contains(entry.getKey())) {
                    continue;
                }
                it.remove();
                for (Supplier<byte[]> supplier : entry.getValue()) {
                    Set<String> refs = extractReferencesFromBytecode(supplier.get());
                    for (String ref : refs) {
                        if (ref != null && input.allKnownClasses.contains(ref) && reachable.add(ref)) {
                            changed = true;
                            final Set<String> conditional = input.conditionalRoots.remove(ref);
                            if (conditional != null) {
                                traceReachableClasses(conditional, reachable);
                            }
                            final Set<String> declaredRoots = releaseDeclaredRoots(ref);
                            if (declaredRoots != null) {
                                traceReachableClasses(declaredRoots, reachable);
                            }
                            keepConditionalDeclaredClassesLoadable(ref, reachable);
                        }
                    }
                }
            }
        }
        if (log.isDebugEnabled() && reachable.size() > preSize) {
            log.debugf("Multi-release bytecode: %d new classes discovered in %d iterations",
                    reachable.size() - preSize, iteration);
        }
    }

    /**
     * JBoss Logging companion classes (_$logger, _$bundle, _impl) are loaded reflectively
     * via name concatenation in Logger.getMessageLogger().
     */
    private void enqueueJBossLoggingCompanions(String name, Set<String> visited, Queue<String> queue) {
        for (String suffix : JBOSS_LOGGING_SUFFIXES) {
            String companion = name + suffix;
            if (input.depBytecode.containsKey(companion) && visited.add(companion)) {
                queue.add(companion);
            }
        }
    }

    /**
     * If this class is a service interface, queue all its providers.
     * This handles indirect ServiceLoader.load() calls through helper methods
     * (e.g. jakarta.ws.rs FactoryFinder) that the direct call tracing can't detect.
     */
    private void enqueueServiceProviders(String name, Set<String> visited, Queue<String> queue) {
        Set<String> providers = input.serviceProviders.get(name);
        if (providers != null) {
            for (String provider : providers) {
                if (visited.add(provider)) {
                    queue.add(provider);
                }
            }
        }
    }

    /**
     * Result of the single-pass BFS bytecode scan. Captures all information
     * previously extracted by separate ASM passes.
     */
    private static class BfsScanResult {
        /** All class references discovered from bytecode (superclass, interfaces, fields, methods, annotations, etc.) */
        final Set<String> refs = new HashSet<>();
        /** Names of packages possibly provided by the JDK referenced from scanned bytecode */
        final Set<String> jdkPackages = new HashSet<>();
        /** Service interfaces loaded via {@code ServiceLoader.load(SomeClass.class)} patterns */
        final Set<String> serviceLoaderServices = new HashSet<>();
        /** Member classes declared by the scanned class, which have to be loadable but aren't traced */
        final Set<String> memberClasses = new HashSet<>();
        /** Whether both sisu named resource string and getResources() call were detected */
        boolean sisuDetected;
        /** Flags for resource access and ObjectInputStream usage detection */
        int deserializationFlags;

        /** Resets all fields for reuse with the next class, avoiding per-class allocation. */
        void clear() {
            refs.clear();
            jdkPackages.clear();
            serviceLoaderServices.clear();
            memberClasses.clear();
            sisuDetected = false;
            deserializationFlags = 0;
        }
    }

    /**
     * Single-pass ASM scan that combines reference extraction, string class matching,
     * ServiceLoader detection, sisu detection, resource/ObjectInputStream detection,
     * and caller-index building for {@link ClassLoadingChainAnalyzer}.
     */
    private void scanBytecode(String className, byte[] bytecode,
            boolean sisuAlreadyActivated, BfsScanResult result) {
        String internalOwner = className.replace('.', '/');
        ClassReader reader = new ClassReader(bytecode);
        reader.accept(new RefCollectingClassVisitor(result.refs, result.jdkPackages) {

            // Sisu detection state (class-level, across methods)
            boolean hasSisuString;
            boolean hasGetResources;

            @Override
            void addMemberClassRef(String internalName) {
                result.memberClasses.add(internalName.replace('/', '.'));
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                visitMethodSignature(descriptor, signature, exceptions);
                // Capture the enclosing method's name/descriptor before they are
                // shadowed by the inner visitor's visitMethodInsn parameters
                final String mName = name;
                final String mDesc = descriptor;
                return new RefCollectingMethodVisitor(refs, jdkPkgs) {
                    // Lazily constructed MethodKey for this method, built only
                    // when a caller index entry is actually recorded
                    private MethodKey callerKeyObj;

                    private MethodKey callerKey() {
                        MethodKey k = callerKeyObj;
                        if (k == null) {
                            k = callerKeyObj = new MethodKey(
                                    internalOwner, mName, mDesc);
                        }
                        return k;
                    }

                    // State for ServiceLoader.load(SomeClass.class) tracking
                    private org.objectweb.asm.Type lastClassConstant;

                    @Override
                    public void visitTypeInsn(int opcode, String type) {
                        super.visitTypeInsn(opcode, type);
                        lastClassConstant = null;
                        // Resource/OIS detection: NEW java/io/ObjectInputStream
                        if ("java/io/ObjectInputStream".equals(type)) {
                            result.deserializationFlags |= FLAG_OBJECT_INPUT_STREAM;
                        }
                    }

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                        super.visitFieldInsn(opcode, owner, name, descriptor);
                        lastClassConstant = null;
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name,
                            String descriptor, boolean isInterface) {
                        // ServiceLoader.load(SomeClass.class)
                        if (SERVICE_LOADER_INTERNAL.equals(owner) && "load".equals(name)
                                && lastClassConstant != null) {
                            result.serviceLoaderServices
                                    .add(toClassName(lastClassConstant.getInternalName()));
                        }

                        // Resource/OIS detection
                        if ("getResourceAsStream".equals(name) || "getResource".equals(name)) {
                            result.deserializationFlags |= FLAG_RESOURCE_ACCESS;
                        }
                        if ("java/io/ObjectInputStream".equals(owner)) {
                            result.deserializationFlags |= FLAG_OBJECT_INPUT_STREAM;
                        }

                        // Sisu detection
                        if (!sisuAlreadyActivated
                                && ("getResources".equals(name) || "getResource".equals(name))) {
                            hasGetResources = true;
                        }

                        // Caller index for class-loading chain analysis.
                        // Pre-filter on owner prefix to avoid MethodKey construction
                        // for the ~90% of calls targeting JDK/infra classes.
                        if (!MethodKey.isJdkOrInfraClass(owner)) {
                            var calleeKey = new MethodKey(
                                    owner, name, descriptor);
                            callerIndex.computeIfAbsent(calleeKey, k -> new HashSet<>())
                                    .add(callerKey());
                        } else if (MethodKey.isSeedMethodOwner(owner)) {
                            var calleeKey = new MethodKey(
                                    owner, name, descriptor);
                            if (MethodKey.SEED_METHOD_KEYS.contains(calleeKey)) {
                                callerIndex.computeIfAbsent(calleeKey, k -> new HashSet<>())
                                        .add(callerKey());
                            }
                        }

                        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                        lastClassConstant = null;
                    }

                    @Override
                    public void visitLdcInsn(Object value) {
                        super.visitLdcInsn(value);
                        if (value instanceof String str) {
                            // String class references (for non-generated classes)
                            if (!input.generatedBytecode.containsKey(className)) {
                                matchClassNames(str, input.allKnownClasses, refs);
                            }
                            // Sisu detection
                            if (!sisuAlreadyActivated && SISU_NAMED_RESOURCE.equals(str)) {
                                hasSisuString = true;
                            }
                        }
                        if (value instanceof org.objectweb.asm.Type type) {
                            if (type.getSort() == org.objectweb.asm.Type.OBJECT) {
                                lastClassConstant = type;
                            } else {
                                lastClassConstant = null;
                            }
                        } else {
                            lastClassConstant = null;
                        }
                    }

                    @Override
                    public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                        super.visitTryCatchBlock(start, end, handler, type);
                        lastClassConstant = null;
                    }

                    @Override
                    public void visitInsn(int opcode) {
                        super.visitInsn(opcode);
                        lastClassConstant = null;
                    }

                    @Override
                    public void visitIntInsn(int opcode, int operand) {
                        super.visitIntInsn(opcode, operand);
                        lastClassConstant = null;
                    }

                    @Override
                    public void visitJumpInsn(int opcode, Label label) {
                        super.visitJumpInsn(opcode, label);
                        lastClassConstant = null;
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String iname, String idescriptor,
                            Handle bootstrapMethodHandle, Object... bootstrapMethodArguments) {
                        super.visitInvokeDynamicInsn(iname, idescriptor, bootstrapMethodHandle,
                                bootstrapMethodArguments);
                        lastClassConstant = null;
                    }

                    @Override
                    public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
                        super.visitMultiANewArrayInsn(descriptor, numDimensions);
                        lastClassConstant = null;
                    }

                    @Override
                    public org.objectweb.asm.AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                        lastClassConstant = null;
                        return super.visitAnnotation(descriptor, visible);
                    }

                    @Override
                    public org.objectweb.asm.AnnotationVisitor visitParameterAnnotation(int parameter,
                            String descriptor, boolean visible) {
                        lastClassConstant = null;
                        return super.visitParameterAnnotation(parameter, descriptor, visible);
                    }
                };
            }

            @Override
            public void visitEnd() {
                // Sisu: both conditions must be true within the same class
                if (!sisuAlreadyActivated && hasSisuString && hasGetResources) {
                    result.sisuDetected = true;
                }
            }
        }, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
    }

    /**
     * Makes loadable the declared classes that are required once the given, just reached, class is reachable.
     */
    private void keepConditionalDeclaredClassesLoadable(String name, Set<String> visited) {
        if (input.conditionalDeclaredClasses.isEmpty()) {
            return;
        }
        final Set<String> holders = input.conditionalDeclaredClasses.remove(name);
        if (holders != null) {
            for (String holder : holders) {
                keepDeclaredClassesLoadable(holder, visited);
            }
        }
    }

    /**
     * Makes a class and its declared (member) classes, as returned by {@link Class#getDeclaredClasses()}, loadable.
     * Required by {@link JarTreeShakeDeclaredClassesBuildItem} for a holder that isn't reachable on its own;
     * a reachable class keeps its member classes anyway.
     */
    private void keepDeclaredClassesLoadable(String holder, Set<String> visited) {
        final ClassModel classModel = parseAnalyzedClass(holder);
        if (classModel == null) {
            return;
        }
        keepLoadable(holder, classModel, visited);
        keepMemberClassesLoadable(classModel, visited);
    }

    /**
     * Makes the member classes declared by the given class loadable, whatever their access. Do not filter them
     * on {@code ACC_PUBLIC} for {@link Class#getClasses()}: it returns only the public ones, but it loads all of
     * them to compute that, so filtering removes member classes it still needs.
     */
    private void keepMemberClassesLoadable(ClassModel classModel, Set<String> visited) {
        final Optional<InnerClassesAttribute> innerClasses = classModel.findAttribute(Attributes.innerClasses());
        if (innerClasses.isEmpty()) {
            return;
        }
        final String holderInternalName = classModel.thisClass().asInternalName();
        for (InnerClassInfo info : innerClasses.get().classes()) {
            final Optional<ClassEntry> outerClass = info.outerClass();
            if (outerClass.isPresent() && outerClass.get().name().equalsString(holderInternalName)) {
                keepLoadable(info.innerClass().asInternalName().replace('/', '.'), visited);
            }
        }
    }

    /**
     * Makes a class loadable: keeps it with its superclasses and interfaces, without tracing its code.
     */
    private void keepLoadable(String name, Set<String> visited) {
        if (visited.contains(name) || loadable.contains(name)) {
            return;
        }
        final ClassModel classModel = parseAnalyzedClass(name);
        if (classModel != null) {
            keepLoadable(name, classModel, visited);
        }
    }

    private void keepLoadable(String name, ClassModel classModel, Set<String> visited) {
        // classes reached by the BFS have their superclasses and interfaces traced already
        if (visited.contains(name) || !loadable.add(name)) {
            return;
        }
        // a loadable class keeps its own member classes too, so nested levels reach a fixed point
        keepMemberClassesLoadable(classModel, visited);
        final Optional<ClassEntry> superclass = classModel.superclass();
        if (superclass.isPresent()) {
            keepLoadable(superclass.get().asInternalName().replace('/', '.'), visited);
        }
        for (ClassEntry itf : classModel.interfaces()) {
            keepLoadable(itf.asInternalName().replace('/', '.'), visited);
        }
    }

    /**
     * Parses the bytecode of an analyzed (dependency, application or generated) class.
     *
     * @return the class model or {@code null} if the class isn't analyzed (e.g. a JDK class) or can't be parsed
     */
    private ClassModel parseAnalyzedClass(String name) {
        final byte[] bytecode = input.readBytecode(name);
        if (bytecode == null) {
            return null;
        }
        try {
            return ClassFile.of().parse(bytecode);
        } catch (IllegalArgumentException e) {
            log.debugf(e, "Failed to parse class %s", name);
            return null;
        }
    }

    /**
     * Adds all classes from the given set to the BFS queue, skipping those already visited.
     */
    private static void enqueueNotVisited(Set<String> classes, Set<String> visited, Queue<String> queue) {
        for (String cls : classes) {
            if (visited.add(cls)) {
                queue.add(cls);
            }
        }
    }

    /*
     * Bit flags used as a heuristic to detect dependencies that may deserialize objects from
     * bundled resources. When a dependency's classes both access resources
     * ({@link #FLAG_RESOURCE_ACCESS}) and use {@code ObjectInputStream}
     * ({@link #FLAG_OBJECT_INPUT_STREAM}), it is assumed the dependency may deserialize
     * objects from bundled resources. In that case, serialized resource files are scanned
     * for class names to add as reachability roots. {@link #FLAG_SCANNED} prevents
     * redundant rescanning.
     */
    /** Dependency class calls {@code getResource()} or {@code getResourceAsStream()}. */
    private static final int FLAG_RESOURCE_ACCESS = 1;
    /** Dependency class instantiates or invokes methods on {@code java.io.ObjectInputStream}. */
    private static final int FLAG_OBJECT_INPUT_STREAM = 2;
    /** Both resource access and ObjectInputStream usage detected — triggers serialized resource scanning. */
    private static final int FLAG_RESOURCE_DESERIALIZATION = FLAG_RESOURCE_ACCESS | FLAG_OBJECT_INPUT_STREAM;
    /** Dependency's serialized resources have already been scanned — skip on subsequent classes. */
    private static final int FLAG_SCANNED = 4;

    /**
     * Scans non-class resources in the given dependency for Java serialization streams
     * (magic bytes {@code 0xACED0005}) and extracts class names from class descriptors.
     */
    private static Set<String> extractClassNamesFromSerializedResources(OpenPathTree openTree) {
        Set<String> classNames = new HashSet<>();
        openTree.walk(visit -> {
            String entry = visit.getResourceName();
            if (entry.endsWith(".class") || entry.endsWith("/") || entry.startsWith("META-INF/")) {
                return;
            }
            try (InputStream is = Files.newInputStream(visit.getPath())) {
                byte[] header = new byte[4];
                if (is.read(header) == 4
                        && header[0] == (byte) 0xAC && header[1] == (byte) 0xED
                        && header[2] == (byte) 0x00 && header[3] == (byte) 0x05) {
                    byte[] rest = is.readAllBytes();
                    extractClassDescriptorNames(rest, classNames);
                }
            } catch (IOException e) {
                // ignore unreadable resources
            }
        });
        return classNames;
    }

    /**
     * Parses Java serialization stream data for TC_CLASSDESC markers ({@code 0x72})
     * and extracts the class names from the UTF-encoded class descriptor strings.
     */
    private static void extractClassDescriptorNames(byte[] data, Set<String> classNames) {
        for (int i = 0; i < data.length - 2; i++) {
            if (data[i] == (byte) 0x72) {
                int len = ((data[i + 1] & 0xFF) << 8) | (data[i + 2] & 0xFF);
                if (len > 0 && len < 500 && i + 3 + len <= data.length) {
                    String name = new String(data, i + 3, len, StandardCharsets.UTF_8);
                    if (isValidClassName(name)) {
                        classNames.add(name);
                    }
                    i += 2 + len; // skip past the class name
                }
            }
        }
    }

    /**
     * Validates that a string looks like a fully-qualified Java class name
     * (contains at least one dot, starts with a valid identifier character,
     * and contains only valid identifier characters, dots, and dollar signs).
     */
    private static boolean isValidClassName(String name) {
        if (name.isEmpty() || name.length() > 300) {
            return false;
        }
        if (!Character.isJavaIdentifierStart(name.charAt(0))) {
            return false;
        }
        boolean hasDot = false;
        for (int i = 1; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '.') {
                hasDot = true;
            } else if (!Character.isJavaIdentifierPart(c)) {
                return false;
            }
        }
        return hasDot;
    }

    // ---- Bytecode analysis ----

    /**
     * Extracts all class references from bytecode using ASM: superclass, interfaces,
     * field/method descriptors, generic signatures, annotations, method body instructions
     * (type insns, field/method owners, LDC constants, invokedynamic call site types, handles and bootstrap arguments),
     * and {@code Class.forName()}/{@code ClassLoader.loadClass()} calls with string constants.
     */
    private Set<String> extractReferencesFromBytecode(byte[] bytecode) {
        return extractReferencesFromBytecode(bytecode, referencedJdkPackages);
    }

    /**
     * Extracts the class references of the given bytecode.
     *
     * @param jdkPkgs the set that collects the referenced JDK packages, or {@code null} to not collect them
     */
    static Set<String> extractReferencesFromBytecode(byte[] bytecode, Set<String> jdkPkgs) {
        final Set<String> refs = new HashSet<>();
        ClassReader reader = new ClassReader(bytecode);
        reader.accept(new RefCollectingClassVisitor(refs, jdkPkgs),
                ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        return refs;
    }

    /**
     * Extracts LDC string constants from bytecode that match known class names.
     * This catches class names passed as string arguments to methods that eventually
     * call Class.forName() at runtime (e.g. Quarkus recorder generated code).
     * Also handles delimited class name lists (comma, colon) used by frameworks
     * like RESTEasy for provider and resource builder lists.
     */
    static Set<String> extractStringClassReferences(byte[] bytecode, Set<String> knownClasses) {
        final Set<String> refs = new HashSet<>();
        ClassReader reader = new ClassReader(bytecode);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitLdcInsn(Object value) {
                        if (value instanceof String str) {
                            matchClassNames(str, knownClasses, refs);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        return refs;
    }

    /**
     * Checks whether a string (or its comma/colon-delimited parts) matches known class names,
     * adding matches to {@code refs}. Uses manual character-level splitting to avoid
     * the per-call {@link java.util.regex.Pattern} compilation that {@link String#split}
     * incurs for the {@code [,:]} character class.
     */
    static void matchClassNames(String str, Set<String> knownClasses, Set<String> refs) {
        if (str.indexOf(',') >= 0 || str.indexOf(':') >= 0 || str.indexOf('\0') >= 0) {
            int start = 0;
            for (int i = 0; i <= str.length(); i++) {
                if (i == str.length() || str.charAt(i) == ',' || str.charAt(i) == ':' || str.charAt(i) == '\0') {
                    if (i > start) {
                        String part = str.substring(start, i);
                        if (knownClasses.contains(part)) {
                            refs.add(part);
                        }
                    }
                    start = i + 1;
                }
            }
        } else {
            if (knownClasses.contains(str)) {
                refs.add(str);
            }
        }
    }

    /**
     * Creates an AnnotationVisitor that extracts class references from annotation values.
     * Handles class literals (e.g. {@code @Command(subcommands = {Foo.class})}),
     * enum constants, nested annotations, and arrays of these.
     */
    private static org.objectweb.asm.AnnotationVisitor createAnnotationRefVisitor(Set<String> refs,
            Set<String> jdkPkgs) {
        return new org.objectweb.asm.AnnotationVisitor(Opcodes.ASM9) {
            @Override
            public void visit(String name, Object value) {
                if (value instanceof org.objectweb.asm.Type) {
                    addAsmType((org.objectweb.asm.Type) value, refs, jdkPkgs);
                }
            }

            @Override
            public void visitEnum(String name, String descriptor, String value) {
                addDescriptorType(descriptor, refs, jdkPkgs);
            }

            @Override
            public org.objectweb.asm.AnnotationVisitor visitAnnotation(String name, String descriptor) {
                addDescriptorType(descriptor, refs, jdkPkgs);
                return this;
            }

            @Override
            public org.objectweb.asm.AnnotationVisitor visitArray(String name) {
                return this;
            }
        };
    }

    // ---- ASM visitor base classes ----

    /**
     * ClassVisitor that extracts all class references from bytecode: superclass, interfaces,
     * field/method descriptors, generic signatures, annotations, and inner-to-outer links.
     * Returns a {@link RefCollectingMethodVisitor} from {@link #visitMethod} for instruction-level
     * reference extraction.
     */
    private static class RefCollectingClassVisitor extends ClassVisitor {
        final Set<String> refs;
        final Set<String> jdkPkgs;
        /** Internal name of the visited class, set before any other visit method is called */
        String thisClass;

        RefCollectingClassVisitor(Set<String> refs, Set<String> jdkPkgs) {
            super(Opcodes.ASM9);
            this.refs = refs;
            this.jdkPkgs = jdkPkgs;
        }

        @Override
        public void visit(int version, int access, String name, String signature,
                String superName, String[] interfaces) {
            thisClass = name;
            if (superName != null) {
                addClassRef(superName, refs, jdkPkgs);
            }
            if (interfaces != null) {
                for (String iface : interfaces) {
                    addClassRef(iface, refs, jdkPkgs);
                }
            }
            addSignatureTypes(signature, refs, jdkPkgs);
        }

        /**
         * Reports the enclosing class of a member class, which {@link Class#getSimpleName()},
         * {@link Class#getEnclosingClass()} and {@link Class#getDeclaringClass()} load.
         */
        @Override
        public void visitInnerClass(String name, String outerName, String innerName, int access) {
            if (outerName == null) {
                return;
            }
            if (name.equals(thisClass)) {
                addEnclosingClassRef(outerName);
            } else if (outerName.equals(thisClass)) {
                addMemberClassRef(name);
            }
        }

        /**
         * Reports a member class declared by the visited class. Reflective enumeration
         * ({@link Class#getDeclaredClasses()}, and the class queries {@code native-image} performs for every
         * registered type) loads all of them, and cannot be traced to a specific receiver, so a reachable
         * class keeps the member classes it declares.
         */
        void addMemberClassRef(String internalName) {
        }

        /**
         * Reports the enclosing class of a local or anonymous class, which has no outer class in its
         * {@code InnerClasses} attribute.
         */
        @Override
        public void visitOuterClass(String owner, String name, String descriptor) {
            addEnclosingClassRef(owner);
        }

        /**
         * Records the enclosing class of the visited class as a plain reference, so its code is traced.
         * Making it merely loadable is not enough: native image builds pass {@code --link-at-build-time},
         * which verifies every method of a kept class and resolves the classes its bodies reference.
         */
        private void addEnclosingClassRef(String internalName) {
            addClassRef(internalName, refs, jdkPkgs);
        }

        @Override
        public org.objectweb.asm.AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            addDescriptorType(descriptor, refs, jdkPkgs);
            return createAnnotationRefVisitor(refs, jdkPkgs);
        }

        @Override
        public org.objectweb.asm.FieldVisitor visitField(int access, String name,
                String descriptor, String signature, Object value) {
            addDescriptorType(descriptor, refs, jdkPkgs);
            addSignatureTypes(signature, refs, jdkPkgs);
            return new org.objectweb.asm.FieldVisitor(Opcodes.ASM9) {
                @Override
                public org.objectweb.asm.AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    addDescriptorType(descriptor, refs, jdkPkgs);
                    return createAnnotationRefVisitor(refs, jdkPkgs);
                }
            };
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor,
                String signature, String[] exceptions) {
            visitMethodSignature(descriptor, signature, exceptions);
            return new RefCollectingMethodVisitor(refs, jdkPkgs);
        }

        /** Adds method descriptor types, generic signature types, and exception types to refs. */
        final void visitMethodSignature(String descriptor, String signature, String[] exceptions) {
            addMethodDescriptorTypes(descriptor, refs, jdkPkgs);
            addSignatureTypes(signature, refs, jdkPkgs);
            if (exceptions != null) {
                for (String ex : exceptions) {
                    addClassRef(ex, refs, jdkPkgs);
                }
            }
        }
    }

    /**
     * MethodVisitor that extracts class references from instructions: type insns, field/method
     * owners, descriptors, LDC constants, invokedynamic handles and bootstrap arguments, try-catch types, and
     * annotations. Tracks {@code lastStringConstant} to detect {@code Class.forName()} and
     * {@code ClassLoader.loadClass()} calls with string arguments.
     */
    private static class RefCollectingMethodVisitor extends MethodVisitor {
        final Set<String> refs;
        final Set<String> jdkPkgs;
        String lastStringConstant;

        RefCollectingMethodVisitor(Set<String> refs, Set<String> jdkPkgs) {
            super(Opcodes.ASM9);
            this.refs = refs;
            this.jdkPkgs = jdkPkgs;
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
            lastStringConstant = null;
            if (type != null) {
                addClassRef(type, refs, jdkPkgs);
            }
        }

        @Override
        public org.objectweb.asm.AnnotationVisitor visitAnnotationDefault() {
            return createAnnotationRefVisitor(refs, jdkPkgs);
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            lastStringConstant = null;
            addClassRef(type, refs, jdkPkgs);
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
            lastStringConstant = null;
            addClassRef(owner, refs, jdkPkgs);
            addDescriptorType(descriptor, refs, jdkPkgs);
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name,
                String descriptor, boolean isInterface) {
            if (lastStringConstant != null) {
                if (("java/lang/Class".equals(owner) && "forName".equals(name))
                        || "loadClass".equals(name)) {
                    refs.add(lastStringConstant);
                }
            }
            lastStringConstant = null;
            addClassRef(owner, refs, jdkPkgs);
            addMethodDescriptorTypes(descriptor, refs, jdkPkgs);
        }

        @Override
        public void visitLdcInsn(Object value) {
            if (value instanceof String str) {
                lastStringConstant = str;
            } else {
                lastStringConstant = null;
            }
            addLoadableConstant(value, refs, jdkPkgs);
        }

        @Override
        public void visitInsn(int opcode) {
            if (opcode != Opcodes.ICONST_0 && opcode != Opcodes.ICONST_1) {
                lastStringConstant = null;
            }
        }

        @Override
        public void visitIntInsn(int opcode, int operand) {
            // Don't reset lastStringConstant — BIPUSH/SIPUSH between LDC and Class.forName
        }

        @Override
        public void visitVarInsn(int opcode, int varIndex) {
            if (opcode != Opcodes.ALOAD) {
                lastStringConstant = null;
            }
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            lastStringConstant = null;
        }

        @Override
        public void visitInvokeDynamicInsn(String iname, String idescriptor,
                Handle bootstrapMethodHandle, Object... bootstrapMethodArguments) {
            lastStringConstant = null;
            // The call site type can be the only place a class is mentioned, e.g. a lambda
            // cast to a functional sub-interface: (Sub) () -> ... has the descriptor ()LSub;
            addMethodDescriptorTypes(idescriptor, refs, jdkPkgs);
            addHandleType(bootstrapMethodHandle, refs, jdkPkgs);
            if (bootstrapMethodArguments != null) {
                for (Object arg : bootstrapMethodArguments) {
                    addLoadableConstant(arg, refs, jdkPkgs);
                }
            }
        }

        @Override
        public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
            lastStringConstant = null;
            addDescriptorType(descriptor, refs, jdkPkgs);
        }

        @Override
        public org.objectweb.asm.AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            lastStringConstant = null;
            addDescriptorType(descriptor, refs, jdkPkgs);
            return createAnnotationRefVisitor(refs, jdkPkgs);
        }

        @Override
        public org.objectweb.asm.AnnotationVisitor visitParameterAnnotation(int parameter,
                String descriptor, boolean visible) {
            lastStringConstant = null;
            addDescriptorType(descriptor, refs, jdkPkgs);
            return createAnnotationRefVisitor(refs, jdkPkgs);
        }
    }

    // ---- Helpers ----

    /**
     * Converts a JVM internal name (e.g. {@code com/example/Foo}) to a dot-separated
     * class name (e.g. {@code com.example.Foo}).
     */
    private static String toClassName(String internalName) {
        return internalName.replace('/', '.');
    }

    /**
     * Adds a class reference to {@code refs} after converting from JVM internal name
     * to dot-separated format, but only if the class is not in the {@code java/}
     * package hierarchy. JDK classes are never present in the dependency, application,
     * or generated bytecode maps, so they are always filtered out downstream by
     * {@link JarTreeShakeInput#hasBytecode} — skipping them here avoids the
     * {@link String#replace} allocation and the {@link Set#add} lookup.
     * <p>
     * When {@code jdkPkgs} is non-null, names of packages that may be provided by the JDK
     * (see {@link #JDK_PACKAGE_PREFIXES}) are captured for later use by module tree shaking
     * to replace {@code requires java.se} with specific JDK module requirements.
     */
    private static void addClassRef(String internalName, Set<String> refs, Set<String> jdkPkgs) {
        boolean javaPkg = internalName.startsWith("java/");
        if (jdkPkgs != null && (javaPkg || isPossibleJdkClass(internalName))) {
            int lastSlash = internalName.lastIndexOf('/');
            if (lastSlash > 0) {
                jdkPkgs.add(internalName.substring(0, lastSlash).replace('/', '.'));
            }
        }
        if (!javaPkg) {
            refs.add(internalName.replace('/', '.'));
        }
    }

    private static boolean isPossibleJdkClass(String internalName) {
        for (String prefix : JDK_PACKAGE_PREFIXES) {
            if (internalName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} if the descriptor references at least one object type.
     * In JVM descriptor grammar, object types are encoded as {@code Lfully/qualified/Name;},
     * so the presence of the {@code L} character is a necessary and sufficient condition.
     * Descriptors that contain only primitive types ({@code I}, {@code J}, {@code D}, etc.),
     * void ({@code V}), or arrays of primitives ({@code [I}, {@code [B}) will not
     * contain {@code L}.
     */
    private static boolean hasObjectType(String descriptor) {
        return descriptor.indexOf('L') >= 0;
    }

    /**
     * Parses a single field or type descriptor (e.g. {@code Ljava/lang/String;})
     * and adds any object type reference to {@code refs}. Skips parsing when the
     * descriptor contains only primitive types, void, or arrays of primitives.
     */
    private static void addDescriptorType(String descriptor, Set<String> refs, Set<String> jdkPkgs) {
        if (!hasObjectType(descriptor)) {
            return;
        }
        org.objectweb.asm.Type type = org.objectweb.asm.Type.getType(descriptor);
        addAsmType(type, refs, jdkPkgs);
    }

    /**
     * Parses a method descriptor (e.g. {@code (Ljava/lang/String;I)V}) and adds
     * all argument and return type object references to {@code refs}. Skips
     * parsing when the descriptor contains only primitive types and void.
     */
    private static void addMethodDescriptorTypes(String descriptor, Set<String> refs, Set<String> jdkPkgs) {
        if (!hasObjectType(descriptor)) {
            return;
        }
        for (org.objectweb.asm.Type argType : org.objectweb.asm.Type.getArgumentTypes(descriptor)) {
            addAsmType(argType, refs, jdkPkgs);
        }
        addAsmType(org.objectweb.asm.Type.getReturnType(descriptor), refs, jdkPkgs);
    }

    /**
     * Adds the references of a dynamic constant: its type, its bootstrap method and the bootstrap arguments.
     * The argument of {@code io.quarkus.core.Bootstraps.loadClass} is the descriptor of the class it loads.
     */
    private static void addConstantDynamic(ConstantDynamic condy, Set<String> refs, Set<String> jdkPkgs) {
        addDescriptorType(condy.getDescriptor(), refs, jdkPkgs);
        Handle bootstrapMethod = condy.getBootstrapMethod();
        addHandleType(bootstrapMethod, refs, jdkPkgs);
        boolean loadClass = BOOTSTRAPS_INTERNAL_NAME.equals(bootstrapMethod.getOwner())
                && "loadClass".equals(bootstrapMethod.getName());
        for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
            Object arg = condy.getBootstrapMethodArgument(i);
            if (loadClass && arg instanceof String descriptor) {
                addAsmType(org.objectweb.asm.Type.getType(descriptor), refs, jdkPkgs);
            } else {
                addLoadableConstant(arg, refs, jdkPkgs);
            }
        }
    }

    /**
     * Adds the class references of a loadable constant, i.e. an {@code ldc} operand or a bootstrap method argument.
     * The JVM loads the classes named by class, method type, method handle and dynamic constants when it resolves
     * them, so all of them must be kept. Other constants (strings and primitives) do not reference classes.
     */
    private static void addLoadableConstant(Object arg, Set<String> refs, Set<String> jdkPkgs) {
        if (arg instanceof org.objectweb.asm.Type type) {
            addAsmType(type, refs, jdkPkgs);
        } else if (arg instanceof Handle handle) {
            addHandleType(handle, refs, jdkPkgs);
        } else if (arg instanceof ConstantDynamic condy) {
            addConstantDynamic(condy, refs, jdkPkgs);
        }
    }

    /**
     * Adds the owner class reference and descriptor type references from an
     * {@code invokedynamic} bootstrap method handle to {@code refs}.
     */
    private static void addHandleType(Handle handle, Set<String> refs, Set<String> jdkPkgs) {
        addClassRef(handle.getOwner(), refs, jdkPkgs);
        int tag = handle.getTag();
        if (tag == Opcodes.H_GETFIELD || tag == Opcodes.H_GETSTATIC
                || tag == Opcodes.H_PUTFIELD || tag == Opcodes.H_PUTSTATIC) {
            addDescriptorType(handle.getDesc(), refs, jdkPkgs);
        } else {
            addMethodDescriptorTypes(handle.getDesc(), refs, jdkPkgs);
        }
    }

    /**
     * Parses a generic signature and extracts all class type references.
     * This captures type arguments (e.g. {@code Map<String, ContainerConfig>})
     * that are not present in raw descriptors but can be resolved at runtime
     * via reflection on generic type metadata.
     */
    private static void addSignatureTypes(String signature, Set<String> refs, Set<String> jdkPkgs) {
        if (signature == null) {
            return;
        }
        new SignatureReader(signature).accept(new SignatureVisitor(Opcodes.ASM9) {
            @Override
            public void visitClassType(String name) {
                addClassRef(name, refs, jdkPkgs);
            }
        });
    }

    /**
     * Adds the class reference from an ASM {@link org.objectweb.asm.Type} to {@code refs},
     * recursing into the element type for array types and into the argument and return types
     * for method types (e.g. the {@code instantiatedMethodType} bootstrap argument of a lambda).
     * Delegates to {@link #addClassRef} to skip {@code java/} package classes.
     */
    private static void addAsmType(org.objectweb.asm.Type type, Set<String> refs, Set<String> jdkPkgs) {
        if (type.getSort() == org.objectweb.asm.Type.OBJECT) {
            addClassRef(type.getInternalName(), refs, jdkPkgs);
        } else if (type.getSort() == org.objectweb.asm.Type.ARRAY) {
            addAsmType(type.getElementType(), refs, jdkPkgs);
        } else if (type.getSort() == org.objectweb.asm.Type.METHOD) {
            addMethodDescriptorTypes(type.getDescriptor(), refs, jdkPkgs);
        }
    }

    private static long bytecodeSize(Supplier<byte[]> supplier) {
        if (supplier instanceof JarTreeShakeInput.BytecodeSupplier bs) {
            return bs.size;
        }
        // Transformed classes use lambda suppliers wrapping byte[]
        byte[] data = supplier.get();
        return data != null ? data.length : 0;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        }
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }

}
