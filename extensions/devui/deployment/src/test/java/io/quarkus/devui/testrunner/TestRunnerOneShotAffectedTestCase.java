package io.quarkus.devui.testrunner;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import tools.jackson.databind.JsonNode;

public class TestRunnerOneShotAffectedTestCase extends DevUIJsonRPCTest {

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(HelloResource.class, UnitService.class)
                    .add(new StringAsset(
                            "quarkus.test.continuous-testing=disabled\nquarkus.console.basic=true\nquarkus.console.disable-input=true\n"),
                            "application.properties"))
            .setTestArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(SimpleET.class, UnitET.class));

    public TestRunnerOneShotAffectedTestCase() {
        super("devui-testing");
    }

    /**
     * Of the four tests, three fail in the first run and are always run again. The fourth,
     * {@code SimpleET.testGreetingEndpoint}, passes and does not use {@code UnitService}, so a change
     * to {@code UnitService} must not run it.
     */
    @Test
    public void runAffectedTestsSkipsThePassingTestThatDoesNotUseTheChangedClass() throws Exception {
        JsonNode all = super.executeJsonRPCMethod("runTests");
        assertThat(testsRun(all)).isEqualTo(4);
        assertThat(all.get("currentPassedCount").asLong()).isEqualTo(1);

        test.modifySourceFile(UnitService.class, s -> s.replace("unit", "UNIT"));

        JsonNode affected = super.executeJsonRPCMethod("runAffectedTests");
        assertThat(affected.get("usageDataAvailable").asBoolean()).isTrue();
        assertThat(testsRun(affected)).isEqualTo(3);
    }

    private static long testsRun(JsonNode result) {
        return result.get("currentPassedCount").asLong() + result.get("currentFailedCount").asLong()
                + result.get("currentSkippedCount").asLong();
    }
}
