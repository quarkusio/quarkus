package io.quarkus.data.hibernate.blocking;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import jakarta.data.metamodel.Attribute;
import jakarta.persistence.LockModeType;

import io.quarkus.data.hibernate.RepositoryQueries;

public interface BlockingRepositoryQueries<Entity, Id>
        extends RepositoryQueries<Entity, List<Entity>, BlockingDataQuery<Entity>, Long, Boolean, Id> {

    // Queries

    /**
     * Find an entity of this type by ID.
     *
     * @param id the ID of the entity to find.
     * @return if found, an optional containing the entity, else <code>Optional.empty()</code>.
     */
    Optional<Entity> findByIdOptional(Id id);

    /**
     * Find an entity of this type by ID.
     *
     * @param id the ID of the entity to find.
     * @return if found, an optional containing the entity, else <code>Optional.empty()</code>.
     */
    Optional<Entity> findByIdOptional(Id id, LockModeType lockModeType);

    /**
     * Find entities matching a query, with optional indexed parameters.
     * This method is a shortcut for <code>find(query, params).stream()</code>.
     * It requires a transaction to work.
     * Without a transaction, the underlying cursor can be closed before the end of the stream.
     * <p>
     * The returned stream holds open database resources, so it must be closed after use, preferably
     * with a try-with-resources statement, to release them promptly.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params optional sequence of indexed parameters
     * @return a {@link Stream} containing all results, without paging
     * @see #stream(String, Map)
     * @see #find(String, Object...)
     * @see #list(String, Object...)
     */
    Stream<Entity> stream(String query, Object... params);

    /**
     * Find entities matching a query, with named parameters.
     * This method is a shortcut for <code>find(query, params).stream()</code>.
     * It requires a transaction to work.
     * Without a transaction, the underlying cursor can be closed before the end of the stream.
     * <p>
     * The returned stream holds open database resources, so it must be closed after use, preferably
     * with a try-with-resources statement, to release them promptly.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params {@link Map} of named parameters
     * @return a {@link Stream} containing all results, without paging
     * @see #stream(String, Object...)
     * @see #find(String, Map)
     * @see #list(String, Map)
     */
    Stream<Entity> stream(String query, Map<String, Object> params);

    /**
     * Find all entities of this type.
     * This method is a shortcut for <code>findAll().stream()</code>.
     * It requires a transaction to work.
     * Without a transaction, the underlying cursor can be closed before the end of the stream.
     * <p>
     * The returned stream holds open database resources, so it must be closed after use, preferably
     * with a try-with-resources statement, to release them promptly.
     *
     * @return a {@link Stream} containing all results, without paging
     * @see #findAll()
     * @see #listAll()
     */
    Stream<Entity> streamAll();

    @Override
    default BlockingDataQuery<Entity> find(Attribute<?> attribute, Object value) {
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
    default List<Entity> list(Attribute<?> attribute, Object value) {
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

    /**
     * Find entities matching a query based on an entity attribute and a value.
     * This method accepts Jakarta Data metamodel attributes.
     * This method is a shortcut for <code>find(attribute, value).stream()</code>.
     * It requires a transaction to work.
     * Without a transaction, the underlying cursor can be closed before the end of the stream.
     * <p>
     * The returned stream holds open database resources, so it must be closed after use, preferably
     * with a try-with-resources statement, to release them promptly.
     *
     * @param attribute the entity attribute from the Jakarta Data metamodel
     * @param value the value to match
     * @return a {@link Stream} containing all results, without paging
     * @throws IllegalArgumentException if the attribute is null, attribute.name() returns null/empty, or value is null
     * @see #find(Attribute, Object)
     * @see #stream(String, Object...)
     */
    default Stream<Entity> stream(Attribute<?> attribute, Object value) {
        Objects.requireNonNull(attribute, "attribute must not be null");
        String attributeName = attribute.name();
        if (attributeName == null || attributeName.isEmpty()) {
            throw new IllegalArgumentException("attribute.name() must return a non-empty string");
        }
        if (value == null) {
            throw new IllegalArgumentException(
                    "Cannot query for null values using attribute-based methods. Use stream(\"" + attributeName
                            + " is null\") instead.");
        }
        return stream(attributeName, value);
    }

    @Override
    default Long count(Attribute<?> attribute, Object value) {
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
    default Long delete(Attribute<?> attribute, Object value) {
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
