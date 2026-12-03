package io.quarkus.data.hibernate.reactive;

import java.util.List;
import java.util.Objects;

import jakarta.data.metamodel.Attribute;

import io.quarkus.data.hibernate.RepositoryQueries;
import io.smallrye.mutiny.Uni;

public interface ReactiveRepositoryQueries<Entity, Id>
        extends
        RepositoryQueries<Uni<Entity>, Uni<List<Entity>>, ReactiveDataQuery<Entity>, Uni<Long>, Uni<Boolean>, Id> {

    @Override
    default ReactiveDataQuery<Entity> find(Attribute<?> attribute, Object value) {
        Objects.requireNonNull(attribute, "attribute must not be null");
        String attributeName = attribute.name();
        if (attributeName == null || attributeName.isEmpty()) {
            throw new IllegalArgumentException("attribute.name() must return a non-empty string");
        }
        if (value == null) {
            throw new IllegalArgumentException(
                    "Cannot query for null values using attribute-based methods. Use find(\"" + attributeName
                            + " is null\") instead.");
        }
        return find(attributeName, value);
    }

    @Override
    default Uni<List<Entity>> list(Attribute<?> attribute, Object value) {
        Objects.requireNonNull(attribute, "attribute must not be null");
        String attributeName = attribute.name();
        if (attributeName == null || attributeName.isEmpty()) {
            throw new IllegalArgumentException("attribute.name() must return a non-empty string");
        }
        if (value == null) {
            throw new IllegalArgumentException(
                    "Cannot query for null values using attribute-based methods. Use list(\"" + attributeName
                            + " is null\") instead.");
        }
        return list(attributeName, value);
    }

    @Override
    default Uni<Long> count(Attribute<?> attribute, Object value) {
        Objects.requireNonNull(attribute, "attribute must not be null");
        String attributeName = attribute.name();
        if (attributeName == null || attributeName.isEmpty()) {
            throw new IllegalArgumentException("attribute.name() must return a non-empty string");
        }
        if (value == null) {
            throw new IllegalArgumentException(
                    "Cannot query for null values using attribute-based methods. Use count(\"" + attributeName
                            + " is null\") instead.");
        }
        return count(attributeName, value);
    }

    @Override
    default Uni<Long> delete(Attribute<?> attribute, Object value) {
        Objects.requireNonNull(attribute, "attribute must not be null");
        String attributeName = attribute.name();
        if (attributeName == null || attributeName.isEmpty()) {
            throw new IllegalArgumentException("attribute.name() must return a non-empty string");
        }
        if (value == null) {
            throw new IllegalArgumentException(
                    "Cannot query for null values using attribute-based methods. Use delete(\"" + attributeName
                            + " is null\") instead.");
        }
        return delete(attributeName, value);
    }
}
