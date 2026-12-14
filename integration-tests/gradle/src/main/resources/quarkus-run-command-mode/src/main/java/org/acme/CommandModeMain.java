package org.acme;

import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;

/**
 * A command mode application that exits right away, so that {@code quarkusRun} terminates on its own.
 */
@QuarkusMain
public class CommandModeMain implements QuarkusApplication {

    public static final String MARKER = "quarkus-run-command-mode executed";

    @Override
    public int run(String... args) {
        System.out.println(MARKER);
        return 0;
    }
}
