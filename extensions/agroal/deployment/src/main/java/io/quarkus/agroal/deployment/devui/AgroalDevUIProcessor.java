package io.quarkus.agroal.deployment.devui;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.quarkus.agroal.runtime.DataSourcesJdbcBuildTimeConfig;
import io.quarkus.agroal.runtime.dev.ui.DatabaseInspector;
import io.quarkus.agroal.runtime.dev.ui.DevUiTablesSqlDefaults;
import io.quarkus.agroal.spi.JdbcDevUiTablesSqlBuildItem;
import io.quarkus.assistant.runtime.dev.Assistant;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.datasource.common.runtime.DatabaseKind;
import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.dev.spi.DevModeType;
import io.quarkus.devjsonrpc.spi.JsonRPCProvidersBuildItem;
import io.quarkus.devui.spi.buildtime.BuildTimeActionBuildItem;
import io.quarkus.devui.spi.page.CardPageBuildItem;
import io.quarkus.devui.spi.page.Page;

@BuildSteps(onlyIf = IsLocalDevelopment.class)
class AgroalDevUIProcessor {

    @BuildStep
    void devUI(DataSourcesJdbcBuildTimeConfig config,
            BuildProducer<CardPageBuildItem> cardPageProducer,
            LaunchModeBuildItem launchMode) {

        CardPageBuildItem cardPageBuildItem = new CardPageBuildItem();
        cardPageBuildItem.setLogo("agroal_logo_dark.png", "agroal_logo_light.png");
        if (launchMode.getDevModeType().isPresent() && launchMode.getDevModeType().get().equals(DevModeType.LOCAL)) {
            if (config.devui().enabled()) {
                cardPageBuildItem.addPage(Page.webComponentPageBuilder()
                        .icon("font-awesome-solid:database")
                        .title("Database view")
                        .componentLink("qwc-agroal-datasource.js"));
            }
        }

        cardPageProducer.produce(cardPageBuildItem);
    }

    @BuildStep
    void createBuildTimeActions(BuildProducer<BuildTimeActionBuildItem> buildTimeActionProducer) {
        BuildTimeActionBuildItem bta = new BuildTimeActionBuildItem();

        bta.actionBuilder()
                .methodName("generateMoreData")
                .assistantFunction((a, p) -> {
                    Assistant assistant = (Assistant) a;
                    return assistant.assistBuilder()
                            .userMessage(ADD_DATA_MESSAGE)
                            .variables(p)
                            .responseType(MoreDataResponse.class)
                            .assist();
                }).build();

        buildTimeActionProducer.produce(bta);

    }

    @BuildStep
    JsonRPCProvidersBuildItem createJsonRPCService() {
        return new JsonRPCProvidersBuildItem(DatabaseInspector.class);
    }

    @BuildStep
    void defaultDevUiTablesSql(ServiceRegistrar serviceRegistrar,
            List<JdbcDevUiTablesSqlBuildItem> defaults) {
        Map<String, String> queries = new HashMap<>();
        for (JdbcDevUiTablesSqlBuildItem item : defaults) {
            String dbKind = DatabaseKind.normalize(item.getDbKind());
            if (dbKind == null || item.getTablesSql() == null || item.getTablesSql().isBlank()) {
                continue;
            }
            queries.put(dbKind, item.getTablesSql());
        }
        // The service lambda can only capture unmodifiable maps
        Map<String, String> capturedQueries = Map.copyOf(queries);
        serviceRegistrar
                .forService("io.quarkus.agroal.dev-ui.default-tables-sql")
                .onStart(ctx -> DevUiTablesSqlDefaults.set(capturedQueries));
    }

    private static final String ADD_DATA_MESSAGE = """
            Given the provided sql script:
            {{currentInsertScript}}
            Can you add 10 more inserts into the script and return the result
            (including the provided entries, so update the script) in the script field.
            """;

    final record MoreDataResponse(String script) {
    }

}
