package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.hibernate.orm.PersistenceUnit;
import io.quarkus.hibernate.orm.discoverable.multipu.defaultpu.DefaultPuBook;
import io.quarkus.hibernate.orm.discoverable.multipu.users.UsersPuUser;
import io.quarkus.hibernate.orm.discoverable.multipu.users.UsersQueries;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that a non-entity class bearing a discoverable annotation is assigned to persistence units
 * like any other model class, i.e. according to the packages configured for each persistence unit.
 */
public class DiscoverableMultiplePersistenceUnitsTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(DefaultPuBook.class, UsersPuUser.class, UsersQueries.class)
                    .addAsResource("application-discoverable-multiple-persistence-units.properties",
                            "application.properties"));

    @Inject
    EntityManager defaultEntityManager;

    @Inject
    @PersistenceUnit("users")
    EntityManager usersEntityManager;

    @Test
    @Transactional
    public void discoveredInAssignedPersistenceUnit() {
        assertThat(usersEntityManager.createNamedQuery(UsersQueries.COUNT_USERS, Long.class).getSingleResult())
                .isNotNull();
    }

    @Test
    @Transactional
    public void notDiscoveredInOtherPersistenceUnit() {
        assertThatThrownBy(() -> defaultEntityManager.createNamedQuery(UsersQueries.COUNT_USERS, Long.class))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
