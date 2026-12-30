package io.quarkus.it.data.hibernate.compatibility;

import java.util.List;

import jakarta.data.repository.Find;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.quarkus.data.hibernate.ManagedEntity;
import io.quarkus.data.hibernate.ManagedRepository;
import io.smallrye.mutiny.Uni;

// Both entity models map the same table during migration from Panache to Quarkus Data.
@Entity
@Table(name = "compatibility_entity")
public class DataEntity extends ManagedEntity {

    public String name;

    public interface BlockingRepository extends ManagedRepository<DataEntity> {
        @Find
        List<DataEntity> findByName(String name);
    }

    public interface ReactiveRepository extends ManagedRepository.Reactive<DataEntity> {
        @Find
        Uni<List<DataEntity>> findByName(String name);
    }
}
