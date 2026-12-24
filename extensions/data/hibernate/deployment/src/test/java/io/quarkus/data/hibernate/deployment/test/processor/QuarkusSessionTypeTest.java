package io.quarkus.data.hibernate.deployment.test.processor;

import java.lang.reflect.Constructor;

import jakarta.inject.Inject;

import org.hibernate.Session;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.data.hibernate.deployment.QuarkusDataHibernateProcessor;
import io.quarkus.hibernate.reactive.panache.common.WithTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.vertx.RunOnVertxContext;
import io.quarkus.test.vertx.UniAsserter;
import io.smallrye.mutiny.Uni;

public class QuarkusSessionTypeTest {
    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    // the marker written by quarkus-data-processor, checked at build time
                    .addAsResource(QuarkusDataHibernateProcessor.PROCESSOR_MARKER)
                    .addAsResource("application-test.properties", "application.properties")
                    .addClasses(SessionTypeEntity.class, SessionTypeEntity_.class,
                            _SessionTypeEntity.class,
                            _SessionTypeEntity._ManagedReactiveRepo.class,
                            _SessionTypeEntity._StatelessReactiveRepo.class));

    @RunOnVertxContext
    @Test
    public void test(UniAsserter asserter) throws Exception {
        // Panache entity
        Class<?> entityClass = SessionTypeEntity_.class;
        Assertions.assertNotNull(entityClass);

        // Make sure the repositories have the proper sessions
        Class<?> generatedClass = _SessionTypeEntity.class;

        Class<?> repoClass = getDeclaredClass(generatedClass, "_ManagedBlockingRepo");
        Constructor<?> constructor = repoClass.getDeclaredConstructor(Session.class);
        Assertions.assertNotNull(constructor);
        Assertions.assertTrue(constructor.isAnnotationPresent(Inject.class));

        repoClass = getDeclaredClass(generatedClass, "_StatelessBlockingRepo");
        constructor = repoClass.getDeclaredConstructor(StatelessSession.class);
        Assertions.assertNotNull(constructor);
        Assertions.assertTrue(constructor.isAnnotationPresent(Inject.class));

        // I don't know how to test that they got the proper session without invoking it
        repoClass = getDeclaredClass(generatedClass, "_ManagedReactiveRepo");
        Assertions.assertEquals(1, repoClass.getDeclaredConstructors().length);
        Assertions.assertEquals(0, repoClass.getDeclaredConstructors()[0].getParameterCount());

        repoClass = getDeclaredClass(generatedClass, "_StatelessReactiveRepo");
        Assertions.assertEquals(1, repoClass.getDeclaredConstructors().length);
        Assertions.assertEquals(0, repoClass.getDeclaredConstructors()[0].getParameterCount());

        asserter.execute(() -> insertOne());
        asserter.execute(() -> checkManaged());
        asserter.execute(() -> checkStateless());
    }

    @WithTransaction
    Uni<Void> insertOne() {
        return SessionTypeEntity_.managedReactiveRepo().persist(new SessionTypeEntity());
    }

    @WithTransaction
    Uni<Void> checkManaged() {
        return SessionTypeEntity_.managedReactiveRepo().all().flatMap(all -> {
            Assertions.assertEquals(1, all.size());
            return SessionTypeEntity_.managedReactiveRepo().isPersistent(all.get(0));
        }).map(isPersistent -> {
            Assertions.assertTrue(isPersistent);
            return null;
        });
    }

    Uni<Void> checkStateless() {
        // I cannot find how to figure out if an entity is stateless (since there's not session association), so I
        // ressort to modifying it in a TX and checking that the changes have not been sent to the DB in another TX
        return checkStatelessModify().chain(() -> checkStatelessNotModified());
    }

    @WithTransaction(stateless = true)
    Uni<Void> checkStatelessModify() {
        return SessionTypeEntity_.statelessReactiveRepo().all().map(all -> {
            Assertions.assertEquals(1, all.size());
            all.get(0).field = "something";
            return null;
        });
    }

    @WithTransaction(stateless = true)
    Uni<Void> checkStatelessNotModified() {
        return SessionTypeEntity_.statelessReactiveRepo().all().map(all -> {
            Assertions.assertEquals(1, all.size());
            Assertions.assertNull(all.get(0).field);
            return null;
        });
    }

    private Class<?> getDeclaredClass(Class<?> entityClass, String name) {
        for (Class<?> declaredClass : entityClass.getDeclaredClasses()) {
            if (declaredClass.getSimpleName().equals(name)) {
                return declaredClass;
            }
        }
        Assertions.fail("Could not find member class " + name + " in " + entityClass);
        return null;
    }
}
