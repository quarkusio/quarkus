package io.quarkus.devui;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import io.quarkus.value.registry.ValueRegistry;
import io.quarkus.vertx.http.HttpServer;

/**
 * The Dev UI resolves the URLs that refer to a server of the application at runtime.
 */
public class AddressJsonRPCServiceTest extends DevUIJsonRPCTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest().withEmptyApplication();

    public AddressJsonRPCServiceTest() {
        super("devui-address");
    }

    @Test
    void resolvesToWhereTheServerIsListening(ValueRegistry valueRegistry) throws Exception {
        int port = valueRegistry.get(HttpServer.LOCAL_BASE_URI).getPort();

        String url = executeJsonRPCMethod(String.class, "resolve", Map.of("url", "quarkus://vertx-http/q/dev-ui?a=b"));

        assertThat(url).isEqualTo("http://localhost:" + port + "/q/dev-ui?a=b");
    }

    @Test
    void otherUrlsAreNotChanged() throws Exception {
        assertThat(executeJsonRPCMethod(String.class, "resolve", Map.of("url", "/q/health"))).isEqualTo("/q/health");
        assertThat(executeJsonRPCMethod(String.class, "resolve", Map.of("url", "https://quarkus.io/guides")))
                .isEqualTo("https://quarkus.io/guides");
    }
}
