package io.quarkus.avro.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.BeforeDestroyed;
import jakarta.enterprise.event.Observes;

import org.apache.avro.specific.AvroGenerated;
import org.apache.avro.util.ClassSecurityValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * The SmallRye Kafka connector closes its consumers from a {@code @BeforeDestroyed(ApplicationScoped.class)} observer,
 * so Avro-generated classes must still be trusted at that point of the shutdown.
 */
public class AvroClassSecurityValidatorShutdownTest {

    private static final String TRUSTED_ON_BEFORE_DESTROYED = "avro-generated-class-trusted-on-before-destroyed";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(GeneratedRecord.class, KafkaConnectorLikeBean.class))
            .setAfterUndeployListener(
                    () -> assertThat(System.clearProperty(TRUSTED_ON_BEFORE_DESTROYED)).isEqualTo("true"));

    @Test
    void avroGeneratedClassIsTrustedWhileRunning() {
        assertThat(ClassSecurityValidator.getGlobal().isTrusted(GeneratedRecord.class)).isTrue();
    }

    @AvroGenerated
    public static class GeneratedRecord {
    }

    @ApplicationScoped
    public static class KafkaConnectorLikeBean {

        void terminate(@Observes @BeforeDestroyed(ApplicationScoped.class) Object event) {
            boolean trusted = ClassSecurityValidator.getGlobal().isTrusted(GeneratedRecord.class);
            System.setProperty(TRUSTED_ON_BEFORE_DESTROYED, Boolean.toString(trusted));
        }
    }
}
