package io.quarkus.devtools.commands;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.JavaVersion;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.buildfile.MavenBuildFile;
import io.quarkus.devtools.project.extensions.ExtensionInstallPlan;
import io.quarkus.devtools.project.extensions.ExtensionManager;
import io.quarkus.devtools.project.extensions.ExtensionScope;
import io.quarkus.devtools.testing.FakeExtensionCatalog;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.registry.catalog.ExtensionCatalog;

class AddExtensionsScopeTest {

    private static final String FAKE_PLATFORM_BOM = "io.quarkus:quarkus-bom::pom:999-FAKE";
    private static final ArtifactCoords FAKE_PLATFORM = ArtifactCoords.fromString(FAKE_PLATFORM_BOM);
    private static final ArtifactCoords FAKE_EXTENSION = ArtifactCoords.jar("io.quarkus", "quarkus-resteasy-jsonb",
            "999-FAKE");
    private static final ArtifactCoords INDEPENDENT_EXTENSION = ArtifactCoords.jar("org.acme", "acme-extension", "1.0");

    @TempDir
    Path tempDir;

    @Test
    void parseScopeIgnoringCaseAndWhitespace() {
        assertThat(ExtensionScope.fromString("all")).isEqualTo(ExtensionScope.ALL);
        assertThat(ExtensionScope.fromString(" TEST ")).isEqualTo(ExtensionScope.TEST);
        assertThatIllegalArgumentException().isThrownBy(() -> ExtensionScope.fromString("provided"));
    }

    @Test
    void addExtensionsPassesScopeToManagedExtensionPlan() throws Exception {
        final CapturingExtensionManager manager = new CapturingExtensionManager(Collections.emptyList());
        final AddExtensions command = new AddExtensions(project(manager))
                .extensions(Set.of("resteasy-jsonb"))
                .scope(ExtensionScope.TEST);

        assertThat(command.execute().isSuccess()).isTrue();
        assertThat(manager.plan).isNotNull();
        assertThat(manager.plan.getManagedExtensions()).contains(FAKE_EXTENSION);
        assertThat(manager.plan.getPlatforms()).contains(FAKE_PLATFORM);
        assertThat(manager.plan.getScope(FAKE_EXTENSION)).isEqualTo(ExtensionScope.TEST);
    }

    @Test
    void addExtensionsPassesScopeToExtensionInImportedPlatform() throws Exception {
        final CapturingExtensionManager manager = new CapturingExtensionManager(Collections.singletonList(FAKE_PLATFORM));
        final AddExtensions command = new AddExtensions(project(manager))
                .extensions(Set.of("resteasy-jsonb"))
                .scope(ExtensionScope.TEST);

        assertThat(command.execute().isSuccess()).isTrue();
        assertThat(manager.plan).isNotNull();
        assertThat(manager.plan.getManagedExtensions()).contains(FAKE_EXTENSION);
        assertThat(manager.plan.getPlatforms()).isEmpty();
        assertThat(manager.plan.getScope(FAKE_EXTENSION)).isEqualTo(ExtensionScope.TEST);
    }

    @Test
    void addExtensionsPassesScopeToIndependentExtensionPlan() throws Exception {
        final CapturingExtensionManager manager = new CapturingExtensionManager(Collections.emptyList());
        final AddExtensions command = new AddExtensions(project(manager))
                .extensions(Set.of("org.acme:acme-extension:1.0"))
                .scope(ExtensionScope.TEST);

        assertThat(command.execute().isSuccess()).isTrue();
        assertThat(manager.plan).isNotNull();
        assertThat(manager.plan.getIndependentExtensions()).contains(INDEPENDENT_EXTENSION);
        assertThat(manager.plan.getScope(INDEPENDENT_EXTENSION)).isEqualTo(ExtensionScope.TEST);
    }

    @Test
    void addExtensionsDefaultsToAllScope() throws Exception {
        final CapturingExtensionManager manager = new CapturingExtensionManager(Collections.emptyList());

        assertThat(new AddExtensions(project(manager))
                .extensions(Set.of("resteasy-jsonb"))
                .execute().isSuccess()).isTrue();
        assertThat(manager.plan).isNotNull();
        assertThat(manager.plan.getScope(FAKE_EXTENSION)).isEqualTo(ExtensionScope.ALL);
    }

    @Test
    void addTestScopedExtensionToMavenBuildFile() throws Exception {
        final Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, minimalPom());
        final ExtensionCatalog catalog = FakeExtensionCatalog.FAKE_EXTENSION_CATALOG;
        final MavenBuildFile buildFile = new MavenBuildFile(tempDir, catalog);
        final QuarkusProject project = QuarkusProject.of(tempDir, catalog, List.of(), MessageWriter.info(), buildFile,
                JavaVersion.NA);

        assertThat(new AddExtensions(project)
                .extensions(Set.of("resteasy-jsonb"))
                .scope(ExtensionScope.TEST)
                .execute().isSuccess()).isTrue();

        final String pomContent = Files.readString(pom);
        assertThat(pomContent).contains("<artifactId>quarkus-resteasy-jsonb</artifactId>");
        assertThat(pomContent).contains("<scope>test</scope>");
    }

    @Test
    void addTestScopedExtensionToGradleBuildFile() throws Exception {
        final Path buildGradle = tempDir.resolve("build.gradle");
        Files.writeString(buildGradle, "dependencies {\n}\n");
        final ExtensionCatalog catalog = FakeExtensionCatalog.FAKE_EXTENSION_CATALOG;
        final AddGradleExtensionsTest.TestingGradleBuildFile buildFile = new AddGradleExtensionsTest.TestingGradleBuildFile(
                tempDir, catalog);
        final QuarkusProject project = QuarkusProject.of(tempDir, catalog, List.of(), MessageWriter.info(), buildFile,
                JavaVersion.NA);

        assertThat(new AddExtensions(project)
                .extensions(Set.of("resteasy-jsonb"))
                .scope(ExtensionScope.TEST)
                .execute().isSuccess()).isTrue();

        final String buildContent = Files.readString(buildGradle);
        assertThat(buildContent).contains("testImplementation 'io.quarkus:quarkus-resteasy-jsonb'");
        assertThat(buildContent).doesNotContain("implementation 'io.quarkus:quarkus-resteasy-jsonb'");
    }

    private static QuarkusProject project(ExtensionManager manager) {
        return QuarkusProject.of(Path.of("target/extensions-scope-test"), FakeExtensionCatalog.FAKE_EXTENSION_CATALOG,
                List.of(), MessageWriter.info(), manager, JavaVersion.NA);
    }

    private static String minimalPom() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n" +
                "  <modelVersion>4.0.0</modelVersion>\n" +
                "  <groupId>org.acme</groupId>\n" +
                "  <artifactId>add-extensions-scope-test</artifactId>\n" +
                "  <version>1.0.0-SNAPSHOT</version>\n" +
                "</project>\n";
    }

    private static final class CapturingExtensionManager implements ExtensionManager {

        private final Collection<ArtifactCoords> installedPlatforms;
        private ExtensionInstallPlan plan;

        private CapturingExtensionManager(Collection<ArtifactCoords> installedPlatforms) {
            this.installedPlatforms = installedPlatforms;
        }

        @Override
        public BuildTool getBuildTool() {
            return BuildTool.MAVEN;
        }

        @Override
        public Collection<ArtifactCoords> getInstalledPlatforms() {
            return installedPlatforms;
        }

        @Override
        public Collection<ArtifactCoords> getInstalled() {
            return List.of();
        }

        @Override
        public InstallResult install(Collection<ArtifactCoords> coords) {
            throw new UnsupportedOperationException();
        }

        @Override
        public InstallResult install(ExtensionInstallPlan request) throws IOException {
            this.plan = request;
            return new InstallResult(new ArrayList<>(request.getPlatforms()),
                    new ArrayList<>(request.getManagedExtensions()),
                    new ArrayList<>(request.getIndependentExtensions()),
                    List.of());
        }

        @Override
        public UninstallResult uninstall(Collection<ArtifactKey> keys) {
            throw new UnsupportedOperationException();
        }
    }
}
