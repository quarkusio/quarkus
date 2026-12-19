package io.quarkus.agroal.spi;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * Declares a default SQL query the Agroal Dev UI should use, for a given database kind,
 * to decide which tables to include when exporting an insert script.
 * <p>
 * JDBC driver extensions produce this so that each database can supply its own default
 * rather than hardcoding it in the Dev UI. The query text is declared at build time and
 * executed at runtime on the live connection. A result row may have two columns
 * {@code (schema_name, table_name)}, or a single column with either a table name or a
 * {@code schema.table} identifier.
 * <p>
 * The query is used only when {@code quarkus.datasource.jdbc.dev-ui-tables-sql} is not set
 * for that datasource. If neither the property nor a default is present, the export
 * includes every table reported as {@code TABLE} except {@code INFORMATION_SCHEMA}.
 */
public final class JdbcDevUiTablesSqlBuildItem extends MultiBuildItem {

    private final String dbKind;

    private final String tablesSql;

    public JdbcDevUiTablesSqlBuildItem(String dbKind, String tablesSql) {
        this.dbKind = dbKind;
        this.tablesSql = tablesSql;
    }

    public String getDbKind() {
        return dbKind;
    }

    public String getTablesSql() {
        return tablesSql;
    }
}
