package io.quarkus.vertx.http.testrunner.profiles;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.ContinuousTestingTestUtils;
import io.quarkus.test.ContinuousTestingTestUtils.TestStatus;
import io.quarkus.test.QuarkusDevModeTest;

public class TestProfileOfUnaffectedTestTestCase {

    @RegisterExtension
    static QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(AlphaService.class, BetaService.class)
                    .add(new StringAsset(ContinuousTestingTestUtils.appProperties()), "application.properties"))
            .setTestArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(AlphaET.class, BetaET.class, BetaProfile.class));

    @AfterAll
    static void clearProfileUses() {
        System.clearProperty(BetaProfile.USES);
    }

    @Test
    public void testProfileIsNotSetUpWhenItsTestsDoNotRun() {
        ContinuousTestingTestUtils utils = new ContinuousTestingTestUtils();
        TestStatus ts = utils.waitForNextCompletion();
        assertThat(ts.getTestsPassed()).isEqualTo(4L);
        Integer usesAfterFirstRun = Integer.getInteger(BetaProfile.USES);
        assertThat(usesAfterFirstRun).isPositive();

        test.modifySourceFile(AlphaService.class, s -> s.replace("\"alpha\"", "\"alpha2\""));
        ts = utils.waitForNextCompletion();

        assertThat(ts.getTestsPassed()).isEqualTo(1L);
        assertThat(ts.getTotalTestsPassed()).isEqualTo(4L);
        assertThat(Integer.getInteger(BetaProfile.USES)).isEqualTo(usesAfterFirstRun);
    }
}
