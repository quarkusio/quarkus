package io.quarkus.micrometer.deployment.devui;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.tests.DevUIBuildTimeDataTest;
import io.quarkus.test.QuarkusDevModeTest;

/**
 * The Dev UI pages of endpoints on the management interface must not contain a URL that is set at build time.
 */
public class ManagementPagesDevUITest extends DevUIBuildTimeDataTest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.management.enabled=true
                    quarkus.management.port=0
                    quarkus.management.root-path=/management
                    quarkus.devservices.enabled=false
                    """), "application.properties"));

    public ManagementPagesDevUITest() {
        super("devui");
    }

    @Test
    void prometheusPageRetrievesManagementUrlAtRuntime() throws Exception {
        String extensions = getBuildTimeData("extensions").toString();

        assertThat(extensions)
                .contains("\"dynamicUrlMethodName\":\"devui-address:resolve\"")
                .contains("\"dynamicUrlMethodNameParams\":\"url=quarkus%3A%2F%2Fvertx-management%2Fmanagement%2Fmetrics\"")
                .doesNotContain(":9000")
                .doesNotContain("\"externalUrl\":\"/management/metrics\"");
    }
}
