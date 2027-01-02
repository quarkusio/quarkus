package io.quarkus.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import io.quarkus.devtools.project.extensions.ExtensionScope;
import picocli.CommandLine;
import picocli.CommandLine.ParameterException;

class ProjectExtensionsAddScopeTest {

    @Test
    void parsesScopeIgnoringCase() {
        final ProjectExtensionsAdd command = new ProjectExtensionsAdd();

        new CommandLine(command).parseArgs("--scope=TEST", "qute");

        assertThat(command.scope).isEqualTo(ExtensionScope.TEST);
    }

    @Test
    void defaultsToAllScope() {
        final ProjectExtensionsAdd command = new ProjectExtensionsAdd();

        new CommandLine(command).parseArgs("qute");

        assertThat(command.scope).isEqualTo(ExtensionScope.ALL);
    }

    @Test
    void rejectsInvalidScope() {
        assertThatThrownBy(() -> new CommandLine(new ProjectExtensionsAdd()).parseArgs("--scope=invalid", "qute"))
                .isInstanceOf(ParameterException.class)
                .hasMessageContaining("Invalid scope 'invalid'");
    }
}
