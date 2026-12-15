package io.quarkus.funqy.test;

import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * The body handler leaves the request body {@code null} when there is none.
 */
public class BinaryNoDataTest extends BinaryNoDataTestBase {
    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(NoDataCloudEvents.class, ExposedCloudEvents.TestBean.class));
}
