package io.quarkus.devtools.commands.handlers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.devtools.commands.ListExtensions;
import io.quarkus.devtools.commands.data.QuarkusCommandOutcome;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.JavaVersion;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.extensions.ExtensionManager;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.registry.catalog.Extension;
import io.quarkus.registry.catalog.ExtensionCatalog;

class ListExtensionsCommandHandlerTest {

    @Test
    void listExtensionsHandlesDuplicateInstalledExtensions() throws Exception {
        ArtifactCoords resteasy = ArtifactCoords.jar("io.quarkus", "quarkus-resteasy", "1.0.0");
        ArtifactCoords vertx = ArtifactCoords.jar("io.quarkus", "quarkus-vertx", "1.0.0");

        Extension resteasyExtension = extension("RESTEasy JAX-RS", resteasy);
        Extension vertxExtension = extension("Vert.x", vertx);

        ExtensionCatalog catalog = mock(ExtensionCatalog.class);
        when(catalog.getExtensions()).thenReturn(List.of(resteasyExtension, vertxExtension));

        ExtensionManager extensionManager = mock(ExtensionManager.class);
        // the same extension reported twice, e.g. from different Gradle dependency scopes
        when(extensionManager.getInstalled()).thenReturn(List.of(resteasy, resteasy, vertx));

        QuarkusProject project = QuarkusProject.of(Path.of("."), catalog, List.of(), MessageWriter.info(),
                extensionManager, new JavaVersion("21"));

        QuarkusCommandOutcome outcome = new ListExtensions(project)
                .extensionManager(extensionManager)
                .format("object")
                .installed(true)
                .execute();

        assertThat(outcome.isSuccess()).isTrue();
        @SuppressWarnings("unchecked")
        List<Extension> result = (List<Extension>) outcome.getResult();
        assertThat(result).containsExactlyInAnyOrder(resteasyExtension, vertxExtension);
    }

    @Test
    void listExtensionsDefaultFormatHandlesDuplicateInstalledExtensions() throws Exception {
        ArtifactCoords resteasy = ArtifactCoords.jar("io.quarkus", "quarkus-resteasy", "1.0.0");
        ArtifactCoords resteasyDuplicate = ArtifactCoords.jar("io.quarkus", "quarkus-resteasy", "1.0.1");

        Extension resteasyExtension = extension("RESTEasy JAX-RS", resteasy);

        ExtensionCatalog catalog = mock(ExtensionCatalog.class);
        when(catalog.getExtensions()).thenReturn(List.of(resteasyExtension));

        ExtensionManager extensionManager = mock(ExtensionManager.class);
        when(extensionManager.getInstalled()).thenReturn(List.of(resteasy, resteasyDuplicate));

        QuarkusProject project = QuarkusProject.of(Path.of("."), catalog, List.of(), MessageWriter.info(),
                extensionManager, new JavaVersion("21"));

        QuarkusCommandOutcome outcome = new ListExtensions(project)
                .extensionManager(extensionManager)
                .installed(true)
                .execute();

        assertThat(outcome.isSuccess()).isTrue();
    }

    private static Extension extension(String name, ArtifactCoords coords) {
        Extension extension = mock(Extension.class);
        when(extension.getName()).thenReturn(name);
        when(extension.getArtifact()).thenReturn(coords);
        when(extension.getOrigins()).thenReturn(List.of());
        when(extension.getMetadata()).thenReturn(Map.of());
        return extension;
    }
}
