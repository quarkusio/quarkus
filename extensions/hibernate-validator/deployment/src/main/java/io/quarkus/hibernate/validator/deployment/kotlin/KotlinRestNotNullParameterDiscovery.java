package io.quarkus.hibernate.validator.deployment.kotlin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;
import org.jboss.logging.Logger;
import org.jspecify.annotations.NonNull;

/**
 * Discovers non-null parameters on Kotlin REST methods that should be annotated with
 * {@link jakarta.validation.constraints.NotNull}.
 */
public final class KotlinRestNotNullParameterDiscovery {
    private static final Logger LOG = Logger.getLogger(KotlinRestNotNullParameterDiscovery.class);
    private static final DotName KOTLIN_METADATA = DotName.createSimple("kotlin.Metadata");
    private static final DotName KOTLIN_CONTINUATION = DotName.createSimple("kotlin.coroutines.Continuation");
    private static final DotName JETBRAINS_NOT_NULL = DotName.createSimple("org.jetbrains.annotations.NotNull");

    public static final DotName JAKARTA_NOT_NULL = DotName.createSimple("jakarta.validation.constraints.NotNull");

    private final IndexView index;
    private final IndexView hierarchyIndex;
    private final Set<DotName> restMethodAnnotations;

    public KotlinRestNotNullParameterDiscovery(IndexView index, IndexView hierarchyIndex, Set<DotName> restMethodAnnotations) {
        this.index = index;
        this.hierarchyIndex = hierarchyIndex;
        this.restMethodAnnotations = restMethodAnnotations;
    }

    /**
     * Discovers methods on Kotlin REST resources with non-nullable parameters.
     *
     * @return the parameters, grouped by declaring method
     */
    public List<KotlinRestNotNullParameterBuildItem.NotNullParameters> discover() {
        Map<MethodKey, Candidate> candidates = findCandidates();

        // Method parameters that must be annotated NotNull.
        Map<MethodKey, Set<Integer>> selected = new LinkedHashMap<>();
        // Method parameters that MUST NOT be annotated.
        Map<MethodKey, Set<Integer>> unresolved = new LinkedHashMap<>();
        for (var candidate : candidates.values()) {
            BaseMethods found = findBaseMethods(candidate.method());
            Set<MethodKey> baseMethods = found.methods();
            if (!found.resolved()) {
                // Skip the method if we can't identify the supertype.
                LOG.debugf("Could not resolve hierarchy of %s#%s, not adding @NotNull annotation.",
                        candidate.method().declaringClass().name(), candidate.method().name());
                for (var baseMethod : baseMethods) {
                    unresolved.computeIfAbsent(baseMethod, ignored -> new HashSet<>()).addAll(candidate.positions());
                }
                continue;
            }

            // Annotate the candidate, or its base method if applicable.
            MethodKey methodToAnnotate;
            if (baseMethods.isEmpty()) {
                methodToAnnotate = new MethodKey(candidate.method());
            } else if (baseMethods.size() == 1) {
                methodToAnnotate = baseMethods.iterator().next();
            } else {
                // Skip methods with multiple base methods.
                continue;
            }

            // Skip the candidate if it isn't a Kotlin REST method.
            Candidate candidateToAnnotate = candidates.get(methodToAnnotate);
            if (candidateToAnnotate == null) {
                continue;
            }
            // Select parameters that are non-null.
            Set<Integer> positions = new TreeSet<>(candidate.positions());
            positions.retainAll(candidateToAnnotate.positions());
            selected.computeIfAbsent(methodToAnnotate, ignored -> new TreeSet<>()).addAll(positions);
        }

        // Remove anything not safe to annotate.
        List<KotlinRestNotNullParameterBuildItem.NotNullParameters> parameters = new ArrayList<>();
        for (var entry : selected.entrySet()) {
            var method = candidates.get(entry.getKey()).method();
            Set<Integer> positions = entry.getValue();
            // Remove any unresolved parameters.
            positions.removeAll(unresolved.getOrDefault(entry.getKey(), Set.of()));
            if (positions.isEmpty() || hasParallelDeclaration(method)) {
                continue;
            }
            parameters.add(new KotlinRestNotNullParameterBuildItem.NotNullParameters(method, positions));
        }
        return parameters;
    }

    @NonNull
    private Map<MethodKey, Candidate> findCandidates() {
        var candidates = new LinkedHashMap<MethodKey, Candidate>();
        for (var annotation : index.getAnnotations(JETBRAINS_NOT_NULL)) {
            // Skip annotations that aren't on a parameter.
            if (annotation.target().kind() != AnnotationTarget.Kind.METHOD_PARAMETER) {
                continue;
            }

            var method = annotation.target().asMethodParameter().method();
            int position = annotation.target().asMethodParameter().position();
            // Skip non-Kotlin classes and methods.
            // https://kotlinlang.org/docs/metadata-jvm.html#read-and-parse-metadata
            if (!method.declaringClass().hasDeclaredAnnotation(KOTLIN_METADATA)
                    || !hasDeclaredAnnotation(method, restMethodAnnotations)
                    // Skip the generated Continuation parameters of suspend functions.
                    || isKotlinContinuationParameter(method, position)
                    // Skip parameters already annotated with Jakarta @NotNull.
                    || hasParameterAnnotation(method, position, JAKARTA_NOT_NULL)) {
                continue;
            }

            candidates.computeIfAbsent(new MethodKey(method), ignored -> new Candidate(method, new TreeSet<>()))
                    .positions().add(position);
        }
        return candidates;
    }

    /**
     * Determines whether the method has at least one of the provided {@code annotationNames}.
     */
    private static boolean hasDeclaredAnnotation(MethodInfo method, Set<DotName> annotationNames) {
        for (var annotationName : annotationNames) {
            if (method.hasDeclaredAnnotation(annotationName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Determines whether the parameter has the provided {@code annotationName}.
     */
    private static boolean hasParameterAnnotation(MethodInfo method, int position, DotName annotationName) {
        for (AnnotationInstance annotation : method.annotations(annotationName)) {
            if (annotation.target().kind() == AnnotationTarget.Kind.METHOD_PARAMETER
                    && annotation.target().asMethodParameter().position() == position) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the parameter is a generated {@code Continuation} type.
     *
     * @see <a href="https://www.baeldung.com/kotlin/suspend-functions-from-java">Suspend functions</a>
     */
    private static boolean isKotlinContinuationParameter(MethodInfo method, int position) {
        return position == method.parametersCount() - 1 && KOTLIN_CONTINUATION.equals(method.parameterType(position).name());
    }

    /**
     * Finds the base method(s) of the given method.
     */
    private BaseMethods findBaseMethods(MethodInfo method) {
        return findBaseMethods(method.declaringClass(), method, new HashSet<>());
    }

    /**
     * Walks up the supertypes of {@code declaringClass} to find the base method(s) of {@code method}.
     */
    private BaseMethods findBaseMethods(ClassInfo declaringClass, MethodInfo method, Set<DotName> visited) {
        var baseMethods = new LinkedHashSet<MethodKey>();
        boolean resolved = true;
        for (DotName superTypeName : directSuperTypes(declaringClass)) {
            if (!visited.add(superTypeName)) {
                continue;
            }

            ClassInfo superType = hierarchyIndex.getClassByName(superTypeName);
            if (superType == null) {
                // Supertype not found.
                resolved = false;
                continue;
            }

            // Not declared on this type, search further up.
            List<MethodInfo> matchingMethods = declaredMethods(superType, method);
            if (matchingMethods.isEmpty()) {
                var inherited = findBaseMethods(superType, method, visited);
                baseMethods.addAll(inherited.methods());
                resolved &= inherited.resolved();
                continue;
            }

            for (var matchingMethod : matchingMethods) {
                var ancestors = findBaseMethods(matchingMethod);
                if (ancestors.methods().isEmpty()) {
                    baseMethods.add(new MethodKey(matchingMethod));
                } else {
                    baseMethods.addAll(ancestors.methods());
                }
                resolved &= ancestors.resolved();
            }
        }
        return new BaseMethods(baseMethods, resolved);
    }

    /**
     * Returns the methods declared by {@code declaringClass} that {@code method} may override.
     */
    @NonNull
    private static List<MethodInfo> declaredMethods(ClassInfo declaringClass, MethodInfo method) {
        var methods = new ArrayList<MethodInfo>();
        for (var candidate : declaringClass.methods()) {
            if (!candidate.isSynthetic() && isPotentiallyOverriddenBy(candidate, method)) {
                methods.add(candidate);
            }
        }
        return methods;
    }

    /**
     * Determines whether {@code method} may override {@code superMethod}.
     */
    private static boolean isPotentiallyOverriddenBy(MethodInfo superMethod, MethodInfo method) {
        if (!superMethod.name().equals(method.name()) || superMethod.parametersCount() != method.parametersCount()) {
            return false;
        }
        for (int i = 0; i < method.parametersCount(); i++) {
            var superParameterType = superMethod.parameterType(i);
            var parameterType = method.parameterType(i);
            // Unwrap arrays to compare their element types.
            while (superParameterType.kind() == Type.Kind.ARRAY && parameterType.kind() == Type.Kind.ARRAY) {
                superParameterType = superParameterType.asArrayType().constituent();
                parameterType = parameterType.asArrayType().constituent();
            }
            // Do the erased type names match?
            if (superParameterType.name().equals(parameterType.name())) {
                continue;
            }
            // If not, the super parameter must be a type variable.
            // e.g., f(T) overridden by f(String).
            if (!isTypeVariable(superParameterType) || parameterType.kind() == Type.Kind.PRIMITIVE) {
                return false;
            }
        }
        return true;
    }

    private static boolean isTypeVariable(Type type) {
        return type.kind() == Type.Kind.TYPE_VARIABLE
                || type.kind() == Type.Kind.UNRESOLVED_TYPE_VARIABLE
                || type.kind() == Type.Kind.TYPE_VARIABLE_REFERENCE;
    }

    private boolean hasParallelDeclaration(MethodInfo selected) {
        var selectedClass = selected.declaringClass();
        Set<DotName> subtypes = subtypes(selectedClass);
        if (subtypes.isEmpty()) {
            return false;
        }

        // The declaring class, its subtypes, and its supertypes.
        Set<DotName> ownHierarchy = superTypesOf(Set.of(selectedClass.name()));
        for (DotName superTypeName : superTypesOf(subtypes)) {
            if (superTypeName.equals(selectedClass.name()) || subtypes.contains(superTypeName)
                    || ownHierarchy.contains(superTypeName)) {
                continue;
            }

            ClassInfo superType = hierarchyIndex.getClassByName(superTypeName);
            if (superType == null) {
                // Unknown supertype.
                return true;
            }
            for (var method : superType.methods()) {
                if (!method.isSynthetic() && mayHaveCommonOverride(method, selected)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the direct and indirect supertypes of the given types, except {@code java.lang.Object}.
     */
    private Set<DotName> superTypesOf(Set<DotName> types) {
        var result = new LinkedHashSet<DotName>();
        var pending = new ArrayDeque<>(types);
        while (!pending.isEmpty()) {
            ClassInfo classInfo = hierarchyIndex.getClassByName(pending.poll());
            if (classInfo == null) {
                continue;
            }
            for (DotName superTypeName : directSuperTypes(classInfo)) {
                if (result.add(superTypeName)) {
                    pending.add(superTypeName);
                }
            }
        }
        return result;
    }

    /**
     * Whether a single method may override both methods.
     * <p>
     * e.g., x(T) and x(String) may both be overridden by y(String)
     */
    private static boolean mayHaveCommonOverride(MethodInfo first, MethodInfo second) {
        return isPotentiallyOverriddenBy(first, second) || isPotentiallyOverriddenBy(second, first);
    }

    private Set<DotName> subtypes(ClassInfo classInfo) {
        var result = new HashSet<DotName>();
        if (classInfo.isInterface()) {
            index.getAllKnownSubinterfaces(classInfo.name()).forEach(c -> result.add(c.name()));
            index.getAllKnownImplementations(classInfo.name()).forEach(c -> result.add(c.name()));
        } else {
            index.getAllKnownSubclasses(classInfo.name()).forEach(c -> result.add(c.name()));
        }
        return result;
    }

    /**
     * Returns the interfaces and superclass of the provided {@code classInfo}, except {@code java.lang.Object}.
     */
    @NonNull
    private static Set<DotName> directSuperTypes(ClassInfo classInfo) {
        Set<DotName> result = new LinkedHashSet<>(classInfo.interfaceNames());
        if (classInfo.superName() != null && !DotName.OBJECT_NAME.equals(classInfo.superName())) {
            result.add(classInfo.superName());
        }
        return result;
    }

    /**
     * A Kotlin REST method and the positions of its non-null parameters.
     */
    private record Candidate(MethodInfo method, Set<Integer> positions) {
    }

    /**
     * The base methods found for a method.
     *
     * @param methods empty if the method overrides nothing
     * @param resolved {@code false} if a supertype could not be resolved, meaning {@code methods} is incomplete
     */
    private record BaseMethods(Set<MethodKey> methods, boolean resolved) {
    }

    private record MethodKey(DotName declaringClass, String name, String descriptor) {
        private MethodKey(MethodInfo method) {
            this(method.declaringClass().name(), method.name(), method.descriptor());
        }
    }
}
