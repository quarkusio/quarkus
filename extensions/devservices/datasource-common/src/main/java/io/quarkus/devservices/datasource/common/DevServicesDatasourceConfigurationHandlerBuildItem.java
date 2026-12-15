package io.quarkus.devservices.datasource.common;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

import io.quarkus.builder.item.MultiBuildItem;
import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.runtime.configuration.ConfigUtils;

/**
 * A handler that can map an automatic datasource to the relevant config properties.
 */
public final class DevServicesDatasourceConfigurationHandlerBuildItem extends MultiBuildItem {

    /**
     * The type of database this is for
     */
    private final String dbKind;
    /**
     * The function that provides the runtime config given a running DevServices database, for old model and discovered services
     */
    private final BiFunction<String, DevServicesDatasourceProvider.RunningDevServicesDatasource, Map<String, String>> configProviderFunction;

    // These two functions could possibly be consolidated
    private final Function<String, Map<String, Function<DatasourceStartable, String>>> deferredConfigProviderFunction;

    /**
     * Function that checks if a given datasource has been configured. If it has been configured generally the
     * DevServices will not be started.
     */
    private final Predicate<String> checkConfiguredFunction;

    public DevServicesDatasourceConfigurationHandlerBuildItem(String dbKind,
            BiFunction<String, DevServicesDatasourceProvider.RunningDevServicesDatasource, Map<String, String>> configProviderFunction,
            Function<String, Map<String, Function<DatasourceStartable, String>>> deferredConfigProviderFunction,
            Predicate<String> checkConfiguredFunction) {
        this.dbKind = dbKind;
        this.configProviderFunction = configProviderFunction;
        this.deferredConfigProviderFunction = deferredConfigProviderFunction;
        this.checkConfiguredFunction = checkConfiguredFunction;
    }

    public BiFunction<String, DevServicesDatasourceProvider.RunningDevServicesDatasource, Map<String, String>> getConfigProviderFunction() {
        return configProviderFunction;
    }

    public String getDbKind() {
        return dbKind;
    }

    public Predicate<String> getCheckConfiguredFunction() {
        return checkConfiguredFunction;
    }

    public Function<String, Map<String, Function<DatasourceStartable, String>>> getDeferredConfigProviderFunction() {
        return deferredConfigProviderFunction;
    }

    public static DevServicesDatasourceConfigurationHandlerBuildItem jdbc(String dbKind) {
        return new DevServicesDatasourceConfigurationHandlerBuildItem(dbKind, jdbcProviderFunction(), (dsName) -> {
            Function<DatasourceStartable, String> function = s -> s.runningDevServicesDatasource().jdbcUrl();
            return Map.of(DataSourceUtil.dataSourcePropertyKey(dsName, "jdbc.url"), function);
        },
                new Predicate<>() {
                    @Override
                    public boolean test(String dsName) {
                        return ConfigUtils.isAnyPropertyPresent(datasourceURLPropNames(dsName));
                    }
                });
    }

    private static BiFunction<String, DevServicesDatasourceProvider.RunningDevServicesDatasource, Map<String, String>> jdbcProviderFunction() {
        return new BiFunction<>() {

            @Override
            public Map<String, String> apply(String dsName,
                    DevServicesDatasourceProvider.RunningDevServicesDatasource runningDevDb) {
                String url = runningDevDb.jdbcUrl();
                return Map.of(DataSourceUtil.dataSourcePropertyKey(dsName, "jdbc.url"), url);
            }

        };
    }

    private static BiFunction<String, DevServicesDatasourceProvider.RunningDevServicesDatasource, Map<String, String>> reactiveProviderFunction() {
        return new BiFunction<>() {
            @Override
            public Map<String, String> apply(String dsName,
                    DevServicesDatasourceProvider.RunningDevServicesDatasource runningDevDb) {
                String url = runningDevDb.reactiveUrl();
                return Map.of(DataSourceUtil.dataSourcePropertyKey(dsName, "reactive.url"), url);
            }
        };
    }

    private static List<String> datasourceURLPropNames(String dsName) {
        // the user may configure the URL with the quoted or the unquoted datasource name, so we check both.
        // Dev Services only sets the quoted name: SmallRye Config merges it with the properties the user set
        // with the unquoted name, so neither is ignored
        // see https://github.com/quarkusio/quarkus/issues/21387 and https://github.com/quarkusio/quarkus/issues/58802
        return DataSourceUtil.dataSourcePropertyKeys(dsName, "jdbc.url");
    }

    public static DevServicesDatasourceConfigurationHandlerBuildItem reactive(String dbKind) {
        return new DevServicesDatasourceConfigurationHandlerBuildItem(dbKind, reactiveProviderFunction(),
                (dsName) -> {
                    Function<DatasourceStartable, String> reactiveUrl = s -> s.runningDevServicesDatasource().reactiveUrl();

                    return Map.of(DataSourceUtil.dataSourcePropertyKey(dsName, "reactive.url"), reactiveUrl);
                }, new Predicate<>() {
                    @Override
                    public boolean test(String dsName) {
                        return ConfigUtils.isAnyPropertyPresent(datasourceReactiveURLPropNames(dsName));
                    }
                });
    }

    private static List<String> datasourceReactiveURLPropNames(String dsName) {
        return DataSourceUtil.dataSourcePropertyKeys(dsName, "reactive.url");
    }
}
