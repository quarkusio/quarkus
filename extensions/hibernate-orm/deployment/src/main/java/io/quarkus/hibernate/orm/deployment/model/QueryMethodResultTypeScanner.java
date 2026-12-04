package io.quarkus.hibernate.orm.deployment.model;

import java.util.Set;
import java.util.TreeSet;

import jakarta.persistence.query.JakartaQuery;
import jakarta.persistence.query.NativeQuery;

import org.hibernate.annotations.processing.Find;
import org.hibernate.annotations.processing.HQL;
import org.hibernate.annotations.processing.SQL;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget.Kind;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.Type;

/**
 * Finds the types returned by type-safe query methods (Hibernate {@code @HQL}, {@code @SQL}, {@code @Find}, and the
 * Jakarta Data/Persistence query annotations), such as projection records.
 * <p>
 * Hibernate instantiates these types reflectively by looking up a matching constructor, so they must be registered
 * for reflection in native images.
 * <p>
 * Methods are found by their annotations alone: the declaring interface does not need to be annotated with
 * {@code @Repository}, since that annotation is optional (e.g. in Quarkus Data).
 */
final class QueryMethodResultTypeScanner {

    private QueryMethodResultTypeScanner() {
    }

    /**
     * Annotations on methods which can return arbitrary (projection) types.
     * Delete/Insert/Save/Update return entities, or void/int/boolean.
     */
    private static final Set<DotName> QUERY_METHOD_ANNOTATIONS = Set.of(
            DotName.createSimple(JakartaQuery.class),
            DotName.createSimple(NativeQuery.class),
            DotName.createSimple(Find.class),
            DotName.createSimple(HQL.class),
            DotName.createSimple(SQL.class),
            // Jakarta Data is not a dependency of this module
            DotName.createSimple("jakarta.data.repository.Query"),
            DotName.createSimple("jakarta.data.repository.Find"));

    private static final String[] IGNORED_PACKAGE_PREFIXES = { "java.", "javax.", "jakarta.", "org.hibernate.",
            "io.smallrye.mutiny." };

    /**
     * @return the names of the classes (that are in the index) returned by query methods, including as generic
     *         type arguments. This may include JPA model classes, which callers are expected to exclude.
     */
    static Set<String> collectResultTypes(IndexView index) {
        Set<String> types = new TreeSet<>();
        for (DotName annotation : QUERY_METHOD_ANNOTATIONS) {
            for (AnnotationInstance instance : index.getAnnotations(annotation)) {
                if (instance.target().kind() == Kind.METHOD) {
                    collectTypes(index, instance.target().asMethod().returnType(), types);
                }
            }
        }
        return types;
    }

    private static void collectTypes(IndexView index, Type type, Set<String> result) {
        switch (type.kind()) {
            case CLASS -> addIfApplicable(index, type.name(), result);
            case PARAMETERIZED_TYPE -> {
                addIfApplicable(index, type.name(), result);
                for (Type argument : type.asParameterizedType().arguments()) {
                    collectTypes(index, argument, result);
                }
            }
            case ARRAY -> collectTypes(index, type.asArrayType().constituent(), result);
            case WILDCARD_TYPE -> {
                Type extendsBound = type.asWildcardType().extendsBound();
                if (extendsBound != null) {
                    collectTypes(index, extendsBound, result);
                }
                Type superBound = type.asWildcardType().superBound();
                if (superBound != null) {
                    collectTypes(index, superBound, result);
                }
            }
            default -> {
                // primitives, void, type variables: nothing to register
            }
        }
    }

    private static void addIfApplicable(IndexView index, DotName name, Set<String> result) {
        String className = name.toString();
        for (String prefix : IGNORED_PACKAGE_PREFIXES) {
            if (className.startsWith(prefix)) {
                return;
            }
        }
        ClassInfo clazz = index.getClassByName(name);
        // Only classes we can see; interfaces cannot be instantiated.
        if (clazz == null || clazz.isInterface()) {
            return;
        }
        result.add(className);
    }
}
