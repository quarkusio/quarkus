package io.quarkus.it.data.hibernate.compatibility;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

// Both entity models map the same table during migration from Panache to Quarkus Data.
@Entity
@Table(name = "compatibility_entity")
public class PanacheEntity extends io.quarkus.hibernate.orm.panache.PanacheEntity {

    public String name;

    @ApplicationScoped
    public static class BlockingRepository implements io.quarkus.hibernate.orm.panache.PanacheRepository<PanacheEntity> {
    }

    @ApplicationScoped
    public static class ReactiveRepository implements io.quarkus.hibernate.reactive.panache.PanacheRepository<PanacheEntity> {
    }
}
