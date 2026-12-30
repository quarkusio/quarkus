package io.quarkus.hibernate.orm.deployment;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;
import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListener;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.NamedNativeQuery;
import jakarta.persistence.NamedNativeStatement;
import jakarta.persistence.NamedQueries;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.NamedStatement;
import jakarta.persistence.NamedStoredProcedureQuery;
import jakarta.persistence.PrePersist;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.SqlResultSetMapping;
import jakarta.persistence.TableGenerator;
import jakarta.persistence.spi.Discoverable;

import org.hibernate.annotations.CompositeTypeRegistration;
import org.hibernate.annotations.ConverterRegistration;
import org.hibernate.annotations.EmbeddableInstantiatorRegistration;
import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.JavaTypeRegistration;
import org.hibernate.annotations.JdbcTypeRegistration;
import org.hibernate.annotations.TypeRegistration;
import org.hibernate.metamodel.spi.EmbeddableInstantiator;
import org.hibernate.type.descriptor.java.StringJavaType;
import org.hibernate.type.descriptor.jdbc.VarcharJdbcType;
import org.hibernate.usertype.CompositeUserType;
import org.hibernate.usertype.UserType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.hibernate.orm.deployment.discoverable.CustomDiscoverablePackageAnnotation;
import io.quarkus.hibernate.orm.deployment.model.JpaJandexScavenger;
import io.quarkus.hibernate.orm.deployment.model.JpaModelPersistenceUnitContributionBuildItem;
import io.quarkus.hibernate.orm.discoverable.DiscoverableTestUtils;

/**
 * Tests that {@link JpaJandexScavenger} collects every program element bearing a discoverable annotation,
 * i.e. an annotation meta-annotated with {@link Discoverable} (Jakarta Persistence 4),
 * so that it gets passed to Hibernate ORM.
 * <p>
 * Every holder class below bears exactly one discoverable annotation
 * (or several instances of one repeatable discoverable annotation, which javac stores in the container annotation),
 * so that each test proves discovery through that specific annotation.
 * <p>
 * The index used in these tests only contains the application classes, and not the annotation types
 * from the Jakarta Persistence or Hibernate ORM JARs, because that is what happens in real applications:
 * library JARs are not indexed.
 * <p>
 * {@link #everyDiscoverableAnnotationInLibrariesHasAHolder()} ensures that new discoverable annotations
 * introduced by a Jakarta Persistence or Hibernate ORM upgrade get a holder class (and thus a test) here.
 */
public class JpaJandexScavengerDiscoverableTest {

    private static final String LIST_SEMANTICS_PACKAGE = "io.quarkus.hibernate.orm.deployment.discoverable.listsemantics";
    private static final String CUSTOM_DISCOVERABLE_PACKAGE = "io.quarkus.hibernate.orm.deployment.discoverable.custompackage";

    // ---------------------------------------------------------------------------------------------------------------
    // Holders for Jakarta Persistence discoverable annotations

    @Entity
    static class EntityHolder {
        @Id
        long id;
    }

    @Embeddable
    static class EmbeddableHolder {
        String value;
    }

    @MappedSuperclass
    static class MappedSuperclassHolder {
        @Id
        long id;
    }

    @Converter
    static class ConverterHolder implements AttributeConverter<String, String> {
        @Override
        public String convertToDatabaseColumn(String attribute) {
            return attribute;
        }

        @Override
        public String convertToEntityAttribute(String dbData) {
            return dbData;
        }
    }

    @EntityListener
    static class EntityListenerHolder {
        @PrePersist
        void prePersist(Object entity) {
        }
    }

    @EntityListeners(EntityListenerHolder.class)
    static class EntityListenersHolder {
    }

    @NamedQuery(name = "JpaNamedQueryHolder", query = "select e from EntityHolder e")
    static class JpaNamedQueryHolder {
    }

    // Repeated annotations are stored by javac in the container annotation, here @NamedQueries.
    @NamedQuery(name = "JpaNamedQueriesHolder1", query = "select e from EntityHolder e")
    @NamedQuery(name = "JpaNamedQueriesHolder2", query = "select e from EntityHolder e")
    static class JpaNamedQueriesHolder {
    }

    @NamedNativeQuery(name = "JpaNamedNativeQueryHolder", query = "select 1")
    static class JpaNamedNativeQueryHolder {
    }

    @NamedNativeQuery(name = "JpaNamedNativeQueriesHolder1", query = "select 1")
    @NamedNativeQuery(name = "JpaNamedNativeQueriesHolder2", query = "select 1")
    static class JpaNamedNativeQueriesHolder {
    }

    @NamedStatement(name = "JpaNamedStatementHolder", statement = "delete from EntityHolder")
    static class JpaNamedStatementHolder {
    }

    @NamedStatement(name = "JpaNamedStatementsHolder1", statement = "delete from EntityHolder")
    @NamedStatement(name = "JpaNamedStatementsHolder2", statement = "delete from EntityHolder")
    static class JpaNamedStatementsHolder {
    }

    @NamedNativeStatement(name = "JpaNamedNativeStatementHolder", statement = "delete from EntityHolder")
    static class JpaNamedNativeStatementHolder {
    }

    @NamedNativeStatement(name = "JpaNamedNativeStatementsHolder1", statement = "delete from EntityHolder")
    @NamedNativeStatement(name = "JpaNamedNativeStatementsHolder2", statement = "delete from EntityHolder")
    static class JpaNamedNativeStatementsHolder {
    }

    @NamedStoredProcedureQuery(name = "JpaNamedStoredProcedureQueryHolder", procedureName = "proc")
    static class JpaNamedStoredProcedureQueryHolder {
    }

    @NamedStoredProcedureQuery(name = "JpaNamedStoredProcedureQueriesHolder1", procedureName = "proc")
    @NamedStoredProcedureQuery(name = "JpaNamedStoredProcedureQueriesHolder2", procedureName = "proc")
    static class JpaNamedStoredProcedureQueriesHolder {
    }

    @SqlResultSetMapping(name = "JpaSqlResultSetMappingHolder")
    static class JpaSqlResultSetMappingHolder {
    }

    @SqlResultSetMapping(name = "JpaSqlResultSetMappingsHolder1")
    @SqlResultSetMapping(name = "JpaSqlResultSetMappingsHolder2")
    static class JpaSqlResultSetMappingsHolder {
    }

    @SequenceGenerator(name = "JpaSequenceGeneratorHolder")
    static class JpaSequenceGeneratorHolder {
    }

    // The container annotation, @SequenceGenerators, is NOT itself discoverable,
    // but the element is still annotated with the (repeatable) discoverable annotation @SequenceGenerator.
    @SequenceGenerator(name = "JpaRepeatedSequenceGeneratorHolder1")
    @SequenceGenerator(name = "JpaRepeatedSequenceGeneratorHolder2")
    static class JpaRepeatedSequenceGeneratorHolder {
    }

    @TableGenerator(name = "JpaTableGeneratorHolder")
    static class JpaTableGeneratorHolder {
    }

    // The container annotation, @TableGenerators, is NOT itself discoverable,
    // but the element is still annotated with the (repeatable) discoverable annotation @TableGenerator.
    @TableGenerator(name = "JpaRepeatedTableGeneratorHolder1")
    @TableGenerator(name = "JpaRepeatedTableGeneratorHolder2")
    static class JpaRepeatedTableGeneratorHolder {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Holders for Hibernate ORM discoverable annotations

    @org.hibernate.annotations.NamedQuery(name = "HibernateNamedQueryHolder", query = "from EntityHolder")
    static class HibernateNamedQueryHolder {
    }

    @org.hibernate.annotations.NamedQuery(name = "HibernateNamedQueriesHolder1", query = "from EntityHolder")
    @org.hibernate.annotations.NamedQuery(name = "HibernateNamedQueriesHolder2", query = "from EntityHolder")
    static class HibernateNamedQueriesHolder {
    }

    @org.hibernate.annotations.NamedNativeQuery(name = "HibernateNamedNativeQueryHolder", query = "select 1")
    static class HibernateNamedNativeQueryHolder {
    }

    @org.hibernate.annotations.NamedNativeQuery(name = "HibernateNamedNativeQueriesHolder1", query = "select 1")
    @org.hibernate.annotations.NamedNativeQuery(name = "HibernateNamedNativeQueriesHolder2", query = "select 1")
    static class HibernateNamedNativeQueriesHolder {
    }

    @org.hibernate.annotations.NamedEntityGraph(root = EntityHolder.class, name = "HibernateNamedEntityGraphHolder", graph = "id")
    static class HibernateNamedEntityGraphHolder {
    }

    @org.hibernate.annotations.NamedEntityGraph(root = EntityHolder.class, name = "HibernateNamedEntityGraphsHolder1", graph = "id")
    @org.hibernate.annotations.NamedEntityGraph(root = EntityHolder.class, name = "HibernateNamedEntityGraphsHolder2", graph = "id")
    static class HibernateNamedEntityGraphsHolder {
    }

    @JavaTypeRegistration(javaType = String.class, descriptorClass = StringJavaType.class)
    static class JavaTypeRegistrationHolder {
    }

    @JavaTypeRegistration(javaType = String.class, descriptorClass = StringJavaType.class)
    @JavaTypeRegistration(javaType = CharSequence.class, descriptorClass = StringJavaType.class)
    static class JavaTypeRegistrationsHolder {
    }

    @JdbcTypeRegistration(VarcharJdbcType.class)
    static class JdbcTypeRegistrationHolder {
    }

    @JdbcTypeRegistration(value = VarcharJdbcType.class, registrationCode = 20_001)
    @JdbcTypeRegistration(value = VarcharJdbcType.class, registrationCode = 20_002)
    static class JdbcTypeRegistrationsHolder {
    }

    // Deliberately NOT annotated with @Converter: it is registered through @ConverterRegistration
    static class RegisteredConverter implements AttributeConverter<String, String> {
        @Override
        public String convertToDatabaseColumn(String attribute) {
            return attribute;
        }

        @Override
        public String convertToEntityAttribute(String dbData) {
            return dbData;
        }
    }

    @ConverterRegistration(converter = RegisteredConverter.class)
    static class ConverterRegistrationHolder {
    }

    @ConverterRegistration(converter = RegisteredConverter.class, domainType = String.class)
    @ConverterRegistration(converter = RegisteredConverter.class, domainType = CharSequence.class)
    static class ConverterRegistrationsHolder {
    }

    abstract static class SomeCompositeUserType implements CompositeUserType<Object> {
    }

    @CompositeTypeRegistration(embeddableClass = Object.class, userType = SomeCompositeUserType.class)
    static class CompositeTypeRegistrationHolder {
    }

    @CompositeTypeRegistration(embeddableClass = Object.class, userType = SomeCompositeUserType.class)
    @CompositeTypeRegistration(embeddableClass = Number.class, userType = SomeCompositeUserType.class)
    static class CompositeTypeRegistrationsHolder {
    }

    abstract static class SomeEmbeddableInstantiator implements EmbeddableInstantiator {
    }

    @EmbeddableInstantiatorRegistration(embeddableClass = Object.class, instantiator = SomeEmbeddableInstantiator.class)
    static class EmbeddableInstantiatorRegistrationHolder {
    }

    @EmbeddableInstantiatorRegistration(embeddableClass = Object.class, instantiator = SomeEmbeddableInstantiator.class)
    @EmbeddableInstantiatorRegistration(embeddableClass = Number.class, instantiator = SomeEmbeddableInstantiator.class)
    static class EmbeddableInstantiatorRegistrationsHolder {
    }

    abstract static class SomeUserType implements UserType<Object> {
    }

    @TypeRegistration(basicClass = Object.class, userType = SomeUserType.class)
    static class TypeRegistrationHolder {
    }

    @TypeRegistration(basicClass = Object.class, userType = SomeUserType.class)
    @TypeRegistration(basicClass = Number.class, userType = SomeUserType.class)
    static class TypeRegistrationsHolder {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // User-defined discoverable annotation

    @Discoverable
    @Retention(RUNTIME)
    @Target(TYPE)
    @Repeatable(CustomMarkers.class)
    @interface CustomDiscoverable {
    }

    @Retention(RUNTIME)
    @Target(TYPE)
    @interface CustomMarkers {
        CustomDiscoverable[] value() default {};
    }

    @CustomMarkers
    static class EmptyCustomContainer {
    }

    @CustomDiscoverable
    @CustomDiscoverable
    static class RepeatedCustomMarker {
    }

    @NamedQueries({})
    static class IndependentlyDiscoverableContainer {
    }

    @CustomDiscoverable
    static class CustomDiscoverableHolder {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Classes that must NOT be discovered

    static class NotAnnotated {
    }

    // @FilterDef is a Hibernate ORM annotation, but it is not discoverable
    @FilterDef(name = "NonDiscoverableAnnotationHolder")
    static class NonDiscoverableAnnotationHolder {
    }

    static class DiscoverableAnnotationOnFieldOnly {
        // Only annotated types are discoverable: an annotated field does not make its declaring class discoverable
        @SequenceGenerator(name = "DiscoverableAnnotationOnFieldOnly")
        long id;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tests

    static List<Class<?>> typeHoldersForLibraryAnnotations() {
        return List.of(
                // Jakarta Persistence
                EntityHolder.class,
                EmbeddableHolder.class,
                MappedSuperclassHolder.class,
                ConverterHolder.class,
                EntityListenerHolder.class,
                EntityListenersHolder.class,
                JpaNamedQueryHolder.class,
                JpaNamedQueriesHolder.class,
                JpaNamedNativeQueryHolder.class,
                JpaNamedNativeQueriesHolder.class,
                JpaNamedStatementHolder.class,
                JpaNamedStatementsHolder.class,
                JpaNamedNativeStatementHolder.class,
                JpaNamedNativeStatementsHolder.class,
                JpaNamedStoredProcedureQueryHolder.class,
                JpaNamedStoredProcedureQueriesHolder.class,
                JpaSqlResultSetMappingHolder.class,
                JpaSqlResultSetMappingsHolder.class,
                JpaSequenceGeneratorHolder.class,
                JpaRepeatedSequenceGeneratorHolder.class,
                JpaTableGeneratorHolder.class,
                JpaRepeatedTableGeneratorHolder.class,
                // Hibernate ORM
                HibernateNamedQueryHolder.class,
                HibernateNamedQueriesHolder.class,
                HibernateNamedNativeQueryHolder.class,
                HibernateNamedNativeQueriesHolder.class,
                HibernateNamedEntityGraphHolder.class,
                HibernateNamedEntityGraphsHolder.class,
                JavaTypeRegistrationHolder.class,
                JavaTypeRegistrationsHolder.class,
                JdbcTypeRegistrationHolder.class,
                JdbcTypeRegistrationsHolder.class,
                ConverterRegistrationHolder.class,
                ConverterRegistrationsHolder.class,
                CompositeTypeRegistrationHolder.class,
                CompositeTypeRegistrationsHolder.class,
                EmbeddableInstantiatorRegistrationHolder.class,
                EmbeddableInstantiatorRegistrationsHolder.class,
                TypeRegistrationHolder.class,
                TypeRegistrationsHolder.class);
    }

    static Stream<Class<?>> typeHolders() {
        return Stream.concat(typeHoldersForLibraryAnnotations().stream(), Stream.of(CustomDiscoverableHolder.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("typeHoldersForLibraryAnnotations")
    void typeWithLibraryDiscoverableAnnotationIsCollected(Class<?> holder) throws Exception {
        JpaModelBuildItem model = runScavenger(Index.of(holder));

        assertThat(model.getAllModelClassNames()).contains(holder.getName());
    }

    @Test
    void typeWithCustomDiscoverableAnnotationIsCollected() throws Exception {
        // The custom annotation type is part of the application, so it is in the index
        JpaModelBuildItem model = runScavenger(Index.of(CustomDiscoverable.class, CustomDiscoverableHolder.class));

        assertThat(model.getAllModelClassNames()).contains(CustomDiscoverableHolder.class.getName());
    }

    @Test
    void packageWithLibraryDiscoverableAnnotationIsCollected() throws Exception {
        JpaModelBuildItem model = runScavenger(Index.of(packageInfo(LIST_SEMANTICS_PACKAGE)));

        assertThat(model.getAllModelPackageNames()).contains(LIST_SEMANTICS_PACKAGE);
    }

    @Test
    void packageWithCustomDiscoverableAnnotationIsCollected() throws Exception {
        // The custom annotation type is part of the application, so it is in the index
        JpaModelBuildItem model = runScavenger(Index.of(CustomDiscoverablePackageAnnotation.class,
                packageInfo(CUSTOM_DISCOVERABLE_PACKAGE)));

        assertThat(model.getAllModelPackageNames()).contains(CUSTOM_DISCOVERABLE_PACKAGE);
    }

    @Test
    void repeatableDiscoveryChecksContainerContents() throws Exception {
        JpaModelBuildItem model = runScavenger(Index.of(CustomDiscoverable.class, CustomMarkers.class,
                EmptyCustomContainer.class, RepeatedCustomMarker.class, IndependentlyDiscoverableContainer.class));
        assertThat(model.getAllModelClassNames())
                .contains(RepeatedCustomMarker.class.getName(), IndependentlyDiscoverableContainer.class.getName())
                .doesNotContain(EmptyCustomContainer.class.getName());
    }

    @Test
    void moduleDescriptorIsReportedByItsDeclaredName() throws Exception {
        var model = runScavenger(DiscoverableTestUtils.indexModule("acme.catalog"));
        assertThat(model.getAllModelModuleNames()).containsExactly("acme.catalog");
        assertThat(model.getAllModelClassNames()).isEmpty();
    }

    @Test
    void typeWithoutAnnotationIsNotCollected() throws Exception {
        JpaModelBuildItem model = runScavenger(Index.of(NotAnnotated.class));

        assertThat(model.getAllModelClassNames()).doesNotContain(NotAnnotated.class.getName());
    }

    @Test
    void typeWithNonDiscoverableAnnotationIsNotCollected() throws Exception {
        JpaModelBuildItem model = runScavenger(Index.of(NonDiscoverableAnnotationHolder.class));

        assertThat(model.getAllModelClassNames()).doesNotContain(NonDiscoverableAnnotationHolder.class.getName());
    }

    @Test
    void typeWithDiscoverableAnnotationOnFieldOnlyIsNotCollected() throws Exception {
        JpaModelBuildItem model = runScavenger(Index.of(DiscoverableAnnotationOnFieldOnly.class));

        assertThat(model.getAllModelClassNames()).doesNotContain(DiscoverableAnnotationOnFieldOnly.class.getName());
    }

    /**
     * Sanity check of the holders: each one must bear exactly one discoverable annotation,
     * otherwise a test could pass thanks to another annotation than the one it is supposed to cover.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("typeHolders")
    void holderBearsExactlyOneDiscoverableAnnotation(Class<?> holder) {
        assertThat(discoverableAnnotationTypesOn(holder)).hasSize(1);
    }

    /**
     * Ensures every discoverable annotation in the Jakarta Persistence and Hibernate ORM JARs is covered by a holder,
     * so that a Jakarta Persistence/Hibernate ORM upgrade introducing a new discoverable annotation
     * makes this test fail until a holder (and thus a test) is added above.
     */
    @Test
    void everyDiscoverableAnnotationInLibrariesHasAHolder() throws Exception {
        Set<DotName> covered = new TreeSet<>();
        List<Class<?>> holders = new ArrayList<>(typeHoldersForLibraryAnnotations());
        holders.add(packageInfo(LIST_SEMANTICS_PACKAGE));
        for (Class<?> holder : holders) {
            for (Annotation annotation : holder.getDeclaredAnnotations()) {
                covered.add(DotName.createSimple(annotation.annotationType().getName()));
            }
        }

        assertThat(covered)
                .as("Annotation types bearing @Discoverable in libraries must all be covered by a holder in this test")
                .containsAll(DiscoverableTestUtils.discoverableAnnotationsInLibraries());
    }

    private static Set<String> discoverableAnnotationTypesOn(Class<?> holder) {
        Set<String> result = new TreeSet<>();
        for (Annotation annotation : holder.getDeclaredAnnotations()) {
            Class<? extends Annotation> type = annotation.annotationType();
            if (type.isAnnotationPresent(Discoverable.class)) {
                result.add(type.getName());
                continue;
            }
            // Container of a repeatable discoverable annotation, e.g. @SequenceGenerators
            Class<?> containedType = repeatableContainedType(type);
            if (containedType != null && containedType.isAnnotationPresent(Discoverable.class)) {
                result.add(containedType.getName());
            }
        }
        return result;
    }

    private static Class<?> repeatableContainedType(Class<? extends Annotation> containerType) {
        try {
            Method value = containerType.getMethod("value");
            Class<?> returnType = value.getReturnType();
            return returnType.isArray() && returnType.getComponentType().isAnnotation()
                    ? returnType.getComponentType()
                    : null;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Class<?> packageInfo(String packageName) throws ClassNotFoundException {
        return Class.forName(packageName + ".package-info");
    }

    private static JpaModelBuildItem runScavenger(Index index) throws Exception {
        List<JpaModelPersistenceUnitContributionBuildItem> contributions = List.of(
                new JpaModelPersistenceUnitContributionBuildItem("default", null, Collections.emptySet(),
                        Collections.emptyList()));
        JpaJandexScavenger scavenger = new JpaJandexScavenger(
                new ArrayList<ReflectiveClassBuildItem>()::add,
                ignored -> {
                },
                contributions,
                index,
                Collections.emptySet());
        return scavenger.discoverModelAndRegisterForReflection();
    }
}
