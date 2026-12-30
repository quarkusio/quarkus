package io.quarkus.it.jpa.discoverable;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/**
 * An entity using metadata declared on non-entity classes through discoverable annotations,
 * see {@link DiscoverableHolders}.
 */
@Entity
public class DiscoverableItem {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = DiscoverableHolders.SEQUENCE_GENERATOR)
    public Long id;

    public String title;

    public DiscoverableTypes.Sku sku;

    public DiscoverableTypes.Isbn isbn;

    public DiscoverableTypes.Barcode barcode;

    public DiscoverableTypes.Range range;

    @Embedded
    public DiscoverableTypes.Dimensions dimensions;
}
