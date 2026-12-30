package io.quarkus.resteasy.reactive.server.test.testrunner;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.ContinuousTestingTestUtils;
import io.quarkus.test.ContinuousTestingTestUtils.TestStatus;
import io.quarkus.test.QuarkusDevModeTest;

public class TestOfRejectedRequestTestCase {

    @RegisterExtension
    static QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(GuardedResource.class)
                    .add(new StringAsset(ContinuousTestingTestUtils.appProperties()), "application.properties"))
            .setTestArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addClasses(GuardedET.class));

    @Test
    public void testOfRejectedRequestRunsAgainWhenTheResourceChanges() {
        ContinuousTestingTestUtils utils = new ContinuousTestingTestUtils();
        TestStatus ts = utils.waitForNextCompletion();
        assertThat(ts.getTestsPassed()).isEqualTo(1L);

        test.modifySourceFile(GuardedResource.class, s -> s.replace("@RolesAllowed(\"admin\")", ""));
        ts = utils.waitForNextCompletion();

        assertThat(ts.getTestsFailed()).isEqualTo(1L);
    }
}
