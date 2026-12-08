package io.quarkus.it.aesh;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.metadata.MetadataProviderRegistry;
import org.aesh.command.option.Option;

/**
 * Verifies that commands using CDI constructor injection (with no no-arg constructor)
 * receive compile-time generated metadata from aesh-processor (aesh #785) and execute
 * properly in both JVM and native mode.
 */
@CommandDefinition(name = "cdi-ctor", description = "CDI constructor-injected greeting")
public class CdiConstructorCommand implements Command<CommandInvocation> {

    private final GreetingService service;

    @Option(shortName = 'n', name = "name", description = "Name to greet", defaultValue = "World")
    String name;

    public CdiConstructorCommand(GreetingService service) {
        this.service = service;
    }

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        var provider = MetadataProviderRegistry.getProvider(CdiConstructorCommand.class);
        invocation.println(service.greet(name) + " [metadata=" + (provider != null ? "found" : "missing") + "]");
        return CommandResult.SUCCESS;
    }
}
