package io.quarkus.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class StartupStepTimingTest {

    private static final Pattern TIMING = Pattern.compile("Build step \\S+\\.\\S+ completed in: \\d+ms");

    @RegisterExtension
    static final QuarkusProdModeTest app = new QuarkusProdModeTest()
            .setApplicationName("startup-timing")
            .setApplicationVersion("1.0")
            .setRun(true);

    @Test
    void printsStepTimesOnlyWhenEnabled() {
        assertFalse(TIMING.matcher(app.getStartupConsoleOutput()).find());
        app.stop();
        app.setJVMArgs(List.of("-Dquarkus.debug.print-startup-times=true"));
        app.start();
        String output = app.getStartupConsoleOutput();
        assertTrue(TIMING.matcher(output).results().count() > 1, output);
    }
}
