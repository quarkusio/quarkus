package io.quarkus.smallrye.openapi.deployment.devui;

import java.util.Optional;

import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.devjsonrpc.spi.JsonRPCProvidersBuildItem;
import io.quarkus.devui.spi.DevContextBuildItem;
import io.quarkus.devui.spi.page.CardPageBuildItem;
import io.quarkus.devui.spi.page.Page;
import io.quarkus.smallrye.openapi.common.deployment.SmallRyeOpenApiConfig;
import io.quarkus.smallrye.openapi.runtime.dev.OpenApiJsonRpcService;
import io.quarkus.swaggerui.deployment.SwaggerUiConfig;
import io.quarkus.vertx.http.deployment.NonApplicationRootPathBuildItem;
import io.quarkus.vertx.http.runtime.management.ManagementInterfaceBuildTimeConfig;
import io.smallrye.config.Config;

@BuildSteps(onlyIf = IsLocalDevelopment.class)
public class OpenApiDevUIProcessor {

    @BuildStep
    public CardPageBuildItem pages(NonApplicationRootPathBuildItem nonApplicationRootPathBuildItem,
            ManagementInterfaceBuildTimeConfig managementBuildTimeConfig,
            Optional<DevContextBuildItem> devContextBuildItem,
            SwaggerUiConfig swaggerUiConfig,
            SmallRyeOpenApiConfig openApiConfig) {

        boolean management = managementBuildTimeConfig.enabled() && openApiConfig.managementEnabled();
        String devUIContextRoot = devContextBuildItem.map(DevContextBuildItem::getDevUIContextRoot).orElse("");
        String uiPath = resolveUrl(nonApplicationRootPathBuildItem, management, devUIContextRoot, swaggerUiConfig.path());

        Config c = Config.get();
        CardPageBuildItem cardPageBuildItem = new CardPageBuildItem();
        if (c.getOptionalValue("quarkus.swagger-ui.enabled", Boolean.class).orElse(Boolean.TRUE)) {
            cardPageBuildItem.addPage(Page.externalPageBuilder("Swagger UI")
                    .url(uiPath + "/index.html?embed=true", uiPath)
                    .isHtmlContent()
                    .icon("font-awesome-solid:signs-post"));
        }

        cardPageBuildItem.addLibraryVersion("io.smallrye", "smallrye-open-api-jaxrs", "SmallRye OpenAPI",
                "https://github.com/smallrye/smallrye-open-api");

        cardPageBuildItem.addLibraryVersion("org.eclipse.microprofile.openapi", "microprofile-openapi-api",
                "MicroProfile OpenAPI", "https://github.com/microprofile/microprofile-open-api");
        cardPageBuildItem.setLogo("openapi_logo.png", "openapi_logo.png");

        openApiConfig.documents().forEach((documentName, documentConfig) -> {

            String schemaPath = resolveUrl(nonApplicationRootPathBuildItem, management, devUIContextRoot,
                    documentConfig.path());

            String jsonSchema = schemaPath + "?format=json";
            if (SmallRyeOpenApiConfig.DEFAULT_DOCUMENT_NAME.equals(documentName)) {
                cardPageBuildItem.addPage(Page.externalPageBuilder("Schema yaml")
                        .url(schemaPath, schemaPath)
                        .isYamlContent()
                        .icon("font-awesome-solid:file-lines"));

                cardPageBuildItem.addPage(Page.externalPageBuilder("Schema json")
                        .url(jsonSchema, jsonSchema)
                        .isJsonContent()
                        .icon("font-awesome-solid:file-code"));
            } else {
                cardPageBuildItem.addPage(Page.externalPageBuilder("Schema yaml " + documentName)
                        .url(schemaPath, schemaPath)
                        .isYamlContent()
                        .icon("font-awesome-solid:file-lines"));

                cardPageBuildItem.addPage(Page.externalPageBuilder("Schema json " + documentName)
                        .url(jsonSchema, jsonSchema)
                        .isJsonContent()
                        .icon("font-awesome-solid:file-code"));
            }
        });

        cardPageBuildItem.addPage(Page.assistantPageBuilder()
                .title("Generate clients for default OpenAPI document")
                .componentLink("qwc-openapi-generate-client.js"));

        return cardPageBuildItem;
    }

    /**
     * @return the URL to link to the endpoint: a {@code quarkus://} URL if it is served by the management interface, or its
     *         path in the main HTTP server
     */
    private static String resolveUrl(
            NonApplicationRootPathBuildItem nonApplicationRootPath,
            boolean management,
            String devUIContextRoot,
            String path) {
        if (management) {
            // The Dev UI context root only applies to the main HTTP server
            return nonApplicationRootPath.resolveManagementUrl(path);
        }
        return devUIContextRoot + nonApplicationRootPath.resolvePath(path);
    }

    @BuildStep
    JsonRPCProvidersBuildItem createJsonRPCService() {
        return new JsonRPCProvidersBuildItem(OpenApiJsonRpcService.class);
    }

}
