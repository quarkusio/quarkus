package io.quarkus.data.hibernate.deployment.test;

import jakarta.persistence.Entity;

import io.quarkus.data.hibernate.ManagedEntity;
import io.quarkus.data.hibernate.ManagedRepository;
import io.quarkus.data.hibernate.RecordRepository;

@Entity
public class RestrictionEntity extends ManagedEntity {
    public String name;
    public int age;
    public String color;

    interface ManagedBlockingRepo extends ManagedRepository<RestrictionEntity> {
    }

    interface StatelessBlockingRepo extends RecordRepository<RestrictionEntity> {
    }

    interface ManagedReactiveRepo extends ManagedRepository.Reactive<RestrictionEntity> {
    }

    interface StatelessReactiveRepo extends RecordRepository.Reactive<RestrictionEntity> {
    }
}
