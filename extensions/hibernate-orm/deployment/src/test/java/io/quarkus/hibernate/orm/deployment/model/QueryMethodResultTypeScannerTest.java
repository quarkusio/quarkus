package io.quarkus.hibernate.orm.deployment.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import org.hibernate.annotations.processing.Find;
import org.hibernate.annotations.processing.HQL;
import org.hibernate.annotations.processing.SQL;
import org.jboss.jandex.Index;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.Test;

import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;

class QueryMethodResultTypeScannerTest {

    @Test
    void findsResultTypesOfQueryMethodsOnInterfacesWithoutRepositoryAnnotation() throws IOException {
        Index index = index(Queries.class, Summary.class, Detail.class, Nested.class, Ignored.class, SomeEntity.class);

        // Entities are filtered out later, by the scavenger, using the JPA model.
        assertThat(QueryMethodResultTypeScanner.collectResultTypes(index))
                .containsExactlyInAnyOrder(Summary.class.getName(), Detail.class.getName(), Nested.class.getName(),
                        SomeEntity.class.getName());
    }

    @Test
    void findsResultTypesInWildcardBounds() throws IOException {
        Index index = index(Wildcards.class, Upper.class, Lower.class);

        assertThat(QueryMethodResultTypeScanner.collectResultTypes(index))
                .containsExactlyInAnyOrder(Upper.class.getName(), Lower.class.getName());
    }

    @Test
    void findsNothingWithoutQueryMethods() throws IOException {
        assertThat(QueryMethodResultTypeScanner.collectResultTypes(index(Summary.class))).isEmpty();
    }

    @Test
    void scavengerRegistersConstructorsOfResultTypesExceptJpaModelClasses() throws Exception {
        Index index = index(Queries.class, Summary.class, Detail.class, Nested.class, Ignored.class, SomeEntity.class);
        List<ReflectiveClassBuildItem> reflective = new ArrayList<>();

        JpaJandexScavenger scavenger = new JpaJandexScavenger(reflective::add, item -> {
        }, List.of(new JpaModelPersistenceUnitContributionBuildItem("default", null, Collections.emptySet(),
                Collections.emptyList())), index, Collections.emptySet());
        scavenger.buildModelFromCollector(scavenger.collectModel());

        List<ReflectiveClassBuildItem> constructorsOnly = reflective.stream()
                .filter(item -> item.isConstructors() && !item.isMethods() && !item.isFields())
                .filter(item -> item.getClassNames().contains(Summary.class.getName()))
                .toList();
        assertThat(constructorsOnly).hasSize(1);
        assertThat(constructorsOnly.get(0).getClassNames())
                .containsExactlyInAnyOrder(Summary.class.getName(), Detail.class.getName(), Nested.class.getName());
    }

    private static Index index(Class<?>... classes) throws IOException {
        Indexer indexer = new Indexer();
        for (Class<?> clazz : classes) {
            indexer.indexClass(clazz);
        }
        return indexer.complete();
    }

    // Deliberately not annotated with @Repository: that annotation is optional in Quarkus Data.
    public interface Queries {
        @HQL("select id, title from SomeEntity")
        List<Summary> list();

        @Find
        Optional<Detail> find(String id);

        @SQL("select 1")
        Stream<Nested[]> nested();

        @HQL("from SomeEntity")
        List<SomeEntity> entities();

        @HQL("select count(*) from SomeEntity")
        long count();

        // not a query method
        Ignored notAQuery();
    }

    public interface Wildcards {
        @HQL("select id from SomeEntity")
        List<? extends Upper> upper();

        @HQL("select id from SomeEntity")
        List<? super Lower> lower();

        @HQL("select id from SomeEntity")
        List<?> unbounded();
    }

    public record Upper(Long id) {
    }

    public record Lower(Long id) {
    }

    public record Summary(Long id, String title) {
    }

    public record Detail(Long id) {
    }

    public record Nested(Long id) {
    }

    public record Ignored(Long id) {
    }

    @Entity
    public static class SomeEntity {
        @Id
        Long id;
    }
}
