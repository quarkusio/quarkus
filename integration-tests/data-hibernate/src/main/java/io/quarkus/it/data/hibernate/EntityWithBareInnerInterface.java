package io.quarkus.it.data.hibernate;

import jakarta.persistence.Entity;

import io.quarkus.data.hibernate.ManagedEntity;

/**
 * Regression test entity for the historical hibernate/hibernate-orm#13090
 * (HHH-20707) shape.
 * <p>
 * When a Quarkus Data entity has an inner interface that does NOT extend a
 * repository interface and has no {@code @Find}/{@code @HQL} methods, the
 * Quarkus Data Hibernate generator must still emit a correctly qualified
 * reference to the inner interface in the CDI accessor of the metamodel class.
 * <p>
 * Without that qualification, the generated {@code EntityWithBareInnerInterface_}
 * refers to the unqualified name {@code Queries} without an import statement,
 * causing a metamodel compilation failure.
 */
@Entity
public class EntityWithBareInnerInterface extends ManagedEntity {
    public String name;

    public interface Queries extends CustomQueries {
    }
}
