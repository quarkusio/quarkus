package io.quarkus.data.hibernate.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.data.hibernate.deployment.QuarkusDataHibernateProcessor;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.vertx.RunOnVertxContext;
import io.quarkus.test.vertx.UniAsserter;
import io.smallrye.mutiny.Uni;

public class NamedPersistenceUnitsTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    // the marker written by quarkus-data-processor, checked at build time
                    .addAsResource(QuarkusDataHibernateProcessor.PROCESSOR_MARKER)
                    .addAsResource("application-named-persistence-units.properties", "application.properties")
                    .addClasses(MyReactiveEntity.class, MyReactiveEntity_.class, _MyReactiveEntity.class,
                            _MyReactiveEntity._ManagedReactiveQueries.class));

    @Test
    @Transactional
    void blockingRepositoryUsesBlockingUnit() {
        assertThat(MyReactiveEntity_.managed().count()).isZero();
    }

    @Transactional
    Uni<Long> countReactive() {
        return MyReactiveEntity_.managedReactive().count();
    }

    @Test
    @RunOnVertxContext
    void reactiveRepositoryUsesReactiveUnit(UniAsserter asserter) {
        asserter.assertThat(this::countReactive, count -> assertThat(count).isZero());
    }
}
