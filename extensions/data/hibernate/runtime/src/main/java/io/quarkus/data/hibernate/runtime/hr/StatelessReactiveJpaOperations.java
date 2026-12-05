package io.quarkus.data.hibernate.runtime.hr;

import java.util.List;

import org.hibernate.query.restriction.JakartaDataRestriction;
import org.hibernate.query.restriction.Restriction;
import org.hibernate.reactive.mutiny.Mutiny;

import io.quarkus.data.hibernate.reactive.ReactiveDataQuery;
import io.quarkus.hibernate.reactive.panache.common.runtime.AbstractStatelessJpaOperations;
import io.quarkus.hibernate.reactive.panache.common.runtime.CommonStatelessPanacheQueryImpl;
import io.quarkus.panache.common.Sort;
import io.smallrye.mutiny.Uni;

public class StatelessReactiveJpaOperations extends AbstractStatelessJpaOperations<ReactiveDataQuery<?>> {

    @Override
    protected ReactiveDataQuery<?> createPanacheQuery(Uni<Mutiny.StatelessSession> session, Class<?> entityClass,
            String query,
            String originalQuery,
            Sort sort, Object paramsArrayOrMap) {
        return new PanacheStatelessReactiveQueryImpl<>(session, entityClass, query, originalQuery, sort, paramsArrayOrMap);
    }

    @Override
    protected ReactiveDataQuery<?> createPanacheQuery(Uni<Mutiny.StatelessSession> session, Class<?> entityClass, String query,
            Restriction<?> restriction) {
        return new PanacheStatelessReactiveQueryImpl<>(
                new CommonStatelessPanacheQueryImpl<Object>(session, entityClass, query, restriction));
    }

    @Override
    public Uni<List<?>> list(ReactiveDataQuery<?> query) {
        return (Uni) query.list();
    }

    // Jakarta Data Restriction API conversion methods

    public <T> ReactiveDataQuery<?> find(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        Restriction<T> hibernateRestriction = JakartaDataRestriction.adaptRestriction(restriction);
        return (ReactiveDataQuery<?>) super.find(entityClass, hibernateRestriction);
    }

    public <T> Uni<List<?>> list(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        Restriction<T> hibernateRestriction = JakartaDataRestriction.adaptRestriction(restriction);
        return super.list(entityClass, hibernateRestriction);
    }

    public <T> Uni<Long> count(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        Restriction<T> hibernateRestriction = JakartaDataRestriction.adaptRestriction(restriction);
        return super.count(entityClass, hibernateRestriction);
    }

    public <T> Uni<Long> delete(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        Restriction<T> hibernateRestriction = JakartaDataRestriction.adaptRestriction(restriction);
        return super.delete(entityClass, hibernateRestriction);
    }
}
