package io.quarkus.devtools.commands;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.assertj.core.util.Files;
import org.junit.jupiter.api.Test;

import io.quarkus.devtools.commands.data.QuarkusCommandOutcome;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.QuarkusProjectHelper;
import io.quarkus.devtools.testing.PlatformAwareTestBase;
import io.quarkus.devtools.testing.SnapshotTesting;
import io.quarkus.registry.catalog.ExtensionCatalog;

/**
 * The Java version of a new project must be derived from the {@code minimum-java-version} declared by the target
 * platform and not from a version hardcoded in the tooling, so that a recent tooling can still create projects for
 * older streams supporting an older LTS.
 */
public class CreateProjectJavaVersionTest extends PlatformAwareTestBase {

    @Test
    public void shouldKeepTheRequestedJavaVersionSupportedByThePlatform() throws Exception {
        assertThat(createProjectPom("java-version-supported", "17", "17"))
                .contains("<maven.compiler.release>17</maven.compiler.release>");
    }

    @Test
    public void shouldRaiseTheRequestedJavaVersionToThePlatformMinimum() throws Exception {
        assertThat(createProjectPom("java-version-raised", "21", "17"))
                .contains("<maven.compiler.release>21</maven.compiler.release>");
    }

    private String createProjectPom(String artifactId, String minimumJavaVersion, String requestedJavaVersion)
            throws Exception {
        final File projectDir = new File("target/" + artifactId);
        SnapshotTesting.deleteTestDirectory(projectDir);

        final ExtensionCatalog catalog = spy(getExtensionsCatalog());
        when(catalog.getMetadata())
                .thenReturn(withMinimumJavaVersion(getExtensionsCatalog().getMetadata(), minimumJavaVersion));

        final QuarkusProject project = QuarkusProjectHelper.getProject(projectDir.toPath(), catalog, BuildTool.MAVEN);
        final QuarkusCommandOutcome outcome = new CreateProject(project)
                .groupId("io.quarkus")
                .artifactId(artifactId)
                .version("1.0.0-SNAPSHOT")
                .javaVersion(requestedJavaVersion)
                .noCode()
                .execute();
        assertTrue(outcome.isSuccess());

        return Files.contentOf(projectDir.toPath().resolve("pom.xml").toFile(), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> withMinimumJavaVersion(Map<String, Object> metadata, String minimumJavaVersion) {
        final Map<String, Object> catalogMetadata = new HashMap<>(metadata);
        final Map<String, Object> projectMetadata = new HashMap<>((Map<String, Object>) catalogMetadata.get("project"));
        final Map<String, Object> properties = new HashMap<>((Map<String, Object>) projectMetadata.get("properties"));
        properties.put("minimum-java-version", minimumJavaVersion);
        projectMetadata.put("properties", properties);
        catalogMetadata.put("project", projectMetadata);
        return catalogMetadata;
    }
}
