package io.quarkus.hibernate.orm.discoverable.multipu.defaultpu;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

@Entity
public class DefaultPuBook {
    @Id
    @GeneratedValue
    public Long id;

    public String title;
}
