package io.quarkus.data.hibernate.runtime.orm;

import java.util.List;
import java.util.stream.Stream;

import org.hibernate.Session;
import org.hibernate.query.restriction.Restriction;

import io.quarkus.data.hibernate.blocking.BlockingDataQuery;
import io.quarkus.hibernate.orm.panache.common.runtime.AbstractManagedJpaOperations;
import io.quarkus.panache.common.Sort;

public class ManagedBlockingJpaOperations extends AbstractManagedJpaOperations<BlockingDataQuery<?>> {

    @Override
    protected BlockingDataQuery<?> createPanacheQuery(Session session, Class<?> entityClass, String query,
            String originalQuery,
            Sort sort, Object paramsArrayOrMap) {
        return new PanacheBlockingQueryImpl<>(session, entityClass, query, originalQuery, sort, paramsArrayOrMap);
    }

    @Override
    protected BlockingDataQuery<?> createPanacheQuery(Session session, Class<?> entityClass, String query,
            Restriction<?> restriction) {
        return new PanacheBlockingQueryImpl<>(session, entityClass, query, restriction);
    }

    @Override
    public List<?> list(BlockingDataQuery<?> query) {
        return query.list();
    }

    @Override
    public Stream<?> stream(BlockingDataQuery<?> query) {
        return query.stream();
    }

}
