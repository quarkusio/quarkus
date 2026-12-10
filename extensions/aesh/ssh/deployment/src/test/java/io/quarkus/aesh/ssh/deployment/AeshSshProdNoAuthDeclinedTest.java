package io.quarkus.aesh.ssh.deployment;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Option;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusProdModeTest;

/**
 * Verifies that in production mode the SSH terminal refuses to start without
 * authentication configured: the transport is skipped with an error naming the
 * configuration keys, while the application itself boots and exits normally.
 * <p>
 * In development and test mode the server keeps the documented open behavior
 * with a warning, covered by {@code AeshSshNoAuthWarningTest}.
 */
public class AeshSshProdNoAuthDeclinedTest {

    @RegisterExtension
    static final QuarkusProdModeTest config = new QuarkusProdModeTest()
            .withApplicationRoot(jar -> jar.addClasses(HelloCommand.class))
            .setApplicationName("ssh-prod-noauth-app")
            .setApplicationVersion("0.1-SNAPSHOT")
            .setExpectExit(true)
            .setRun(true)
            // The presence of the SSH extension counts as a remote transport,
            // which flips auto mode to console with the local console skipped —
            // a server-style app that never exits. Force runtime mode so the
            // application runs the command, exits, and the startup output can
            // be asserted. The SSH server bean starts (and declines)
            // regardless of the aesh execution mode.
            .overrideConfigKey("quarkus.aesh.mode", "runtime");

    @Test
    public void testServerDeclinedWithoutAuthInProduction() {
        String output = config.getStartupConsoleOutput();
        Assertions.assertThat(config.getExitCode())
                .as("The application must boot normally; only the transport is skipped")
                .isZero();
        Assertions.assertThat(output)
                .as("The decline must name the missing authentication configuration keys")
                .contains("Aesh SSH server not started: no authentication is configured")
                .contains("quarkus.aesh.ssh.password")
                .contains("quarkus.aesh.ssh.authorized-keys-file");
        Assertions.assertThat(output)
                .as("No SSH server may be started in production without authentication")
                .doesNotContain("Aesh SSH server started on");
    }

    @CommandDefinition(name = "hello", description = "Say hello")
    public static class HelloCommand implements Command<CommandInvocation> {

        @Option(shortName = 'n', name = "name", defaultValue = "Prod")
        String name;

        @Override
        public CommandResult execute(CommandInvocation invocation) {
            invocation.println("Hello " + name + "!");
            return CommandResult.SUCCESS;
        }
    }
}
