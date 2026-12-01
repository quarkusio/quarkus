package io.quarkus.devui.devmcp;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devmcp.runtime.DevMcpRecorder;
import io.quarkus.test.QuarkusDevModeTest;

/**
 * Checks that the Dev MCP endpoint path is logged at startup when the Dev MCP server is enabled, so that external tools
 * can discover it.
 */
public class DevMcpEndpointLogTest {

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("quarkus.dev-mcp.enabled=true\n"),
                    "application.properties"))
            .setLogRecordPredicate(r -> DevMcpRecorder.class.getName().equals(r.getLoggerName()));

    @Test
    public void testEndpointIsLogged() {
        assertThat(test.getLogRecords()).anySatisfy(r -> {
            assertThat(r.getMessage()).contains("Dev MCP available at");
            assertThat(r.getParameters()).containsExactly("/q/dev-mcp");
        });
    }
}
