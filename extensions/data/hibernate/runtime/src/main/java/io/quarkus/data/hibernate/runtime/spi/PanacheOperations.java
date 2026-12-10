package io.quarkus.data.hibernate.runtime.spi;

import java.util.Map;
import java.util.stream.Stream;

import jakarta.persistence.LockModeType;

import org.hibernate.query.restriction.Restriction;

import io.quarkus.data.hibernate.runtime.hr.ManagedReactiveOperations;
import io.quarkus.data.hibernate.runtime.hr.StatelessReactiveOperations;
import io.quarkus.data.hibernate.runtime.orm.ManagedBlockingOperations;
import io.quarkus.data.hibernate.runtime.orm.StatelessBlockingOperations;

public interface PanacheOperations<One, Many, Query, Count, Completion, Confirmation> {

    static PanacheBlockingOperations getBlockingManaged() {
        return ManagedBlockingOperations.INSTANCE;
    }

    static PanacheReactiveOperations getReactiveManaged() {
        return ManagedReactiveOperations.INSTANCE;
    }

    static PanacheBlockingOperations getBlockingStateless() {
        return StatelessBlockingOperations.INSTANCE;
    }

    static PanacheReactiveOperations getReactiveStateless() {
        return StatelessReactiveOperations.INSTANCE;
    }

    // Operations

    Completion insert(Object entity);

    Completion persist(Object entity);

    Completion persistAndFlush(Object entity);

    Completion delete(Object entity);

    Completion update(Object entity);

    Completion upsert(Object entity);

    Confirmation isPersistent(Object entity);

    Completion flush(Object entity);

    Completion flush(Class<?> entityClass);

    Completion persist(Iterable<?> entities);

    Completion persist(Stream<?> entities);

    Completion persist(Object firstEntity, Object... entities);

    Completion insert(Iterable<?> entities);

    Completion insert(Stream<?> entities);

    Completion insert(Object firstEntity, Object... entities);

    // Queries

    One findById(Class<?> entityClass, Object id);

    One findById(Class<?> entityClass, Object id, LockModeType lockModeType);

    Query find(Class<?> entityClass, String query, Object... params);

    Query find(Class<?> entityClass, String query, Map<String, Object> params);

    <T> Query find(Class<?> entityClass, Restriction<? super T> restriction);

    Query findAll(Class<?> entityClass);

    Many list(Class<?> entityClass, String query, Object... params);

    Many list(Class<?> entityClass, String query, Map<String, Object> params);

    <T> Many list(Class<?> entityClass, Restriction<? super T> restriction);

    Many listAll(Class<?> entityClass);

    Count count(Class<?> entityClass);

    Count count(Class<?> entityClass, String query, Object... params);

    Count count(Class<?> entityClass, String query, Map<String, Object> params);

    <T> Count count(Class<?> entityClass, Restriction<? super T> restriction);

    Count deleteAll(Class<?> entityClass);

    Confirmation deleteById(Class<?> entityClass, Object id);

    Count delete(Class<?> entityClass, String query, Object... params);

    Count delete(Class<?> entityClass, String query, Map<String, Object> params);

    <T> Count delete(Class<?> entityClass, Restriction<? super T> restriction);

    Count update(Class<?> entityClass, String query, Object... params);

    Count update(Class<?> entityClass, String query, Map<String, Object> params);
}
