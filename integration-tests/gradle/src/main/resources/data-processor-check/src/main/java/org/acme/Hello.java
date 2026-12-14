package org.acme;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class Hello {
    @Id
    public Long id;
}
