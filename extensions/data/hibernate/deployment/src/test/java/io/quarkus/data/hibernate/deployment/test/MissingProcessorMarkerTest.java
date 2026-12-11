package io.quarkus.data.hibernate.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Archives with repositories which do not contain the marker written by {@code quarkus-data-processor} were compiled
 * with another annotation processor (typically the plain {@code hibernate-processor}), which must be reported.
 */
public class MissingProcessorMarkerTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    // note: the processor marker is deliberately missing
                    .addAsResource("application-test.properties", "application.properties")
                    .addClasses(MyEntity.class, MyEntity_.class, _MyEntity.class,
                            _MyEntity._ManagedBlockingQueries.class,
                            _MyEntity._FindOnlyRepo.class))
            .assertException(t -> {
                assertThat(t).hasStackTraceContaining(ConfigurationException.class.getName())
                        .hasStackTraceContaining("was not compiled with the Quarkus Data annotation processor")
                        .hasStackTraceContaining("io.quarkus:quarkus-data-processor");
            });

    @Test
    public void test() {
        // should not be called, deployment must fail
    }
}
