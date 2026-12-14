package io.quarkus.data.hibernate.blocking;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.persistence.NonUniqueResultException;

import io.quarkus.data.hibernate.DataQuery;
import io.quarkus.panache.hibernate.common.runtime.PanacheJpaUtil;

public interface BlockingDataQuery<Entity>
        extends DataQuery<BlockingDataQuery<Entity>, Entity, Entity, List<Entity>, BlockingDataQuery<Entity>, Boolean, Long> {

    @Override
    BlockingDataQuery<Entity> sort(Order<? super Entity> order);

    @Override
    default BlockingDataQuery<Entity> sort(Sort<? super Entity> sort) {
        return sort(PanacheJpaUtil.toOrder(sort));
    }

    /**
     * Defines a projection class. This will transform the returned values into instances of the given type using the following
     * mapping rules:
     * <ul>
     * <li>If your query already selects some specific columns (starts with <code>select distinct? a, b, c…</code>) then we
     * transform
     * it into a query of the form: <code>select distinct? new ProjectionClass(a, b, c)…</code>. There must be a matching
     * constructor
     * that accepts the selected column types, in the right order.</li>
     * <li>If your query does not select any specific column (starts with <code>from…</code>) then we transform it into a query
     * of the form: <code>select new ProjectionClass(a, b, c…) from…</code>, where the selected columns are the parameters of
     * one of the projection class' constructors, using their names (or their {@link ProjectedFieldName} annotations), in the
     * same order as the constructor. The constructor is selected as follows:
     * <ol>
     * <li>The constructor annotated with {@link io.quarkus.hibernate.orm.panache.common.ProjectedConstructor}, if any.</li>
     * <li>Otherwise, the constructor with parameters annotated with {@link ProjectedFieldName}, if any.</li>
     * <li>Otherwise, the constructor with the fewest parameters, ignoring constructors without parameters,
     * synthetic constructors, and constructors whose parameter names are not available (the class must be compiled with
     * <code>-parameters</code>).</li>
     * </ol>
     * If more than one constructor matches the first applicable rule (for example two constructors annotated with
     * {@link io.quarkus.hibernate.orm.panache.common.ProjectedConstructor}, or two constructors tied for the
     * fewest parameters), or if no constructor is usable, a {@link PanacheQueryException} is thrown: annotate the constructor
     * to use with
     * {@link io.quarkus.hibernate.orm.panache.common.ProjectedConstructor} to disambiguate.</li>
     * <li>If this is already a project query of the form <code>select distinct? new…</code>, we throw a
     * {@link PanacheQueryException}</li>
     * </ul>
     *
     * @param type the projected class type
     * @return a new query with the same state as the previous one (params, page, range, lockMode, hints, ...) but a projected
     *         result of the type
     *         <code>type</code>
     * @throws PanacheQueryException if this represents an already-projected query, or if the projection constructor is
     *         ambiguous or cannot be determined
     */
    public <T> BlockingDataQuery<T> project(Class<T> type);

    /**
     * Returns the current page of results as a {@link Stream}.
     *
     * <p>
     * The returned stream holds open database resources, so it must be closed after use, preferably
     * with a try-with-resources statement, to release them promptly.
     *
     * @return the current page of results as a {@link Stream}.
     * @see #list()
     * @see #page(Page)
     * @see #page()
     */
    public Stream<Entity> stream();

    /**
     * Returns the first result of the current page index. This ignores the current page size to fetch
     * a single result.
     *
     * @return if found, an optional containing the entity, else <code>Optional.empty()</code>.
     * @see #singleResultOptional()
     */
    public Optional<Entity> firstResultOptional();

    /**
     * Executes this query for the current page and return a single result.
     *
     * @return if found, an optional containing the entity, else <code>Optional.empty()</code>.
     * @throws NonUniqueResultException if there are more than one result
     * @see #firstResultOptional()
     */
    public Optional<Entity> singleResultOptional();
}
