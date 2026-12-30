package io.quarkus.vertx.http.testrunner.intercepted;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.ContinuousTestingTestUtils;
import io.quarkus.test.ContinuousTestingTestUtils.TestStatus;
import io.quarkus.test.QuarkusDevModeTest;

public class TestOfInterceptedCallTestCase {

    @RegisterExtension
    static QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(Guarded.class, GuardedInterceptor.class, GuardedService.class)
                    .add(new StringAsset(ContinuousTestingTestUtils.appProperties()), "application.properties"))
            .setTestArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addClasses(GuardedServiceET.class));

    @Test
    public void testsOfInterceptedCallRunAgainWhenTheBeanChanges() {
        ContinuousTestingTestUtils utils = new ContinuousTestingTestUtils();
        TestStatus ts = utils.waitForNextCompletion();
        assertThat(ts.getTestsPassed()).isEqualTo(2L);

        test.modifySourceFile(GuardedService.class, s -> s.replace("@Guarded", ""));
        ts = utils.waitForNextCompletion();

        assertThat(ts.getTestsFailed()).isEqualTo(2L);
    }
}
