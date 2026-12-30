package io.quarkus.data.hibernate.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import jakarta.data.Order;
import jakarta.data.restrict.Restrict;
import jakarta.data.restrict.Restriction;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.data.hibernate.blocking.BlockingDataQuery;
import io.quarkus.data.hibernate.deployment.QuarkusDataHibernateProcessor;
import io.quarkus.data.hibernate.reactive.ReactiveDataQuery;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.vertx.RunOnVertxContext;
import io.quarkus.test.vertx.UniAsserter;
import io.smallrye.mutiny.Uni;

/**
 * Tests {@code find}, {@code list}, {@code count} and {@code delete} with a
 * {@link jakarta.data.restrict.Restriction} on managed and stateless repositories, blocking and reactive,
 * including sorting and paging on the result of {@code find}.
 * <p>
 * We do not test every kind of restriction, since this is covered by Hibernate ORM.
 */
public class RestrictionTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addAsResource(QuarkusDataHibernateProcessor.PROCESSOR_MARKER)
                    .addAsResource("application-test.properties", "application.properties")
                    .addClasses(RestrictionEntity.class, RestrictionEntity_.class, _RestrictionEntity.class,
                            _RestrictionEntity._ManagedBlockingRepo.class,
                            _RestrictionEntity._StatelessBlockingRepo.class,
                            _RestrictionEntity._ManagedReactiveRepo.class,
                            _RestrictionEntity._StatelessReactiveRepo.class));

    @Inject
    RestrictionEntity.ManagedBlockingRepo managedBlocking;

    @Inject
    RestrictionEntity.StatelessBlockingRepo statelessBlocking;

    @Inject
    RestrictionEntity.ManagedReactiveRepo managedReactive;

    @Inject
    RestrictionEntity.StatelessReactiveRepo statelessReactive;

    private static RestrictionEntity entity(String name, int age, String color) {
        RestrictionEntity entity = new RestrictionEntity();
        entity.name = name;
        entity.age = age;
        entity.color = color;
        return entity;
    }

    // Fluffy(3, white), Shadow(5, black), Whiskers(2, white), Tiger(7, orange)
    private static List<RestrictionEntity> testData() {
        return List.of(entity("Fluffy", 3, "white"), entity("Shadow", 5, "black"), entity("Whiskers", 2, "white"),
                entity("Tiger", 7, "orange"));
    }

    // ===== Blocking =====

    @Transactional
    void createTestDataBlocking() {
        managedBlocking.deleteAll();
        for (RestrictionEntity entity : testData()) {
            managedBlocking.persist(entity);
        }
        managedBlocking.flush();
    }

    @Transactional
    void testManagedBlockingQueries() {
        assertThat(managedBlocking.find(_RestrictionEntity.color.equalTo("black")).list())
                .extracting(e -> e.name).containsExactly("Shadow");
        assertThat(managedBlocking.list(_RestrictionEntity.color.equalTo("white")))
                .extracting(e -> e.name).containsExactlyInAnyOrder("Fluffy", "Whiskers");
        assertThat(managedBlocking.count(_RestrictionEntity.age.lessThan(4))).isEqualTo(2);

        Restriction<RestrictionEntity> complex = Restrict.all(
                _RestrictionEntity.color.equalTo("white"),
                _RestrictionEntity.age.greaterThan(2));
        assertThat(managedBlocking.list(complex)).extracting(e -> e.name).containsExactly("Fluffy");
    }

    @Transactional
    void testStatelessBlockingQueries() {
        assertThat(statelessBlocking.find(_RestrictionEntity.color.equalTo("black")).list())
                .extracting(e -> e.name).containsExactly("Shadow");
        assertThat(statelessBlocking.list(_RestrictionEntity.color.equalTo("white")))
                .extracting(e -> e.name).containsExactlyInAnyOrder("Fluffy", "Whiskers");
        assertThat(statelessBlocking.count(_RestrictionEntity.age.lessThan(4))).isEqualTo(2);
    }

    @Transactional
    void testManagedBlockingPagingAndSorting() {
        assertThat(managedBlocking.find(_RestrictionEntity.age.greaterThan(1))
                .sort(Order.by(_RestrictionEntity.name.asc()))
                .pages().page(0, 2).list())
                .extracting(e -> e.name).containsExactly("Fluffy", "Shadow");
        assertThat(managedBlocking.find(_RestrictionEntity.age.greaterThan(1))
                .sort(Order.by(_RestrictionEntity.name.desc()))
                .pages().page(1, 2).list())
                .extracting(e -> e.name).containsExactly("Shadow", "Fluffy");
        // count() must ignore the current page: 4 entities in 2 pages of 2
        BlockingDataQuery<RestrictionEntity> query = managedBlocking.find(_RestrictionEntity.age.greaterThan(1));
        query.pages().page(0, 2);
        assertThat(query.pages().count()).isEqualTo(2L);
        assertThat(query.count()).isEqualTo(4L);
    }

    @Transactional
    void testStatelessBlockingPagingAndSorting() {
        assertThat(statelessBlocking.find(_RestrictionEntity.age.greaterThan(1))
                .sort(Order.by(_RestrictionEntity.name.asc()))
                .pages().page(0, 2).list())
                .extracting(e -> e.name).containsExactly("Fluffy", "Shadow");
        BlockingDataQuery<RestrictionEntity> query = statelessBlocking.find(_RestrictionEntity.age.greaterThan(1));
        query.pages().page(0, 2);
        assertThat(query.pages().count()).isEqualTo(2L);
        assertThat(query.count()).isEqualTo(4L);
    }

    @Transactional
    void testBlockingCursorPaging() {
        BlockingDataQuery<RestrictionEntity> query = managedBlocking.find(_RestrictionEntity.age.greaterThan(1))
                .sort(Order.by(_RestrictionEntity.name.asc()));
        assertThat(query.pages().cursor(0, 2).list()).extracting(e -> e.name).containsExactly("Fluffy", "Shadow");
        assertThat(query.pages().hasNext()).isTrue();
        assertThat(query.pages().next().list()).extracting(e -> e.name).containsExactly("Tiger", "Whiskers");
        assertThat(query.pages().hasNext()).isFalse();
    }

    @Transactional
    void testBlockingNullRestriction() {
        assertThatThrownBy(() -> managedBlocking.find((Restriction<RestrictionEntity>) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("restriction cannot be null");
        assertThatThrownBy(() -> managedBlocking.list((Restriction<RestrictionEntity>) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("restriction cannot be null");
        assertThatThrownBy(() -> managedBlocking.count((Restriction<RestrictionEntity>) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("restriction cannot be null");
        // delete has other overloads, so we need the cast
        assertThatThrownBy(() -> managedBlocking.delete((Restriction<RestrictionEntity>) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("restriction cannot be null");
    }

    @Transactional
    void testBlockingProjectionNotSupported() {
        assertThatThrownBy(() -> managedBlocking.find(_RestrictionEntity.color.equalTo("black")).project(String.class))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Transactional
    void testManagedBlockingDelete() {
        assertThat(managedBlocking.delete(_RestrictionEntity.color.equalTo("orange"))).isEqualTo(1);
        assertThat(managedBlocking.count()).isEqualTo(3);
    }

    @Transactional
    void testStatelessBlockingDelete() {
        assertThat(statelessBlocking.delete(_RestrictionEntity.color.equalTo("black"))).isEqualTo(1);
        assertThat(statelessBlocking.count()).isEqualTo(2);
    }

    @Test
    void testBlocking() {
        createTestDataBlocking();
        testManagedBlockingQueries();
        testStatelessBlockingQueries();
        testManagedBlockingPagingAndSorting();
        testStatelessBlockingPagingAndSorting();
        testBlockingCursorPaging();
        testBlockingNullRestriction();
        testBlockingProjectionNotSupported();
        testManagedBlockingDelete();
        testStatelessBlockingDelete();
    }

    // ===== Reactive =====

    @Transactional
    Uni<Void> createTestDataReactive() {
        List<RestrictionEntity> data = testData();
        return managedReactive.deleteAll()
                .flatMap(v -> managedReactive.persist(data.get(0), data.get(1), data.get(2), data.get(3)))
                .flatMap(v -> managedReactive.flush());
    }

    @Transactional
    Uni<Void> testManagedReactiveQueries() {
        return managedReactive.find(_RestrictionEntity.color.equalTo("black")).list()
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactly("Shadow"))
                .flatMap(x -> managedReactive.list(_RestrictionEntity.color.equalTo("white")))
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactlyInAnyOrder("Fluffy", "Whiskers"))
                .flatMap(x -> managedReactive.count(_RestrictionEntity.age.lessThan(4)))
                .invoke(count -> assertThat(count).isEqualTo(2L))
                .replaceWithVoid();
    }

    @Transactional
    Uni<Void> testStatelessReactiveQueries() {
        return statelessReactive.find(_RestrictionEntity.color.equalTo("black")).list()
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactly("Shadow"))
                .flatMap(x -> statelessReactive.list(_RestrictionEntity.color.equalTo("white")))
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactlyInAnyOrder("Fluffy", "Whiskers"))
                .flatMap(x -> statelessReactive.count(_RestrictionEntity.age.lessThan(4)))
                .invoke(count -> assertThat(count).isEqualTo(2L))
                .replaceWithVoid();
    }

    @Transactional
    Uni<Void> testManagedReactivePagingAndSorting() {
        return managedReactive.find(_RestrictionEntity.age.greaterThan(1))
                .sort(Order.by(_RestrictionEntity.name.asc()))
                .pages().page(0, 2).list()
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactly("Fluffy", "Shadow"))
                .flatMap(x -> managedReactive.find(_RestrictionEntity.age.greaterThan(1))
                        .sort(Order.by(_RestrictionEntity.name.desc()))
                        .pages().page(1, 2).list())
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactly("Shadow", "Fluffy"))
                .flatMap(x -> {
                    // count() must ignore the current page: 4 entities in 2 pages of 2
                    ReactiveDataQuery<RestrictionEntity> query = managedReactive
                            .find(_RestrictionEntity.age.greaterThan(1));
                    query.pages().page(0, 2);
                    return query.pages().count().invoke(pages -> assertThat(pages).isEqualTo(2L))
                            .flatMap(pages -> query.count());
                })
                .invoke(count -> assertThat(count).isEqualTo(4L))
                .replaceWithVoid();
    }

    @Transactional
    Uni<Void> testStatelessReactivePagingAndSorting() {
        return statelessReactive.find(_RestrictionEntity.age.greaterThan(1))
                .sort(Order.by(_RestrictionEntity.name.asc()))
                .pages().page(0, 2).list()
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactly("Fluffy", "Shadow"))
                .flatMap(x -> {
                    ReactiveDataQuery<RestrictionEntity> query = statelessReactive
                            .find(_RestrictionEntity.age.greaterThan(1));
                    query.pages().page(0, 2);
                    return query.pages().count().invoke(pages -> assertThat(pages).isEqualTo(2L))
                            .flatMap(pages -> query.count());
                })
                .invoke(count -> assertThat(count).isEqualTo(4L))
                .replaceWithVoid();
    }

    @Transactional
    Uni<Void> testReactiveCursorPaging() {
        ReactiveDataQuery<RestrictionEntity> query = managedReactive.find(_RestrictionEntity.age.greaterThan(1))
                .sort(Order.by(_RestrictionEntity.name.asc()));
        return query.pages().cursor(0, 2).list()
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactly("Fluffy", "Shadow"))
                .flatMap(x -> query.pages().hasNext())
                .invoke(hasNext -> assertThat(hasNext).isTrue())
                .flatMap(x -> query.pages().next().list())
                .invoke(list -> assertThat(list).extracting(e -> e.name).containsExactly("Tiger", "Whiskers"))
                .replaceWithVoid();
    }

    Uni<Void> testReactiveNullRestriction() {
        assertThatThrownBy(() -> managedReactive.find((Restriction<RestrictionEntity>) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("restriction cannot be null");
        assertThatThrownBy(() -> statelessReactive.count((Restriction<RestrictionEntity>) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("restriction cannot be null");
        return Uni.createFrom().voidItem();
    }

    @Transactional
    Uni<Void> testReactiveProjectionNotSupported() {
        assertThatThrownBy(() -> managedReactive.find(_RestrictionEntity.color.equalTo("black")).project(String.class))
                .isInstanceOf(UnsupportedOperationException.class);
        return Uni.createFrom().voidItem();
    }

    @Transactional
    Uni<Void> testManagedReactiveDelete() {
        return managedReactive.delete(_RestrictionEntity.color.equalTo("orange"))
                .invoke(deleted -> assertThat(deleted).isEqualTo(1L))
                .flatMap(x -> managedReactive.count())
                .invoke(remaining -> assertThat(remaining).isEqualTo(3L))
                .replaceWithVoid();
    }

    @Transactional
    Uni<Void> testStatelessReactiveDelete() {
        return statelessReactive.delete(_RestrictionEntity.color.equalTo("black"))
                .invoke(deleted -> assertThat(deleted).isEqualTo(1L))
                .flatMap(x -> statelessReactive.count())
                .invoke(remaining -> assertThat(remaining).isEqualTo(2L))
                .replaceWithVoid();
    }

    @RunOnVertxContext
    @Test
    void testReactive(UniAsserter asserter) {
        asserter.execute(() -> createTestDataReactive());
        asserter.execute(() -> testManagedReactiveQueries());
        asserter.execute(() -> testStatelessReactiveQueries());
        asserter.execute(() -> testManagedReactivePagingAndSorting());
        asserter.execute(() -> testStatelessReactivePagingAndSorting());
        asserter.execute(() -> testReactiveCursorPaging());
        asserter.execute(() -> testReactiveNullRestriction());
        asserter.execute(() -> testReactiveProjectionNotSupported());
        asserter.execute(() -> testManagedReactiveDelete());
        asserter.execute(() -> testStatelessReactiveDelete());
    }
}
