package io.quarkus.hibernate.reactive.log;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.Level;
import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.hibernate.reactive.logging.internal.BootInfoLogging;
import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.hibernate.reactive.MyEntity;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Checks that the user can set the level of the Hibernate Reactive startup information back to INFO.
 */
public class BootInfoLogLevelInfoTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClass(MyEntity.class)
                    .addAsResource("application.properties"))
            .overrideRuntimeConfigKey("quarkus.log.category.\"" + BootInfoLogging.CATEGORY_NAME + "\".level", "INFO")
            .setLogRecordPredicate(record -> BootInfoLogging.CATEGORY_NAME.equals(record.getLoggerName()))
            .assertLogRecords(records -> assertThat(records)
                    .filteredOn(record -> record.getLevel().intValue() == Level.INFO.intValue())
                    .extracting(LogRecord::getMessage)
                    .anySatisfy(message -> assertThat(message).startsWith("HR000001")));

    @Inject
    Mutiny.SessionFactory factory;

    @Test
    public void applicationStarts() {
        assertThat(factory).isNotNull();
    }
}
