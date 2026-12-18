package io.quarkus.deployment.console;

import java.util.Collections;
import java.util.List;

import org.aesh.command.container.CommandContainer;
import org.aesh.command.metadata.MetadataProviderRegistry;

public class ConsoleCliManager {

    static List<CommandContainer> commands = Collections.emptyList();
    private static volatile boolean initialized;

    public static void setCommands(List<CommandContainer> commandList) {
        initialized = true;
        commands = commandList;
    }

    public static void reset() {
        if (initialized) {
            commands = Collections.emptyList();
            MetadataProviderRegistry.reset();
            initialized = false;
        }
    }

}
