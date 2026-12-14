package io.quarkus.data.hibernate.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.data.hibernate.blocking.BlockingDataQuery;
import io.quarkus.data.hibernate.deployment.QuarkusDataHibernateProcessor;
import io.quarkus.test.QuarkusExtensionTest;

public class AttributeMetamodelTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    // the marker written by quarkus-data-processor, checked at build time
                    .addAsResource(QuarkusDataHibernateProcessor.PROCESSOR_MARKER)
                    .addAsResource("application-test.properties", "application.properties")
                    .addClasses(MyEntity.class, MyEntity_.class, _MyEntity.class,
                            MyEntity.ManagedBlockingQueries.class,
                            _MyEntity._ManagedBlockingQueries.class));

    @Inject
    MyEntity.ManagedBlockingQueries repo;

    @Transactional
    void setup() {
        repo.deleteAll();

        MyEntity entity1 = new MyEntity();
        entity1.foo = "alpha";
        entity1.bar = "one";
        entity1.persist();

        MyEntity entity2 = new MyEntity();
        entity2.foo = "beta";
        entity2.bar = "two";
        entity2.persist();

        MyEntity entity3 = new MyEntity();
        entity3.foo = "alpha";
        entity3.bar = "three";
        entity3.persist();

        MyEntity entity4 = new MyEntity();
        entity4.foo = null;
        entity4.bar = "four";
        entity4.persist();
    }

    @Transactional
    void testFindWithJakartaDataAttribute() {
        BlockingDataQuery<MyEntity> query = repo.find(_MyEntity.foo, "alpha");
        List<MyEntity> results = query.list();
        assertThat(results).hasSize(2);
        assertThat(results).extracting(e -> e.foo).containsOnly("alpha");
    }

    @Transactional
    void testFindWithJpaAttributeStillWorks() {
        BlockingDataQuery<MyEntity> query = repo.find(MyEntity_.FOO, "alpha");
        List<MyEntity> results = query.list();
        assertThat(results).hasSize(2);
        assertThat(results).extracting(e -> e.foo).containsOnly("alpha");
    }

    @Transactional
    void testListWithJakartaDataAttribute() {
        List<MyEntity> results = repo.list(_MyEntity.foo, "beta");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).foo).isEqualTo("beta");
        assertThat(results.get(0).bar).isEqualTo("two");
    }

    @Transactional
    void testListWithJpaAttributeStillWorks() {
        List<MyEntity> results = repo.list(MyEntity_.FOO, "beta");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).foo).isEqualTo("beta");
    }

    @Transactional
    void testStreamWithJakartaDataAttribute() {
        List<MyEntity> results;
        try (Stream<MyEntity> stream = repo.stream(_MyEntity.foo, "alpha")) {
            results = stream.collect(Collectors.toList());
        }
        assertThat(results).hasSize(2);
        assertThat(results).extracting(e -> e.foo).containsOnly("alpha");
    }

    @Transactional
    void testCountWithJakartaDataAttribute() {
        Long count = repo.count(_MyEntity.foo, "alpha");
        assertThat(count).isEqualTo(2L);
    }

    @Transactional
    void testCountWithJpaAttributeStillWorks() {
        Long count = repo.count(MyEntity_.FOO, "alpha");
        assertThat(count).isEqualTo(2L);
    }

    @Transactional
    void testCountNoResults() {
        Long count = repo.count(_MyEntity.foo, "nonexistent");
        assertThat(count).isEqualTo(0L);
    }

    @Transactional
    void testDeleteWithJakartaDataAttribute() {
        long deleted = repo.delete(_MyEntity.foo, "beta");
        assertThat(deleted).isEqualTo(1L);
        assertThat(repo.count()).isEqualTo(3L);
    }

    @Transactional
    void testDeleteWithJpaAttributeStillWorks() {
        long deleted = repo.delete(MyEntity_.FOO, "alpha");
        assertThat(deleted).isEqualTo(2L);
        assertThat(repo.count()).isEqualTo(2L);
    }

    @Transactional
    void testDeleteNoMatches() {
        long deleted = repo.delete(_MyEntity.foo, "nonexistent");
        assertThat(deleted).isEqualTo(0L);
        assertThat(repo.count()).isEqualTo(4L);
    }

    @Transactional
    void testMultipleOperationsOnSameAttribute() {
        Long initialCount = repo.count(_MyEntity.foo, "alpha");
        assertThat(initialCount).isEqualTo(2L);

        List<MyEntity> results = repo.list(_MyEntity.foo, "alpha");
        assertThat(results).hasSize(2);

        long deleted = repo.delete(_MyEntity.bar, "one");
        assertThat(deleted).isEqualTo(1L);

        Long finalCount = repo.count(_MyEntity.foo, "alpha");
        assertThat(finalCount).isEqualTo(1L);
    }

    @Transactional
    void cleanup() {
        repo.deleteAll();
    }

    @Test
    void testJakartaDataMetamodelSupport() {
        setup();
        testFindWithJakartaDataAttribute();
        testFindWithJpaAttributeStillWorks();
        testListWithJakartaDataAttribute();
        testListWithJpaAttributeStillWorks();
        testStreamWithJakartaDataAttribute();
        testCountWithJakartaDataAttribute();
        testCountWithJpaAttributeStillWorks();
        testCountNoResults();
        testDeleteWithJakartaDataAttribute();
        cleanup();

        setup();
        testDeleteWithJpaAttributeStillWorks();
        cleanup();

        setup();
        testDeleteNoMatches();
        testMultipleOperationsOnSameAttribute();
        cleanup();
    }
}
