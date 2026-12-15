package io.quarkus.funqy.test;

import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * With a preallocated body buffer, the body handler gives an empty request body for {@code Content-Length: 0}.
 */
public class BinaryNoDataPreallocatedBodyTest extends BinaryNoDataTestBase {
    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(NoDataCloudEvents.class, ExposedCloudEvents.TestBean.class))
            .overrideRuntimeConfigKey("quarkus.http.body.preallocate-body-buffer", "true");
}
