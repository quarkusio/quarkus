package io.quarkus.arc.test.devservices;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.Level;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.deployment.builditem.DevServicesResultBuildItem;
import io.quarkus.deployment.builditem.Startable;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev services are started by quarkus-devservices-deployment, which is not on the classpath of this module.
 */
public class DevServiceWithoutLauncherTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .addBuildChainCustomizer(builder -> builder.addBuildStep(new BuildStep() {
                @Override
                public void execute(BuildContext context) {
                    context.produce(DevServicesResultBuildItem.owned()
                            .feature("my-extension")
                            .startable(UnexpectedStartable::new)
                            .build());
                }
            }).produces(DevServicesResultBuildItem.class).build())
            .setLogRecordPredicate(record -> record.getLevel().intValue() >= Level.WARNING.intValue())
            .assertLogRecords(records -> assertThat(records)
                    .anySatisfy(record -> assertThat(record.getMessage())
                            .contains("my-extension", "io.quarkus:quarkus-devservices ",
                                    "io.quarkus:quarkus-devservices-deployment")));

    @Test
    void shouldWarnThatTheDevServiceIsNotStarted() {
    }

    static class UnexpectedStartable implements Startable {

        @Override
        public void start() {
            throw new IllegalStateException("quarkus-devservices-deployment is on the classpath");
        }

        @Override
        public String getConnectionInfo() {
            return null;
        }

        @Override
        public String getContainerId() {
            return null;
        }

        @Override
        public void close() {
        }
    }
}
