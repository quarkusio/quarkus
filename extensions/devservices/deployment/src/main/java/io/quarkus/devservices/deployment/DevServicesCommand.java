package io.quarkus.devservices.deployment;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.GroupCommand;
import org.aesh.command.invocation.CommandInvocation;

import io.quarkus.deployment.builditem.ConsoleCommandBuildItem;
import io.quarkus.deployment.console.SetCompleter;
import io.quarkus.deployment.dev.devservices.DevServiceDescriptionBuildItem;

@CommandDefinition(name = "devservices", description = "Dev Service Commands")
public class DevServicesCommand implements GroupCommand {
    static List<DevServiceDescriptionBuildItem> serviceDescriptions;

    static ConsoleCommandBuildItem createBuildItem(List<DevServiceDescriptionBuildItem> serviceDescriptions) {
        return new ConsoleCommandBuildItem(new DevServicesCommand(serviceDescriptions));
    }

    public DevServicesCommand(List<DevServiceDescriptionBuildItem> serviceDescriptions) {
        DevServicesCommand.serviceDescriptions = serviceDescriptions;
    }

    @Override
    public List<Command> getCommands() {
        return List.of(new DevServicesListCommand(), new DevServicesLogsCommand());
    }

    @Override
    public CommandResult execute(CommandInvocation commandInvocation) {
        commandInvocation.println(commandInvocation.getHelpInfo());
        return CommandResult.SUCCESS;
    }

    static Optional<DevServiceDescriptionBuildItem> findDevService(String devServiceName) {
        return serviceDescriptions.stream()
                .filter(d -> d.getName().equals(devServiceName))
                .findFirst();
    }

    public static class DevServiceCompleter extends SetCompleter {

        @Override
        protected Set<String> allOptions(String soFar) {
            return serviceDescriptions.stream()
                    .map(DevServiceDescriptionBuildItem::getName)
                    .collect(Collectors.toSet());
        }
    }
}
