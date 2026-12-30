package io.quarkus.arc.test.logging;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.LogRecordAssertions;
import io.quarkus.test.QuarkusExtensionTest;

class LogRecordParametersTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(Logging.class))
            .overrideConfigKey("quarkus.log.category.\"" + Logging.class.getName() + "\".level", "DEBUG")
            .setLogRecordPredicate(record -> Logging.class.getName().equals(record.getLoggerName()))
            .assertLogRecords(records -> {
                LogRecordAssertions.assertLogged(records, "Some message %s", "someparam");
                LogRecordAssertions.assertNotLogged(records, "Some message %s", "other");
            });

    public static class Logging {
        static final Logger LOG = Logger.getLogger(Logging.class);
    }

    @Test
    void logsParameterizedMessage() {
        Logging.LOG.debugf("Some message %s", "someparam");
    }
}
