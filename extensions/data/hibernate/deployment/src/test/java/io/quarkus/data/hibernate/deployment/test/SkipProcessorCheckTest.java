package io.quarkus.data.hibernate.deployment.test;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * The missing processor marker is not reported when the check is disabled.
 */
public class SkipProcessorCheckTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    // note: the processor marker is deliberately missing
                    .addAsResource("application-test.properties", "application.properties")
                    .addClasses(MyEntity.class, MyEntity_.class, _MyEntity.class,
                            _MyEntity._ManagedBlockingQueries.class,
                            _MyEntity._FindOnlyRepo.class))
            .overrideConfigKey("quarkus.data.hibernate.skip-processor-check", "true");

    @Test
    public void test() {
        // the application starts
    }
}
