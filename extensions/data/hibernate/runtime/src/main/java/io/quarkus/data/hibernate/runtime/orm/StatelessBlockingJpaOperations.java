package io.quarkus.data.hibernate.runtime.orm;

import java.util.List;
import java.util.stream.Stream;

import org.hibernate.StatelessSession;
import org.hibernate.query.restriction.JakartaDataRestriction;

import io.quarkus.data.hibernate.blocking.BlockingDataQuery;
import io.quarkus.hibernate.orm.panache.common.runtime.AbstractStatelessJpaOperations;
import io.quarkus.hibernate.orm.panache.common.runtime.CommonPanacheQueryImpl;
import io.quarkus.panache.common.Sort;

public class StatelessBlockingJpaOperations extends AbstractStatelessJpaOperations<BlockingDataQuery<?>> {

    @Override
    protected BlockingDataQuery<?> createPanacheQuery(StatelessSession session, Class<?> entityClass, String query,
            String originalQuery,
            Sort sort, Object paramsArrayOrMap) {
        return new PanacheBlockingQueryImpl<>(session, entityClass, query, originalQuery, sort, paramsArrayOrMap);
    }

    @Override
    protected BlockingDataQuery<?> createPanacheQuery(StatelessSession session, Class<?> entityClass, String query,
            org.hibernate.query.restriction.Restriction<?> restriction) {
        return new PanacheBlockingQueryImpl<>(new CommonPanacheQueryImpl<>(session, entityClass, query, restriction));
    }

    @Override
    public List<?> list(BlockingDataQuery<?> query) {
        return query.list();
    }

    @Override
    public Stream<?> stream(BlockingDataQuery<?> query) {
        return query.stream();
    }

    // Jakarta Data Restriction API conversion methods

    public <T> BlockingDataQuery<?> find(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        org.hibernate.query.restriction.Restriction<T> hibernateRestriction = JakartaDataRestriction
                .adaptRestriction(restriction);
        return (BlockingDataQuery<?>) super.find(entityClass, hibernateRestriction);
    }

    public <T> List<?> list(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        org.hibernate.query.restriction.Restriction<T> hibernateRestriction = JakartaDataRestriction
                .adaptRestriction(restriction);
        return super.list(entityClass, hibernateRestriction);
    }

    public <T> long count(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        org.hibernate.query.restriction.Restriction<T> hibernateRestriction = JakartaDataRestriction
                .adaptRestriction(restriction);
        return super.count(entityClass, hibernateRestriction);
    }

    public <T> long delete(Class<?> entityClass, jakarta.data.restrict.Restriction<T> restriction) {
        if (restriction == null) {
            throw new IllegalArgumentException("restriction cannot be null");
        }
        org.hibernate.query.restriction.Restriction<T> hibernateRestriction = JakartaDataRestriction
                .adaptRestriction(restriction);
        return super.delete(entityClass, hibernateRestriction);
    }

}
