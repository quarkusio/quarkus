package io.quarkus.hibernate.reactive.multiplepersistenceunits;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.hibernate.orm.PersistenceUnit;
import io.quarkus.hibernate.reactive.multiplepersistenceunits.model.config.inventory.Plane;
import io.quarkus.hibernate.reactive.multiplepersistenceunits.model.config.user.User;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.vertx.RunOnVertxContext;
import io.quarkus.test.vertx.UniAsserter;
import io.smallrye.mutiny.Uni;

public class MultiplePersistenceUnitsTransactionalTest {

    @RegisterExtension
    static final QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(User.class, Plane.class))
            .withConfigurationResource("application-multiple-persistence-units-with-default.properties");

    @Inject
    Mutiny.Session users;

    @Inject
    @PersistenceUnit("inventory")
    Mutiny.Session inventory;

    @Inject
    Mutiny.StatelessSession statelessUsers;

    @Inject
    @PersistenceUnit("inventory")
    Mutiny.StatelessSession statelessInventory;

    @Test
    @RunOnVertxContext
    public void independentTransactionsCanUseDifferentPersistenceUnits(UniAsserter asserter) {
        asserter.assertThat(() -> persistUser("separate-user")
                .chain(() -> userName("separate-user")), name -> assertThat(name).isEqualTo("separate-user"));
        asserter.assertThat(() -> persistPlane("separate-plane")
                .chain(() -> planeName("separate-plane")), name -> assertThat(name).isEqualTo("separate-plane"));
    }

    @Test
    @RunOnVertxContext
    public void samePersistenceUnit(UniAsserter asserter) {
        asserter.assertThat(this::nestedMethodSamePU, result -> assertThat(result).isEqualTo(1));
    }

    @Test
    @RunOnVertxContext
    public void differentPersistentUnit(UniAsserter asserter) {
        assertDifferentUnitRejected(asserter, this::differentStatefulUnits);
    }

    @Test
    @RunOnVertxContext
    public void differentPersistenceUnitReverseOrdered(UniAsserter asserter) {
        assertDifferentUnitRejected(asserter, this::differentStatefulUnitsInReverseOrder);
    }

    @Test
    @RunOnVertxContext
    public void statefulThenStatelessCannotSwitchPersistenceUnits(UniAsserter asserter) {
        assertDifferentUnitRejected(asserter, this::statefulThenStateless);
    }

    @Test
    @RunOnVertxContext
    public void statelessThenStatefulCannotSwitchPersistenceUnits(UniAsserter asserter) {
        assertDifferentUnitRejected(asserter, this::statelessThenStateful);
    }

    @Test
    @RunOnVertxContext
    public void statelessSessionsCannotSwitchPersistenceUnits(UniAsserter asserter) {
        assertDifferentUnitRejected(asserter, this::differentStatelessUnits);
    }

    @Test
    @RunOnVertxContext
    public void nestedRequiredCannotSwitchPersistenceUnits(UniAsserter asserter) {
        assertDifferentUnitRejected(asserter, this::nestedMethodDifferentPU);
    }

    @Test
    @RunOnVertxContext
    public void rejectedSecondUnitRollsBackAndContextCanBeReused(UniAsserter asserter) {
        assertDifferentUnitRejected(asserter, () -> persistThenSwitchUnit("must-rollback"));
        asserter.assertThat(() -> countUsers("must-rollback"), count -> assertThat(count).isZero());
        // Reusing the same Vert.x context with the other unit must work after rollback.
        asserter.assertThat(this::inventoryQuery, result -> assertThat(result).isEqualTo(1));
        asserter.assertThat(this::selectOneAnnotated, result -> assertThat(result).isEqualTo(1));
    }

    private static <T> void assertDifferentUnitRejected(UniAsserter asserter, Supplier<Uni<T>> action) {
        asserter.assertFailedWith(action, failure -> assertThat(failure)
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("same reactive transaction")
                .hasMessageContaining("inventory"));
    }

    @Transactional
    public Uni<Void> persistUser(String name) {
        return users.persist(new User(name));
    }

    @Transactional
    public Uni<Void> persistPlane(String name) {
        return inventory.persist(new Plane(name));
    }

    @Transactional
    public Uni<String> userName(String name) {
        return users.createSelectionQuery("select u.name from User u where u.name = :name", String.class)
                .setParameter("name", name).getSingleResult();
    }

    @Transactional
    public Uni<String> planeName(String name) {
        return inventory.createSelectionQuery("select p.name from Plane p where p.name = :name", String.class)
                .setParameter("name", name).getSingleResult();
    }

    @Transactional
    public Uni<Integer> selectOneAnnotated() {
        return selectOneUser();
    }

    @Transactional
    public Uni<Integer> inventoryQuery() {
        return selectOneInventory();
    }

    @Transactional
    public Uni<Integer> nestedMethodSamePU() {
        return selectOneUser()
                .chain(this::selectOneAnnotated);
    }

    @Transactional
    public Uni<Integer> nestedMethodDifferentPU() {
        return selectOneUser()
                .chain(this::inventoryQuery);
    }

    @Transactional
    public Uni<Integer> differentStatefulUnits() {
        return selectOneUser()
                .chain(() -> selectOneInventory());
    }

    @Transactional
    public Uni<Integer> differentStatefulUnitsInReverseOrder() {
        return selectOneInventory()
                .chain(() -> selectOneUser());
    }

    @Transactional
    public Uni<Integer> statefulThenStateless() {
        return selectOneUser()
                .chain(() -> selectOneInventoryStateless());
    }

    @Transactional
    public Uni<Integer> statelessThenStateful() {
        return selectOneUserStateless()
                .chain(() -> selectOne(inventory));
    }

    @Transactional
    public Uni<Integer> differentStatelessUnits() {
        return selectOneUserStateless()
                .chain(() -> statelessInventory.createSelectionQuery("select 1", Integer.class).getSingleResult());
    }

    @Transactional
    public Uni<Void> persistThenSwitchUnit(String name) {
        return users.persist(new User(name)).call(users::flush)
                .chain(() -> selectOne(inventory))
                .replaceWithVoid();
    }

    @Transactional
    public Uni<Long> countUsers(String name) {
        return users.createSelectionQuery("select count(u) from User u where u.name = :name", Long.class)
                .setParameter("name", name).getSingleResult();
    }

    private static Uni<Integer> selectOne(Mutiny.QueryProducer queryProducer) {
        return queryProducer.createSelectionQuery("select 1", Integer.class).getSingleResult();
    }

    private Uni<Integer> selectOneUser() {
        return selectOne(users);
    }

    private Uni<Integer> selectOneInventory() {
        return selectOne(inventory);
    }

    private Uni<Integer> selectOneUserStateless() {
        return selectOne(statelessUsers);
    }

    private Uni<Integer> selectOneInventoryStateless() {
        return selectOne(statelessInventory);
    }

}
