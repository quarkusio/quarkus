package io.quarkus.smallrye.health.test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasKey;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.deployment.spi.ControlPlanePathBuildItem;

/**
 * The paths of the health endpoints are the ones of the main HTTP server, if the endpoints are excluded from the
 * management interface.
 */
class HealthNotOnManagementInterfaceTest {
    private static final String EXEMPT_PATHS = "exempt-paths.txt";

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(BasicHealthCheck.class, OpenApiRoute.class))
            .addBuildChainCustomizer(writeExemptPaths())
            .overrideConfigKey("quarkus.http.root-path", "/app")
            .overrideConfigKey("quarkus.management.enabled", "true")
            .overrideConfigKey("quarkus.smallrye-health.management.enabled", "false")
            .overrideConfigKey("quarkus.smallrye-health.openapi.included", "true")
            .overrideConfigKey("quarkus.smallrye-openapi.management.enabled", "false");

    @Test
    void healthProbesAreExemptFromLoadShedding() throws IOException {
        try (InputStream paths = Thread.currentThread().getContextClassLoader().getResourceAsStream(EXEMPT_PATHS)) {
            assertEquals(List.of("/app/q/health/live", "/app/q/health/ready", "/app/q/health/started"),
                    new String(paths.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        }
        given().basePath("/").get("/app/q/health/live").then().statusCode(200);
    }

    @Test
    void healthEndpointsAreInOpenApiDocument() {
        given().basePath("/").accept("application/json")
                .get("/app/q/openapi")
                .then()
                .statusCode(200)
                .body("paths", hasKey("/app/q/health"))
                .body("paths", hasKey("/app/q/health/live"));
    }

    private static Consumer<BuildChainBuilder> writeExemptPaths() {
        return builder -> builder.addBuildStep(new BuildStep() {
            @Override
            public void execute(BuildContext context) {
                String paths = context.consumeMulti(ControlPlanePathBuildItem.class).stream()
                        .map(ControlPlanePathBuildItem::getPath)
                        .sorted()
                        .collect(Collectors.joining("\n"));
                context.produce(new GeneratedResourceBuildItem(EXEMPT_PATHS, paths.getBytes(StandardCharsets.UTF_8)));
            }
        }).consumes(ControlPlanePathBuildItem.class).produces(GeneratedResourceBuildItem.class).build();
    }
}
