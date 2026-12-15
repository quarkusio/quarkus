package io.quarkus.vertx.http.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import jakarta.inject.Inject;

import org.awaitility.Awaitility;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.HttpServer;
import io.quarkus.vertx.http.deployment.NonApplicationRootPathBuildItem;
import io.quarkus.vertx.http.deployment.RouteBuildItem;
import io.vertx.core.Handler;
import io.vertx.ext.web.RoutingContext;

public class ManagementConnectionLimitsTest {
    private static final String APP_PROPS = """
            quarkus.management.enabled=true
            quarkus.management.limits.max-connections=1
            """;

    @RegisterExtension
    static final QuarkusExtensionTest CONFIG = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addAsResource(new StringAsset(APP_PROPS), "application.properties"))
            .addBuildChainCustomizer(buildCustomizer());

    static Consumer<BuildChainBuilder> buildCustomizer() {
        return builder -> builder.addBuildStep(new BuildStep() {
            @Override
            public void execute(BuildContext context) {
                NonApplicationRootPathBuildItem buildItem = context.consume(NonApplicationRootPathBuildItem.class);
                context.produce(buildItem.routeBuilder()
                        .management()
                        .route("hello")
                        .handler(new HelloHandler())
                        .build());
            }
        }).produces(RouteBuildItem.class)
                .consumes(NonApplicationRootPathBuildItem.class)
                .build();
    }

    public static class HelloHandler implements Handler<RoutingContext> {
        @Override
        public void handle(RoutingContext rc) {
            rc.response().end("hello");
        }
    }

    @Inject
    HttpServer server;

    @Test
    public void testConnectionLimits() throws Exception {
        int port = server.getManagementPort();
        byte[] data = new byte[4096];
        try (Socket one = new Socket("localhost", port)) {
            one.getOutputStream().write("GET /q/hello HTTP/1.1\r\nHost: localhost\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            StringBuilder sb = new StringBuilder();
            while (!sb.toString().endsWith("hello")) {
                int j = one.getInputStream().read(data);
                assertThat(j).as("first connection response").isPositive();
                sb.append(new String(data, 0, j, StandardCharsets.US_ASCII));
            }

            int res;
            try (Socket two = new Socket("localhost", port)) {
                two.setSoTimeout(5000);
                two.getOutputStream().write("GET /q/hello HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                res = two.getInputStream().read(data);
            } catch (IOException expected) {
                res = -1;
            }
            assertThat(res).as("second connection with max-connections=1").isNotPositive();
        }

        Awaitility.waitAtMost(10, TimeUnit.SECONDS).pollInterval(100, TimeUnit.MILLISECONDS).untilAsserted(() -> {
            try (Socket two = new Socket("localhost", port)) {
                two.getOutputStream().write("GET /q/hello HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                assertThat(new String(two.getInputStream().readAllBytes(), StandardCharsets.US_ASCII)).endsWith("hello");
            }
        });
    }
}
