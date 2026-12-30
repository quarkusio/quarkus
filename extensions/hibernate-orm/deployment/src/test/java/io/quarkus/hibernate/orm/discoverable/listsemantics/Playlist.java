package io.quarkus.hibernate.orm.discoverable.listsemantics;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

@Entity
public class Playlist {
    @Id
    @GeneratedValue
    public Long id;

    @ElementCollection
    public List<String> tracks = new ArrayList<>();
}
