package io.quarkus.hibernate.orm.discoverable.multipu.users;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

@Entity
public class UsersPuUser {
    @Id
    @GeneratedValue
    public Long id;

    public String name;
}
