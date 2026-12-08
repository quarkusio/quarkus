package io.quarkus.aesh.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.alias.AliasCommand;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.metadata.MetadataProviderRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Verifies that {@code AeshProcessor} pins build-time discovered
 * {@code MetadataRegistry} instances via {@link MetadataProviderRegistry#useOnly}
 * at static init so runtime startup skips scanning the classpath for
 * {@code META-INF/aesh/registry} (aesh #779).
 */
public class MetadataRegistryStaticInitTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(ReflectionOnlyCommand.class));

    @Test
    public void testDiscoveryDisabledAndInternalRegistryPinned() throws Exception {
        // InternalCommandMetadataRegistry from aesh.jar was discovered at build time and pinned
        assertThat(MetadataProviderRegistry.getProvider(AliasCommand.class))
                .as("InternalCommandMetadataRegistry should be pinned via useOnly() at static init")
                .isNotNull();

        // A reflection-only command (no aesh-processor metadata) returns null without triggering discovery
        assertThat(MetadataProviderRegistry.getProvider(ReflectionOnlyCommand.class)).isNull();

        Field discoveryDisabled = MetadataProviderRegistry.class.getDeclaredField("discoveryDisabled");
        discoveryDisabled.setAccessible(true);
        assertThat(discoveryDisabled.getBoolean(null))
                .as("Runtime classpath discovery should be disabled after build-time useOnly()")
                .isTrue();

        Field discoveredRegistries = MetadataProviderRegistry.class.getDeclaredField("discoveredRegistries");
        discoveredRegistries.setAccessible(true);
        assertThat(discoveredRegistries.get(null))
                .as("Classpath discovery scan should never have run")
                .isNull();
    }

    @CommandDefinition(name = "refl-only", description = "Command without processor metadata")
    public static class ReflectionOnlyCommand implements Command<CommandInvocation> {
        @Override
        public CommandResult execute(CommandInvocation invocation) {
            return CommandResult.SUCCESS;
        }
    }
}
