package io.quarkus.panache.hibernate.common.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import org.hibernate.query.SortDirection;
import org.hibernate.query.restriction.Restriction;

import io.quarkus.panache.common.exception.PanacheQueryException;

public class PanacheJpaUtil {

    // match SELECT DISTINCT? id (AS id)? (, id (AS id)?)*
    static final Pattern SELECT_PATTERN = Pattern.compile(
            "^\\s*SELECT\\s+((?:DISTINCT\\s+)?\\w+(?:\\.\\w+)*)(?:\\s+AS\\s+\\w+)?(\\s*,\\s*\\w+(?:\\.\\w+)*(?:\\s+AS\\s+\\w+)?)*\\s+(.*)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    // match FROM
    static final Pattern FROM_PATTERN = Pattern.compile("^\\s*FROM\\s+.*",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    public static String getEntityName(Class<?> entityClass) {
        // FIXME: not true?
        // Escape the entity name just in case some keywords are used
        // in package names that will prevent ORM from executing a query
        return '`' + entityClass.getName() + '`';
    }

    /**
     * Removes \n, \r and outside spaces, and turns to lower case. DO NOT USE the result to pass it on to ORM,
     * because the query is likely to be invalid since we replace newlines even if they
     * are in quoted strings. This is only useful to analyse the start of the query for
     * quick processing. NEVER use this to pass it to the DB or to replace user queries.
     */
    public static String trimForAnalysis(String query) {
        // first replace single chars \n\r\t to spaces
        // turn to lower case
        String ret = query.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').toLowerCase(Locale.ROOT);
        // if we have more than one space, replace with one
        if (ret.indexOf("  ") != -1) {
            ret = ret.replaceAll("\\s+", " ");
        }
        // replace outer spaces
        return ret.trim();
    }

    public static String createFindQuery(Class<?> entityClass, String query, int paramCount) {
        if (query == null) {
            return "FROM " + getEntityName(entityClass);
        }

        String trimmedForAnalysis = trimForAnalysis(query);
        if (trimmedForAnalysis.isEmpty()) {
            return "FROM " + getEntityName(entityClass);
        }

        if (trimmedForAnalysis.startsWith("from ")
                || trimmedForAnalysis.startsWith("select ")
                || trimmedForAnalysis.startsWith("with ")) {
            return query;
        }
        if (trimmedForAnalysis.startsWith("order by ")
                || trimmedForAnalysis.startsWith("where ")) {
            return "FROM " + getEntityName(entityClass) + " " + query;
        }
        if (trimmedForAnalysis.indexOf(' ') == -1 && trimmedForAnalysis.indexOf('=') == -1 && paramCount == 1) {
            query += " = ?1";
        }
        return "FROM " + getEntityName(entityClass) + " WHERE " + query;
    }

    public static boolean isNamedQuery(String query) {
        if (query == null || query.isEmpty()) {
            return false;
        }
        return query.charAt(0) == '#';
    }

    public static String createQueryForCount(Class<?> entityClass, String query, int paramCount) {
        if (query == null || query.isEmpty())
            return "FROM " + getEntityName(entityClass);

        String trimmedForAnalysis = trimForAnalysis(query);
        if (trimmedForAnalysis.isEmpty())
            return "FROM " + getEntityName(entityClass);

        // assume these have valid select clauses and let them through
        if (trimmedForAnalysis.startsWith("select ")
                || trimmedForAnalysis.startsWith("with ")
                || trimmedForAnalysis.startsWith("from ")) {
            return query;
        }
        if (trimmedForAnalysis.startsWith("where ")) {
            return "FROM " + getEntityName(entityClass) + " " + query;
        }
        if (trimmedForAnalysis.startsWith("order by ")) {
            // ignore it
            return "FROM " + getEntityName(entityClass);
        }
        if (trimmedForAnalysis.indexOf(' ') == -1 && trimmedForAnalysis.indexOf('=') == -1 && paramCount == 1) {
            query += " = ?1";
        }
        return "FROM " + getEntityName(entityClass) + " WHERE " + query;
    }

    public static String createUpdateQuery(Class<?> entityClass, String query, int paramCount) {
        if (query == null) {
            throw new PanacheQueryException("Query string cannot be null");
        }

        String trimmedForAnalysis = trimForAnalysis(query);
        if (trimmedForAnalysis.isEmpty()) {
            throw new PanacheQueryException("Query string cannot be empty");
        }

        // backwards compat trying to be helpful, remove the from
        if (trimmedForAnalysis.startsWith("update from")) {
            // find the original from and skip it
            int index = query.toLowerCase(Locale.ROOT).indexOf("from");
            return "update " + query.substring(index + 4);
        }
        if (trimmedForAnalysis.startsWith("update ")) {
            return query;
        }
        if (trimmedForAnalysis.startsWith("from ")) {
            // find the original from and skip it
            int index = query.toLowerCase(Locale.ROOT).indexOf("from");
            return "UPDATE " + query.substring(index + 4);
        }
        if (trimmedForAnalysis.indexOf(' ') == -1 && trimmedForAnalysis.indexOf('=') == -1 && paramCount == 1) {
            query += " = ?1";
        }
        if (trimmedForAnalysis.startsWith("set ")) {
            return "UPDATE " + getEntityName(entityClass) + " " + query;
        }
        return "UPDATE " + getEntityName(entityClass) + " SET " + query;
    }

    public static String createDeleteQuery(Class<?> entityClass, String query, int paramCount) {
        if (query == null)
            return "DELETE FROM " + getEntityName(entityClass);

        String trimmedForAnalysis = trimForAnalysis(query);
        if (trimmedForAnalysis.isEmpty())
            return "DELETE FROM " + getEntityName(entityClass);

        if (trimmedForAnalysis.startsWith("delete ")) {
            return query;
        }
        if (trimmedForAnalysis.startsWith("from ")) {
            return "DELETE " + query;
        }
        if (trimmedForAnalysis.startsWith("order by ")) {
            // ignore it
            return "DELETE FROM " + getEntityName(entityClass);
        }
        if (trimmedForAnalysis.indexOf(' ') == -1 && trimmedForAnalysis.indexOf('=') == -1 && paramCount == 1) {
            query += " = ?1";
        }
        return "DELETE FROM " + getEntityName(entityClass) + " WHERE " + query;
    }

    public static String toOrderBy(io.quarkus.panache.common.Sort sort) {
        if (sort == null) {
            return null;
        }
        if (sort.getColumns().size() == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" ORDER BY ");
        for (int i = 0; i < sort.getColumns().size(); i++) {
            io.quarkus.panache.common.Sort.Column column = sort.getColumns().get(i);
            if (i > 0)
                sb.append(" , ");

            // Get the column name (escaped or not)
            String columnRef;
            if (sort.isEscapingEnabled()) {
                columnRef = escapeColumnName(column.getName()).toString();
            } else {
                columnRef = column.getName();
            }

            // Wrap in LOWER() if case-insensitive
            if (column.isIgnoreCase()) {
                sb.append("LOWER(").append(columnRef).append(")");
            } else {
                sb.append(columnRef);
            }

            if (column.getDirection() != io.quarkus.panache.common.Sort.Direction.Ascending) {
                sb.append(" DESC");
            }

            if (column.getNullPrecedence() != null) {
                if (column.getNullPrecedence() == io.quarkus.panache.common.Sort.NullPrecedence.NULLS_FIRST) {
                    sb.append(" NULLS FIRST");
                } else {
                    sb.append(" NULLS LAST");
                }
            }

        }
        return sb.toString();
    }

    /**
     * Convert Jakarta Data Sort to Jakarta Data Order.
     *
     * @param sort the Jakarta Data sort, may be null
     * @return the Jakarta Data order, or null if sort is null
     */
    public static <T> Order<T> toOrder(Sort<? super T> sort) {
        return sort == null ? null : Order.by(sort);
    }

    /**
     * Convert Jakarta Data Order to Panache Sort.
     *
     * @param order the Jakarta Data order, may be null
     * @return the Panache Sort, or null if order is null
     */
    public static <T> io.quarkus.panache.common.Sort toSort(Order<? super T> order) {
        if (order == null) {
            return null;
        }

        if (order.sorts().isEmpty()) {
            return io.quarkus.panache.common.Sort.empty();
        }

        io.quarkus.panache.common.Sort result = null;
        for (Sort<? super T> jdSort : order.sorts()) {
            String property = jdSort.property();
            io.quarkus.panache.common.Sort.Direction direction = jdSort.isAscending()
                    ? io.quarkus.panache.common.Sort.Direction.Ascending
                    : io.quarkus.panache.common.Sort.Direction.Descending;

            if (result == null) {
                result = io.quarkus.panache.common.Sort.by(property, direction);
            } else {
                result = result.and(property, direction);
            }

            // Preserve ignoreCase flag from Jakarta Data
            if (jdSort.ignoreCase()) {
                result.getColumns().get(result.getColumns().size() - 1).setIgnoreCase();
            }
        }

        return result;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static List<org.hibernate.query.Order<?>> toHibernateOrders(Class<?> entityClass,
            io.quarkus.panache.common.Sort sort) {
        if (sort == null || sort.getColumns().isEmpty()) {
            return List.of();
        }
        List<org.hibernate.query.Order<?>> orders = new ArrayList<>();
        for (io.quarkus.panache.common.Sort.Column column : sort.getColumns()) {
            SortDirection direction = column.getDirection() == io.quarkus.panache.common.Sort.Direction.Ascending
                    ? SortDirection.ASCENDING
                    : SortDirection.DESCENDING;
            org.hibernate.query.Order<?> order = org.hibernate.query.Order.by((Class) entityClass, column.getName(),
                    direction, column.isIgnoreCase());
            if (column.getNullPrecedence() == io.quarkus.panache.common.Sort.NullPrecedence.NULLS_FIRST) {
                order = order.withNullsFirst();
            } else if (column.getNullPrecedence() == io.quarkus.panache.common.Sort.NullPrecedence.NULLS_LAST) {
                order = order.withNullsLast();
            }
            orders.add(order);
        }
        return orders;
    }

    /**
     * Convert Panache Sort to Criteria API Orders, handling nested paths.
     *
     * @implNote Panache Sort does not support null precedence (unlike jakarta.data.Order).
     *           If null precedence is needed, it would require manual CASE expressions or using HQL instead,
     *           as JPA Criteria API does not provide null precedence controls.
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static List<jakarta.persistence.criteria.Order> toCriteriaOrders(Root<?> root, CriteriaBuilder builder,
            io.quarkus.panache.common.Sort sort, Class<?> entityClass) {
        if (sort == null || sort.getColumns().isEmpty()) {
            return List.of();
        }
        List<jakarta.persistence.criteria.Order> orders = new ArrayList<>();
        for (io.quarkus.panache.common.Sort.Column column : sort.getColumns()) {
            try {
                // Handle nested paths like "address.city"
                Path<?> path = getPath(root, column.getName());

                // Create the order with direction
                boolean ascending = column.getDirection() == io.quarkus.panache.common.Sort.Direction.Ascending;
                jakarta.persistence.criteria.Order order = ascending ? builder.asc(path) : builder.desc(path);

                // Note: null precedence is not supported in JPA Criteria API
                // If needed, it would require manual CASE expressions or using HQL instead

                orders.add(order);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(
                        "Invalid sort field '" + column.getName() + "' for entity " + entityClass.getName()
                                + ". Field does not exist or is not accessible.",
                        e);
            }
        }
        return orders;
    }

    /**
     * Get a Path from a Root, handling nested attributes like "address.city".
     */
    private static Path<?> getPath(Root<?> root, String attributeName) {
        Path<?> path = root;
        for (String part : attributeName.split("\\.")) {
            path = path.get(part);
        }
        return path;
    }

    /**
     * Converts a Hibernate restriction to a JPA predicate for the given root.
     *
     * @param restriction the restriction, whose type must match the entity type of the root
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static Predicate toPredicate(Restriction<?> restriction, Root<?> root, CriteriaBuilder builder) {
        return ((Restriction) restriction).toPredicate(root, builder);
    }

    private static StringBuilder escapeColumnName(String columnName) {
        StringBuilder sb = new StringBuilder();
        String[] path = columnName.split("\\.");
        for (int j = 0; j < path.length; j++) {
            if (j > 0)
                sb.append('.');
            sb.append('`').append(unquoteColumnName(path[j])).append('`');
        }
        return sb;
    }

    private static String unquoteColumnName(String columnName) {
        String unquotedColumnName;
        //Note HQL uses backticks to escape/quote special words that are used as identifiers
        if (columnName.charAt(0) == '`' && columnName.charAt(columnName.length() - 1) == '`') {
            unquotedColumnName = columnName.substring(1, columnName.length() - 1);
        } else {
            unquotedColumnName = columnName;
        }
        // Note we're not dealing with columns but with entity attributes so no backticks expected in unquoted column name
        if (unquotedColumnName.indexOf('`') >= 0) {
            throw new PanacheQueryException("Sort column name cannot have backticks");
        }
        return unquotedColumnName;
    }
}
