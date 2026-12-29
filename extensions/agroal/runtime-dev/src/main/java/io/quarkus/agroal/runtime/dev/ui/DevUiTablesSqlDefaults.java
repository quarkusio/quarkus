package io.quarkus.agroal.runtime.dev.ui;

import java.util.Map;

/**
 * Holds default Dev UI tables-SQL queries contributed by JDBC driver extensions
 * ({@code JdbcDevUiTablesSqlBuildItem}) for the Agroal Dev UI insert-script export.
 */
public final class DevUiTablesSqlDefaults {

    private static volatile Map<String, String> queries = Map.of();

    private DevUiTablesSqlDefaults() {
    }

    public static void set(Map<String, String> queries) {
        DevUiTablesSqlDefaults.queries = queries;
    }

    static String get(String dbKind) {
        return queries.get(dbKind);
    }
}
