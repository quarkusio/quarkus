package io.quarkus.security.spi;

import static java.util.stream.Collectors.toSet;
import static org.jboss.jandex.AnnotationTarget.Kind.CLASS;
import static org.jboss.jandex.AnnotationTarget.Kind.METHOD;
import static org.jboss.jandex.Type.Kind.PARAMETERIZED_TYPE;
import static org.jboss.jandex.Type.Kind.TYPE_VARIABLE;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationOverlay;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationTransformation;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.Declaration;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;

import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.security.spi.SecurityTransformer.AuthorizationType;

/**
 * A build item that serves as a builder for the {@link SecurityTransformer}.
 */
public final class SecurityTransformerBuildItem extends SimpleBuildItem {

    private record SecurityTransformerCache(IndexView indexView, SecurityTransformer transformer) {
    }

    private final Map<AuthorizationType, Set<DotName>> authorizationTypeToSecurityAnnotations;
    private final Set<DotName> allSecurityAnnotations;
    private final Map<IndexView, SecurityTransformerCache> securityTransformerCache;
    private final Predicate<ClassInfo> isInterfaceWithTransformations;
    // classes annotated with these annotations needs to included in the scanning for security annotations
    private final Set<DotName> securedAnnotations;
    // we need to include its sub-interfaces in the scanning for security annotations
    private final Set<DotName> securedTopLevelInterfaces;
    private final boolean interfaceSecurityEnabled;

    public SecurityTransformerBuildItem(Map<AuthorizationType, Set<DotName>> authorizationTypeToSecurityAnnotations,
            Predicate<ClassInfo> isInterfaceWithTransformations, Set<DotName> securedAnnotations,
            boolean interfaceSecurityEnabled, Set<DotName> securedTopLevelInterfaces) {
        this.authorizationTypeToSecurityAnnotations = Collections.unmodifiableMap(authorizationTypeToSecurityAnnotations);
        this.allSecurityAnnotations = getAllSecurityAnnotations(authorizationTypeToSecurityAnnotations);
        this.securityTransformerCache = new ConcurrentHashMap<>();
        this.isInterfaceWithTransformations = isInterfaceWithTransformations;
        this.securedAnnotations = Collections.unmodifiableSet(securedAnnotations);
        this.interfaceSecurityEnabled = interfaceSecurityEnabled;
        this.securedTopLevelInterfaces = Collections.unmodifiableSet(securedTopLevelInterfaces);
    }

    public static SecurityTransformer createSecurityTransformer(IndexView indexView,
            Optional<SecurityTransformerBuildItem> optionalTransformerBuildItem) {
        return createSecurityTransformer(indexView, optionalTransformerBuildItem.orElseThrow());
    }

    public static SecurityTransformer createSecurityTransformer(IndexView indexView,
            SecurityTransformerBuildItem transformerBuildItem) {
        return transformerBuildItem.getOrCreateTransformer(indexView);
    }

    private SecurityTransformer getOrCreateTransformer(IndexView indexView) {
        // this is cached because the annotation overlay has some cache which we can leverage
        return securityTransformerCache.computeIfAbsent(indexView, index -> {
            // create helper
            var interfaceTransformations = createInterfaceTransformations(index);
            var helper = new SecurityTransformerImpl(
                    AnnotationOverlay.builder(index, interfaceTransformations.transformations).build(),
                    interfaceTransformations.transformations, interfaceTransformations.possiblySecuredParentInterfaces);
            return new SecurityTransformerCache(index, helper);
        }).transformer;
    }

    private record InterfaceTransformationResult(Collection<AnnotationTransformation> transformations,
            Collection<DotName> possiblySecuredParentInterfaces) {
    }

    private SecurityTransformerBuildItem.InterfaceTransformationResult createInterfaceTransformations(IndexView index) {
        if (interfaceSecurityEnabled) {
            // e.g. interface with Jakarta Data @Repository, it may or may not have security annotations
            var possiblySecuredInterfaces = securedAnnotations.stream()
                    .map(index::getAnnotations)
                    .flatMap(Collection::stream)
                    .map(AnnotationInstance::target)
                    .filter(Objects::nonNull)
                    .filter(t -> t.kind() == CLASS || t.kind() == METHOD)
                    .map(t -> {
                        if (t.kind() == CLASS) {
                            return t.asClass();
                        } else {
                            return t.asMethod().declaringClass();
                        }
                    })
                    .filter(ClassInfo::isInterface)
                    .collect(Collectors.toCollection(HashSet::new));
            // now we need to add secured parent interfaces
            // e.g. @Repository interface MyRepo extends MyParentRepo -> consider MyParentRepo
            Collection<ClassInfo> possiblySecuredParentInterfaces = collectParentInterfaces(possiblySecuredInterfaces,
                    securedAnnotations, index);

            // add sub-interfaces of the top-level interfaces that should be secured
            // e.g. if we wanted to detect annotations for PanacheRepository sub-interfaces
            // we would need to detect MyRepo from: interface MyRepo extends PanacheRepository<MyEntity>
            possiblySecuredParentInterfaces.addAll(collectSubInterfaces(securedTopLevelInterfaces, index));

            possiblySecuredInterfaces.addAll(possiblySecuredParentInterfaces);

            if (!possiblySecuredInterfaces.isEmpty()) {
                Predicate<Declaration> hasSecurityAnnotationDetectedByIndex = d -> hasSecurityAnnotationDetectedByIndex(d,
                        index);
                var interfaceNameToSecuredMethods = new HashMap<DotName, Set<MethodInfo>>();
                // collect secured methods
                possiblySecuredInterfaces.stream()
                        .map(ClassInfo::methods)
                        .flatMap(Collection::stream)
                        .filter(hasSecurityAnnotationDetectedByIndex)
                        .forEach(mi -> interfaceNameToSecuredMethods
                                .computeIfAbsent(mi.declaringClass().name(), k -> new HashSet<>()).add(mi));
                // collect secured methods based on class-level security annotation
                possiblySecuredInterfaces.stream()
                        .filter(hasSecurityAnnotationDetectedByIndex)
                        .forEach(ci -> {
                            var methodsSecuredByClassLevelAnnotation = ci.methods().stream()
                                    // prefer method-level security annotation
                                    .filter(Predicate.not(hasSecurityAnnotationDetectedByIndex))
                                    .filter(mi -> !Modifier.isPrivate(mi.flags()))
                                    .collect(toSet());
                            if (!methodsSecuredByClassLevelAnnotation.isEmpty()) {
                                interfaceNameToSecuredMethods.computeIfAbsent(ci.name(), k -> new HashSet<>())
                                        .addAll(methodsSecuredByClassLevelAnnotation);
                            }
                        });
                if (!interfaceNameToSecuredMethods.isEmpty()) {
                    var interfaceNameToUnsecuredImplMethods = interfaceNameToSecuredMethods.keySet().stream()
                            .map(interfaceName -> Map.entry(interfaceName, index
                                    .getAllKnownImplementations(interfaceName)
                                    .stream()
                                    .map(ClassInfo::methods)
                                    .flatMap(Collection::stream)
                                    .filter(mi -> !Modifier.isPrivate(mi.flags()))
                                    .filter(Predicate.not(hasSecurityAnnotationDetectedByIndex))
                                    .collect(toSet())))
                            .filter(e -> !e.getValue().isEmpty())
                            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
                    var unsecuredMethodToFutureSecurityAnnotations = new HashMap<MethodInfo, Collection<AnnotationInstance>>();
                    // the default methods secured by the class-level security annotation of their interface are not
                    // necessarily implemented, so the security annotations are added to the default methods themselves
                    for (Set<MethodInfo> interfaceSecuredMethods : interfaceNameToSecuredMethods.values()) {
                        for (MethodInfo securedMethod : interfaceSecuredMethods) {
                            if (securedMethod.isDefault() && !hasSecurityAnnotationDetectedByIndex.test(securedMethod)) {
                                unsecuredMethodToFutureSecurityAnnotations.put(securedMethod,
                                        getSecurityAnnotations(securedMethod, index));
                            }
                        }
                    }
                    if (!interfaceNameToUnsecuredImplMethods.isEmpty()) {
                        // match unsecured implementation's methods with secured interface methods
                        // and add to the matched unsecured methods security annotations
                        // an implementation method may implement several secured methods (e.g. when a secured method
                        // is overridden in a sub-interface), so collect all of them before deciding which one applies
                        Map<MethodInfo, List<MethodInfo>> unsecuredMethodToSecuredMethods = new HashMap<>();
                        interfaceNameToSecuredMethods.forEach((interfaceName, interfaceSecuredMethods) -> {
                            var unsecuredImplMethods = interfaceNameToUnsecuredImplMethods.get(interfaceName);
                            if (unsecuredImplMethods == null) {
                                return;
                            }
                            for (MethodInfo securedMethod : interfaceSecuredMethods) {
                                for (MethodInfo unsecuredMethod : unsecuredImplMethods) {
                                    if (isImplementingSecuredMethod(securedMethod, unsecuredMethod)) {
                                        unsecuredMethodToSecuredMethods
                                                .computeIfAbsent(unsecuredMethod, k -> new ArrayList<>()).add(securedMethod);
                                    }
                                }
                            }
                        });
                        unsecuredMethodToSecuredMethods.forEach((unsecuredMethod, securedMethods) -> {
                            Collection<AnnotationInstance> securityAnnotations = selectSecurityAnnotations(unsecuredMethod,
                                    securedMethods, index);
                            unsecuredMethodToFutureSecurityAnnotations.put(unsecuredMethod, securityAnnotations);
                        });
                    }
                    if (!unsecuredMethodToFutureSecurityAnnotations.isEmpty()) {
                        var transformations = unsecuredMethodToFutureSecurityAnnotations.entrySet().stream()
                                .map(entry -> {
                                    var methodInfo = entry.getKey();
                                    var securityAnnotations = entry.getValue();
                                    return AnnotationTransformation.forMethods()
                                            // WHEN class name and method name match
                                            .whenMethod(methodInfo.declaringClass().name(), methodInfo.name())
                                            // AND parameter types match as well
                                            .whenMethod(mi -> mi.parameterTypes().equals(methodInfo.parameterTypes()))
                                            // add security annotations from the interface
                                            .transform(tc -> tc.addAll(securityAnnotations));
                                })
                                .toList();
                        return new InterfaceTransformationResult(transformations,
                                possiblySecuredParentInterfaces.stream().map(ClassInfo::name).collect(toSet()));
                    }
                }
            }
        }
        return new InterfaceTransformationResult(null, List.of());
    }

    /**
     * Selects the security annotations of the secured method that applies to the implementation method:
     * a secured method declared by an interface takes precedence over the ones it overrides from its parent interfaces.
     */
    private Collection<AnnotationInstance> selectSecurityAnnotations(MethodInfo unsecuredMethod,
            List<MethodInfo> securedMethods, IndexView index) {
        if (securedMethods.size() == 1) {
            return getSecurityAnnotations(securedMethods.get(0), index);
        }
        // keep the secured methods that are not overridden by another secured method
        List<MethodInfo> mostSpecificMethods = new ArrayList<>();
        for (MethodInfo securedMethod : securedMethods) {
            boolean overridden = false;
            for (MethodInfo other : securedMethods) {
                if (other != securedMethod
                        && isSubInterfaceOf(other.declaringClass(), securedMethod.declaringClass().name(), index)) {
                    overridden = true;
                    break;
                }
            }
            if (!overridden) {
                mostSpecificMethods.add(securedMethod);
            }
        }
        Collection<AnnotationInstance> securityAnnotations = getSecurityAnnotations(mostSpecificMethods.get(0), index);
        for (int i = 1; i < mostSpecificMethods.size(); i++) {
            // unrelated interfaces: there is no way to tell which one should win, unless they agree
            Collection<AnnotationInstance> otherSecurityAnnotations = getSecurityAnnotations(mostSpecificMethods.get(i),
                    index);
            if (!toComparableSet(securityAnnotations).equals(toComparableSet(otherSecurityAnnotations))) {
                throw new RuntimeException(
                        "Unable to determine the security annotations of the '%s' method as it implements the '%s' and '%s' methods which are secured differently"
                                .formatted(toString(unsecuredMethod), toString(mostSpecificMethods.get(0)),
                                        toString(mostSpecificMethods.get(i))));
            }
        }
        return securityAnnotations;
    }

    private static Set<String> toComparableSet(Collection<AnnotationInstance> annotationInstances) {
        // the target is not part of the comparison
        return annotationInstances.stream().map(ai -> ai.toString(false)).collect(toSet());
    }

    private static boolean isSubInterfaceOf(ClassInfo possibleSubInterface, DotName interfaceName, IndexView index) {
        Set<DotName> visited = new HashSet<>();
        List<DotName> toVisit = new ArrayList<>(possibleSubInterface.interfaceNames());
        while (!toVisit.isEmpty()) {
            DotName current = toVisit.remove(toVisit.size() - 1);
            if (current.equals(interfaceName)) {
                return true;
            }
            if (visited.add(current)) {
                ClassInfo currentInterface = index.getClassByName(current);
                if (currentInterface != null) {
                    toVisit.addAll(currentInterface.interfaceNames());
                }
            }
        }
        return false;
    }

    private static Collection<ClassInfo> collectSubInterfaces(Set<DotName> securedTopLevelInterfaces, IndexView index) {
        if (securedTopLevelInterfaces.isEmpty()) {
            return Set.of();
        }
        Collection<ClassInfo> result = new HashSet<>();
        securedTopLevelInterfaces.stream()
                .flatMap(interfaceName -> index.getAllKnownSubinterfaces(interfaceName).stream())
                .forEach(result::add);
        return result;
    }

    private static boolean isImplementingSecuredMethod(MethodInfo securedMethod, MethodInfo unsecuredMethod) {
        if (securedMethod.name().equals(unsecuredMethod.name())
                && securedMethod.parametersCount() == unsecuredMethod.parametersCount()) {
            if (securedMethod.parametersCount() == 0) {
                return true;
            }
            var securedMethodParams = securedMethod.parameterTypes();
            if (hasNoTypeVariable(securedMethodParams)) {
                // no type variables
                // compare the erased types: Type#equals takes the type annotations into account and the implementation
                // of a method does not necessarily repeat the ones of the method it implements (the secured method
                // would then silently be left unsecured)
                for (int i = 0; i < securedMethodParams.size(); i++) {
                    if (!securedMethodParams.get(i).name().equals(unsecuredMethod.parameterType(i).name())) {
                        return false;
                    }
                }
                return true;
            } else {
                // methods with type variables are currently not supported
                throw newUnableToDetermineIfSecuredException(securedMethod, unsecuredMethod);
            }
        }
        return false;
    }

    private static RuntimeException newUnableToDetermineIfSecuredException(MethodInfo securedMethod,
            MethodInfo unsecuredMethod) {
        throw new RuntimeException(
                "Unable to determine if the '%s' method should inherit security annotation of the '%s' method (generics not supported yet)"
                        .formatted(toString(unsecuredMethod), toString(securedMethod)));
    }

    private static boolean hasNoTypeVariable(List<Type> method) {
        return method.stream().noneMatch(t -> {
            if (t.kind() == TYPE_VARIABLE || t.kind() == Type.Kind.TYPE_VARIABLE_REFERENCE
                    || t.kind() == Type.Kind.UNRESOLVED_TYPE_VARIABLE || t.kind() == Type.Kind.WILDCARD_TYPE) {
                return true;
            }
            if (t.kind() == Type.Kind.ARRAY) {
                // an array of type variables (or of types parameterized with type variables) is not supported either
                return !hasNoTypeVariable(List.of(t.asArrayType().elementType()));
            }
            return t.kind() == PARAMETERIZED_TYPE && !hasNoTypeVariable(t.asParameterizedType().arguments());
        });
    }

    private static Collection<ClassInfo> collectParentInterfaces(HashSet<ClassInfo> possiblySecuredInterfaces,
            Set<DotName> securedInterfaceAnnotations, IndexView index) {
        // this should avoid something like jakarta.data.repository.DataRepository
        // because we only need inspect classes added by user for security annotations
        Set<String> ignoredPackages = securedInterfaceAnnotations.stream().map(DotName::packagePrefix).collect(toSet());
        return possiblySecuredInterfaces.stream()
                .map(ci -> getParentInterfaces(index, ci, ignoredPackages))
                .flatMap(Collection::stream)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private static List<ClassInfo> getParentInterfaces(IndexView index, ClassInfo possiblySecuredInterface,
            Set<String> ignoredPackages) {
        return Stream.of(possiblySecuredInterface)
                .map(ClassInfo::interfaceNames)
                .flatMap(Collection::stream)
                .filter(Objects::nonNull)
                .filter(n -> !DotName.OBJECT_NAME.equals(n))
                .filter(n -> !ignoredPackages.contains(n.packagePrefix()))
                .map(index::getClassByName)
                .filter(Objects::nonNull)
                .filter(ClassInfo::isInterface)
                .<List<ClassInfo>> mapMulti((ci, consumer) -> {
                    consumer.accept(List.of(ci));
                    consumer.accept(getParentInterfaces(index, ci, ignoredPackages));
                })
                .flatMap(Collection::stream)
                .toList();
    }

    private Set<DotName> getSecurityAnnotations(AuthorizationType[] authorizationTypes) {
        if (authorizationTypes == null || authorizationTypes.length == 0
                || authorizationTypes.length == AuthorizationType.values().length) {
            return allSecurityAnnotations;
        }
        Set<DotName> result = new HashSet<>();
        for (var authorizationType : authorizationTypes) {
            var securityAnnotations = authorizationTypeToSecurityAnnotations.get(authorizationType);
            if (securityAnnotations != null) {
                result.addAll(securityAnnotations);
            }
        }
        return result;
    }

    private boolean hasSecurityAnnotationDetectedByIndex(Declaration declaration, IndexView index) {
        if (declaration.declaredAnnotations().stream().anyMatch(this::isSecurityAnnotation)) {
            return true;
        }
        return declaration.declaredAnnotations().stream().anyMatch(ai -> isSecurityMetaAnnotation(ai, index));
    }

    private boolean hasSecurityAnnotationDetectedByIndex(Declaration declaration) {
        // this method does not consider meta-annotations
        return declaration.declaredAnnotations().stream().anyMatch(this::isSecurityAnnotation);
    }

    private Collection<AnnotationInstance> getSecurityAnnotations(MethodInfo methodInfo, IndexView index) {
        var securityAnnotations = new ArrayList<>(allSecurityAnnotations.stream()
                .map(sa -> methodInfo.declaredAnnotationsWithRepeatable(sa, index))
                .flatMap(Collection::stream)
                .toList());
        // meta-annotations like @CanWrite with @PermissionsAllowed("write")
        securityAnnotations.addAll(methodInfo.declaredAnnotations().stream()
                .filter(ai -> isSecurityMetaAnnotation(ai, index))
                .map(AnnotationInstance::name)
                .map(sa -> methodInfo.declaredAnnotationsWithRepeatable(sa, index))
                .flatMap(Collection::stream)
                .toList());
        if (securityAnnotations.isEmpty()) {
            // there are no method-level security annotations, so try inherited class-level security annotations instead
            securityAnnotations.addAll(allSecurityAnnotations.stream()
                    .map(sa -> methodInfo.declaringClass().declaredAnnotationsWithRepeatable(sa, index))
                    .flatMap(Collection::stream)
                    .toList());
            securityAnnotations.addAll(methodInfo.declaringClass().declaredAnnotations().stream()
                    .filter(ai -> isSecurityMetaAnnotation(ai, index))
                    .map(AnnotationInstance::name)
                    .map(sa -> methodInfo.declaringClass().declaredAnnotationsWithRepeatable(sa, index))
                    .flatMap(Collection::stream)
                    .toList());
        }
        return Collections.unmodifiableCollection(securityAnnotations);
    }

    private boolean isSecurityAnnotation(AnnotationInstance ai) {
        return allSecurityAnnotations.contains(ai.name());
    }

    private boolean isSecurityMetaAnnotation(AnnotationInstance ai, IndexView index) {
        var annotationClass = index.getClassByName(ai.name());
        if (annotationClass != null) {
            // this does not consider repeatable annotations because we don't support them yet
            for (AnnotationInstance declaredAnnotation : annotationClass.declaredAnnotations()) {
                if (isSecurityAnnotation(declaredAnnotation)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static Set<DotName> getAllSecurityAnnotations(
            Map<AuthorizationType, Set<DotName>> authorizationTypeToSecurityAnnotations) {
        return authorizationTypeToSecurityAnnotations.values().stream()
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .collect(toSet());
    }

    final class SecurityTransformerImpl implements SecurityTransformer {

        private final AnnotationOverlay annotationOverlay;
        private final Collection<AnnotationTransformation> interfaceTransformations;
        private final Collection<DotName> possiblySecuredParentInterfaces;

        private SecurityTransformerImpl(AnnotationOverlay annotationOverlay,
                Collection<AnnotationTransformation> interfaceTransformations,
                Collection<DotName> possiblySecuredParentInterfaces) {
            this.annotationOverlay = annotationOverlay;
            this.interfaceTransformations = interfaceTransformations;
            this.possiblySecuredParentInterfaces = possiblySecuredParentInterfaces;
        }

        @Override
        public Collection<AnnotationInstance> getAnnotations(DotName securityAnnotationName) {
            return getAnnotations(securityAnnotationName, false);
        }

        @Override
        public Collection<AnnotationInstance> getAnnotationsWithRepeatable(DotName securityAnnotationName) {
            return getAnnotations(securityAnnotationName, true);
        }

        @Override
        public boolean hasSecurityAnnotation(AnnotationTarget annotationTarget, AuthorizationType... authorizationTypes) {
            return findFirstSecurityAnnotation(annotationTarget, authorizationTypes).isPresent();
        }

        @Override
        public boolean isSecurityAnnotation(AnnotationInstance annotationInstance, AuthorizationType... authorizationTypes) {
            if (authorizationTypes == null || authorizationTypes.length == 0) {
                authorizationTypes = AuthorizationType.values();
            }
            var securityAnnotationName = annotationInstance.name();
            for (var authorizationType : authorizationTypes) {
                var securityAnnotations = authorizationTypeToSecurityAnnotations.get(authorizationType);
                if (securityAnnotations != null && securityAnnotations.contains(securityAnnotationName)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean isSecurityAnnotation(Collection<AnnotationInstance> annotationInstances) {
            for (AnnotationInstance annotationInstance : annotationInstances) {
                if (isSecurityAnnotation(annotationInstance)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public Optional<AnnotationInstance> findFirstSecurityAnnotation(Collection<AnnotationInstance> annotationInstances) {
            for (AnnotationInstance annotationInstance : annotationInstances) {
                if (isSecurityAnnotation(annotationInstance)) {
                    return Optional.of(annotationInstance);
                }
            }
            return Optional.empty();
        }

        @Override
        public Optional<AnnotationInstance> findFirstSecurityAnnotation(AnnotationTarget annotationTarget,
                AuthorizationType... authorizationTypes) {
            return findFirstSecurityAnnotation(annotationTarget.asDeclaration(), getSecurityAnnotations(authorizationTypes));
        }

        @Override
        public Collection<AnnotationTransformation> getInterfaceTransformations() {
            return interfaceTransformations;
        }

        @Override
        public Collection<DotName> getSecurityAnnotationNames(AuthorizationType... authorizationTypes) {
            return getSecurityAnnotations(authorizationTypes);
        }

        private Optional<AnnotationInstance> findFirstSecurityAnnotation(Declaration declaration,
                Set<DotName> securityAnnotations) {
            for (AnnotationInstance instance : annotationOverlay.annotations(declaration)) {
                if (securityAnnotations.contains(instance.name())) {
                    return Optional.of(instance);
                }
            }
            return Optional.empty();
        }

        private boolean shouldCheckForSecurityAnnotations(ClassInfo ci, HashSet<String> checkedInterfaces) {
            return interfaceSecurityEnabled
                    && (isInterfaceWithTransformations.test(ci) || possiblySecuredParentInterfaces.contains(ci.name()))
                    && checkedInterfaces.add(ci.name().toString());
        }

        private Collection<AnnotationInstance> getImplementorsSecurityAnnotations(DotName securityAnnotationName,
                ClassInfo securedInterface, boolean repeatable) {
            Collection<AnnotationInstance> result = null;
            // secured interface implementations may have their security annotations added by the annotation
            // transformer which is not visible for the index, therefore we go over all the implementors and
            // collect for each secured method we must add its secured implementor method if it wasn't found
            // directly by the index, we leverage annotation transformations and find not indexed secured methods

            // this will go over all the implementation methods and catch all security annotations added by the transformer;
            // naturally it may happen that some method will be collected more than once, which is why we must store
            // method infos in a set
            List<ClassInfo> classesWithTransformedMethods = new ArrayList<>(
                    annotationOverlay.index().getAllKnownImplementations(securedInterface.name()));
            // the default methods of the secured interface may have their security annotations added by the annotation
            // transformer as well (when they are secured by the class-level security annotation of the interface)
            classesWithTransformedMethods.add(securedInterface);
            for (var implementation : classesWithTransformedMethods) {
                // we don't need to care about the class-level transformation annotations, because we only support method
                // security and all the interface class-level annotations are transformed to individual methods instead
                for (var implementationMethod : implementation.methods()) {
                    // for now, this will not consider meta-annotations on purpose, because ATM we handle them separately
                    if (hasSecurityAnnotationDetectedByIndex(implementationMethod)) {
                        // this annotation was indexed, therefore already collected
                        continue;
                    }
                    if (repeatable) {
                        var annotations = annotationOverlay
                                .annotationsWithRepeatable(implementationMethod, securityAnnotationName)
                                .stream()
                                .map(interfaceInstance -> AnnotationInstance.builder(interfaceInstance.name())
                                        .addAll(interfaceInstance.values())
                                        .buildWithTarget(implementationMethod))
                                .toList();
                        if (!annotations.isEmpty()) {
                            if (result == null) {
                                result = new HashSet<>();
                            }
                            result.addAll(annotations);
                        }
                    } else {
                        if (annotationOverlay.hasAnnotation(implementationMethod, securityAnnotationName)) {
                            if (result == null) {
                                result = new HashSet<>();
                            }
                            var interfaceInstance = annotationOverlay.annotation(implementationMethod, securityAnnotationName);
                            var implementationInstance = AnnotationInstance.builder(interfaceInstance.name())
                                    .addAll(interfaceInstance.values())
                                    .buildWithTarget(implementationMethod);
                            result.add(implementationInstance);
                        }
                    }
                }
            }
            return result;
        }

        private Collection<AnnotationInstance> getAnnotations(DotName securityAnnotationName, boolean repeatable) {
            final Collection<AnnotationInstance> indexedAnnotationInstances;
            if (repeatable) {
                indexedAnnotationInstances = annotationOverlay.index().getAnnotationsWithRepeatable(securityAnnotationName,
                        annotationOverlay.index());
            } else {
                indexedAnnotationInstances = annotationOverlay.index().getAnnotations(securityAnnotationName);
            }

            if (!interfaceSecurityEnabled || indexedAnnotationInstances.isEmpty()) {
                return indexedAnnotationInstances;
            }

            var checkedInterfaces = new HashSet<String>();
            Set<Map.Entry<MethodInfo, String>> implementorInstances = new HashSet<>();
            // add security annotation instances from interfaces direct implementors
            var result = new HashSet<>(indexedAnnotationInstances);
            for (var annotationInstance : indexedAnnotationInstances) {
                final ClassInfo declaringClass;
                if (annotationInstance.target().kind() == METHOD) {
                    declaringClass = annotationInstance.target().asMethod().declaringClass();
                } else if (annotationInstance.target().kind() == CLASS) {
                    declaringClass = annotationInstance.target().asClass();
                } else {
                    // illegal state - this shouldn't happen
                    continue;
                }
                if (shouldCheckForSecurityAnnotations(declaringClass, checkedInterfaces)) {
                    var implementorSecurityAnnotation = getImplementorsSecurityAnnotations(securityAnnotationName,
                            declaringClass, repeatable);
                    if (implementorSecurityAnnotation != null) {
                        for (AnnotationInstance implementorInstance : implementorSecurityAnnotation) {
                            // an implementation method is found once for each secured interface it implements,
                            // and each time with a different (but equal) target
                            if (implementorInstances.add(Map.entry(implementorInstance.target().asMethod(),
                                    implementorInstance.toString(false)))) {
                                result.add(implementorInstance);
                            }
                        }
                    }
                }
            }
            return Collections.unmodifiableCollection(result);
        }
    }

    private static String toString(MethodInfo method) {
        return method.declaringClass().name() + "#" + method.name();
    }
}
