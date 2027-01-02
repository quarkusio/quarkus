package io.quarkus.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.JavaVersion;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.buildfile.MavenBuildFile;
import io.quarkus.devtools.testing.FakeExtensionCatalog;
import io.quarkus.maven.utilities.MojoUtils;
import io.quarkus.registry.catalog.ExtensionCatalog;

class AddExtensionMojoScopeTest {

    @TempDir
    Path tempDir;

    @Test
    void addsTestScopedDependency() throws Exception {
        final Path pom = createPom();
        final AddExtensionMojo mojo = newMojo();
        mojo.extension = "resteasy-jsonb";
        mojo.scope = "TEST";

        mojo.doExecute(project(pom), MessageWriter.info());

        final List<Dependency> dependencies = reload(pom).getDependencies();
        assertThat(dependencies).hasSize(1);
        assertThat(dependencies.get(0).getArtifactId()).isEqualTo("quarkus-resteasy-jsonb");
        assertThat(dependencies.get(0).getScope()).isEqualTo("test");
    }

    @Test
    void defaultsToAllScope() throws Exception {
        final Path pom = createPom();
        final AddExtensionMojo mojo = newMojo();
        mojo.extension = "resteasy-jsonb";

        mojo.doExecute(project(pom), MessageWriter.info());

        final List<Dependency> dependencies = reload(pom).getDependencies();
        assertThat(dependencies).hasSize(1);
        assertThat(dependencies.get(0).getArtifactId()).isEqualTo("quarkus-resteasy-jsonb");
        assertThat(dependencies.get(0).getScope()).isNotEqualTo("test");
    }

    @Test
    void rejectsInvalidScope() throws Exception {
        final Path pom = createPom();
        final AddExtensionMojo mojo = newMojo();
        mojo.extension = "resteasy-jsonb";
        mojo.scope = "invalid";

        assertThatThrownBy(() -> mojo.doExecute(project(pom), MessageWriter.info()))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Invalid scope 'invalid'");
    }

    private AddExtensionMojo newMojo() {
        final AddExtensionMojo mojo = new AddExtensionsMojo();
        mojo.extensions = Collections.emptySet();
        return mojo;
    }

    private Path createPom() throws Exception {
        final Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                        "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n" +
                        "  <modelVersion>4.0.0</modelVersion>\n" +
                        "  <groupId>org.acme</groupId>\n" +
                        "  <artifactId>add-extension-mojo-scope-test</artifactId>\n" +
                        "  <version>1.0.0-SNAPSHOT</version>\n" +
                        "</project>\n");
        return pom;
    }

    private QuarkusProject project(Path pom) {
        final ExtensionCatalog catalog = FakeExtensionCatalog.FAKE_EXTENSION_CATALOG;
        final MavenBuildFile buildFile = new MavenBuildFile(pom.getParent(), catalog);
        return QuarkusProject.of(pom.getParent(), catalog, List.of(), MessageWriter.info(), buildFile, JavaVersion.NA);
    }

    private static Model reload(Path pom) throws Exception {
        return MojoUtils.readPom(pom.toFile());
    }
}
