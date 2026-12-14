package io.quarkus.data.hibernate;

import java.util.Map;

import jakarta.data.metamodel.Attribute;
import jakarta.data.restrict.Restriction;
import jakarta.persistence.LockModeType;

public interface RepositoryQueries<Entity, EntityResult, EntityList, Query extends DataQuery<?, ?, ?, ?, ?, ?, ?>, Count, Confirmation, Id> {

    private static <Entity> String attributeName(Attribute<Entity> attribute, Object value, String methodName) {
        if (attribute == null) {
            throw new IllegalArgumentException("attribute must not be null");
        }
        String name = attribute.name();
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("attribute.name() must return a non-empty string");
        }
        if (value == null) {
            throw new IllegalArgumentException(
                    "Cannot query for null values using attribute-based methods. Use " + methodName + "(\"" + name
                            + " is null\") instead.");
        }
        return name;
    }

    // Queries

    /**
     * Find an entity of this type by ID.
     *
     * @param id the ID of the entity to find.
     * @return the entity found, or <code>null</code> if not found.
     */
    EntityResult findById(Id id);

    /**
     * Find an entity of this type by ID and lock it.
     *
     * @param id the ID of the entity to find.
     * @param lockModeType the locking strategy to be used when retrieving the entity.
     * @return the entity found, or <code>null</code> if not found.
     */
    EntityResult findById(Id id, LockModeType lockModeType);

    /**
     * Find entities using a query, with optional indexed parameters.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params optional sequence of indexed parameters
     * @return a new {@link DataQuery} instance for the given query
     * @see #find(String, Map)
     * @see #list(String, Object...)
     * @see #stream(String, Object...)
     */
    Query find(String query, Object... params);

    /**
     * Find entities using a query, with named parameters.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params {@link Map} of named parameters
     * @return a new {@link DataQuery} instance for the given query
     * @see #find(String, Object...)
     * @see #list(String, Map)
     * @see #stream(String, Map)
     */
    Query find(String query, Map<String, Object> params);

    /**
     * Find entities using a query based on an entity attribute and a value.
     * This method accepts Jakarta Data metamodel attributes.
     *
     * @param attribute the entity attribute from the Jakarta Data metamodel
     * @param value the value to match
     * @return a new {@link DataQuery} instance for the given query
     * @throws IllegalArgumentException if the attribute is null, attribute.name() returns null/empty, or value is null
     * @see #find(String, Object...)
     * @see #list(Attribute, Object)
     */
    default Query find(Attribute<Entity> attribute, Object value) {
        return find(attributeName(attribute, value, "find"), value);
    }

    /**
     * Find entities matching a restriction.
     *
     * @param restriction the restriction to apply
     * @return a new {@link DataQuery} instance for the entities matching the restriction
     * @see #list(Restriction)
     * @see #count(Restriction)
     */
    Query find(Restriction<? super Entity> restriction);

    /**
     * Find all entities of this type.
     *
     * @return a new {@link DataQuery} instance to find all entities of this type.
     * @see #listAll()
     * @see #streamAll()
     */
    Query findAll();

    /**
     * Find entities matching a query, with optional indexed parameters.
     * This method is a shortcut for <code>find(query, params).list()</code>.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params optional sequence of indexed parameters
     * @return a {@link List} containing all results, without paging
     * @see #list(String, Map)
     * @see #find(String, Object...)
     * @see #stream(String, Object...)
     */
    EntityList list(String query, Object... params);

    /**
     * Find entities matching a query, with named parameters.
     * This method is a shortcut for <code>find(query, params).list()</code>.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params {@link Map} of named parameters
     * @return a {@link List} containing all results, without paging
     * @see #list(String, Object...)
     * @see #find(String, Map)
     * @see #stream(String, Map)
     */
    EntityList list(String query, Map<String, Object> params);

    /**
     * Find entities matching a restriction.
     * This method is a shortcut for <code>find(restriction).list()</code>.
     *
     * @param restriction the restriction to apply
     * @return a {@link List} containing all results matching the restriction, without paging
     * @see #find(Restriction)
     * @see #count(Restriction)
     */
    EntityList list(Restriction<? super Entity> restriction);

    /**
     * Find all entities of this type.
     * This method is a shortcut for <code>findAll().list()</code>.
     *
     * @return a {@link List} containing all results, without paging
     * @see #findAll()
     * @see #streamAll()
     */
    EntityList listAll();

    /**
     * Find entities matching a query based on an entity attribute and a value.
     * This method accepts Jakarta Data metamodel attributes.
     * This method is a shortcut for <code>find(attribute, value).list()</code>.
     *
     * @param attribute the entity attribute from the Jakarta Data metamodel
     * @param value the value to match
     * @return a {@link List} containing all results, without paging
     * @throws IllegalArgumentException if the attribute is null, attribute.name() returns null/empty, or value is null
     * @see #find(Attribute, Object)
     * @see #list(String, Object...)
     */
    default EntityList list(Attribute<Entity> attribute, Object value) {
        return list(attributeName(attribute, value, "list"), value);
    }

    /**
     * Counts the number of this type of entity in the database.
     *
     * @return the number of this type of entity in the database.
     * @see #count(String, Object...)
     * @see #count(String, Map)
     */
    Count count();

    /**
     * Counts the number of this type of entity matching the given query, with optional indexed parameters.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params optional sequence of indexed parameters
     * @return the number of entities counted.
     * @see #count()
     * @see #count(String, Map)
     */
    Count count(String query, Object... params);

    /**
     * Counts the number of this type of entity matching the given query, with named parameters.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params {@link Map} of named parameters
     * @return the number of entities counted.
     * @see #count()
     * @see #count(String, Object...)
     */
    Count count(String query, Map<String, Object> params);

    /**
     * Counts the number of this type of entity matching the given restriction.
     *
     * @param restriction the restriction to apply
     * @return the number of entities counted.
     * @see #count()
     * @see #find(Restriction)
     */
    Count count(Restriction<? super Entity> restriction);

    /**
     * Counts the number of this type of entity matching a query based on an entity attribute and a value.
     * This method accepts Jakarta Data metamodel attributes.
     *
     * @param attribute the entity attribute from the Jakarta Data metamodel
     * @param value the value to match
     * @return the number of entities counted.
     * @throws IllegalArgumentException if the attribute is null, attribute.name() returns null/empty, or value is null
     * @see #count()
     * @see #count(String, Object...)
     */
    default Count count(Attribute<Entity> attribute, Object value) {
        return count(attributeName(attribute, value, "count"), value);
    }

    /**
     * Delete all entities of this type from the database.
     *
     * WARNING: the default implementation of this method uses a bulk delete query and ignores
     * cascading rules from the JPA model.
     *
     * @return the number of entities deleted.
     * @see #delete(String, Object...)
     * @see #delete(String, Map)
     */
    Count deleteAll();

    /**
     * Delete an entity of this type by ID.
     *
     * @param id the ID of the entity to delete.
     * @return false if the entity was not deleted (not found).
     */
    Confirmation deleteById(Id id);

    /**
     * Delete all entities of this type matching the given query, with optional indexed parameters.
     *
     * WARNING: the default implementation of this method uses a bulk delete query and ignores
     * cascading rules from the JPA model.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params optional sequence of indexed parameters
     * @return the number of entities deleted.
     * @see #deleteAll()
     * @see #delete(String, Map)
     */
    Count delete(String query, Object... params);

    /**
     * Delete all entities of this type matching the given query, with named parameters.
     *
     * WARNING: the default implementation of this method uses a bulk delete query and ignores
     * cascading rules from the JPA model.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params {@link Map} of named parameters
     * @return the number of entities deleted.
     * @see #deleteAll()
     * @see #delete(String, Object...)
     */
    Count delete(String query, Map<String, Object> params);

    /**
     * Delete all entities of this type matching the given restriction.
     *
     * WARNING: the default implementation of this method uses a bulk delete query and ignores
     * cascading rules from the JPA model.
     *
     * @param restriction the restriction to apply
     * @return the number of entities deleted.
     * @see #deleteAll()
     * @see #find(Restriction)
     */
    Count delete(Restriction<? super Entity> restriction);

    /**
     * Delete all entities of this type matching a query based on an entity attribute and a value.
     * This method accepts Jakarta Data metamodel attributes.
     *
     * WARNING: the default implementation of this method uses a bulk delete query and ignores
     * cascading rules from the JPA model.
     *
     * @param attribute the entity attribute from the Jakarta Data metamodel
     * @param value the value to match
     * @return the number of entities deleted.
     * @throws IllegalArgumentException if the attribute is null, attribute.name() returns null/empty, or value is null
     * @see #deleteAll()
     * @see #delete(String, Object...)
     */
    default Count delete(Attribute<Entity> attribute, Object value) {
        return delete(attributeName(attribute, value, "delete"), value);
    }

    /**
     * Update all entities of this type matching the given query, with optional indexed parameters.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params optional sequence of indexed parameters
     * @return the number of entities updated.
     * @see #update(String, Map)
     */
    Count update(String query, Object... params);

    /**
     * Update all entities of this type matching the given query, with named parameters.
     *
     * @param query a {@link io.quarkus.data.hibernate query string}
     * @param params {@link Map} of named parameters
     * @return the number of entities updated.
     * @see #update(String, Object...)
     */
    Count update(String query, Map<String, Object> params);
}
