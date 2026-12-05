package io.quarkus.hibernate.reactive.panache.common.runtime;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;

import org.hibernate.Filter;
import org.hibernate.query.restriction.Restriction;
import org.hibernate.reactive.mutiny.Mutiny;

import io.quarkus.panache.common.Sort;
import io.smallrye.mutiny.Uni;

public class CommonStatelessPanacheQueryImpl<Entity> extends CommonAbstractPanacheQueryImpl<Entity, Mutiny.StatelessSession> {

    protected Uni<Mutiny.StatelessSession> em;

    public CommonStatelessPanacheQueryImpl(Uni<Mutiny.StatelessSession> em, Class<?> entityClass, String query,
            String originalQuery, Sort sort,
            Object paramsArrayOrMap) {
        super(em, entityClass, query, originalQuery, sort, paramsArrayOrMap);
    }

    /**
     * Constructor for restriction-based queries
     */
    public CommonStatelessPanacheQueryImpl(Uni<Mutiny.StatelessSession> em, Class<?> entityClass, String query,
            Restriction<?> restriction) {
        super(em, entityClass, query, restriction);
    }

    protected CommonStatelessPanacheQueryImpl(CommonStatelessPanacheQueryImpl<?> previousQuery, String newQueryString,
            String customCountQueryForSpring, Class<?> projectionType) {
        super(previousQuery, newQueryString, customCountQueryForSpring, projectionType);
    }

    @Override
    public <NewEntity> CommonStatelessPanacheQueryImpl<NewEntity> project(Class<NewEntity> type) {
        return (CommonStatelessPanacheQueryImpl<NewEntity>) super.project(type);
    }

    @Override
    protected <T> CommonAbstractPanacheQueryImpl<T, Mutiny.StatelessSession> newQuery(String query,
            String customCountQueryForSpring, Class<T> type) {
        return new CommonStatelessPanacheQueryImpl<>(this, query, customCountQueryForSpring, type);
    }

    @Override
    protected Filter enableFilter(Mutiny.StatelessSession session, String filter) {
        // FIXME
        throw new UnsupportedOperationException("Not supported yet upstream");
        //        return session.enableFilter(filter);
    }

    @Override
    protected void disableFilter(Mutiny.StatelessSession session, String filter) {
        // FIXME
        throw new UnsupportedOperationException("Not supported yet upstream");
        //        session.disableFilter(filter);
    }

    @Override
    protected CriteriaBuilder getCriteriaBuilder(Mutiny.StatelessSession session) {
        return session.getCriteriaBuilder();
    }

    @Override
    protected <R> Mutiny.SelectionQuery<R> createCriteriaQuery(Mutiny.StatelessSession session, CriteriaQuery<R> criteria) {
        return session.createQuery(criteria);
    }
}
