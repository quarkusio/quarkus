package io.quarkus.devtools.commands;

import static io.quarkus.platform.tools.ToolsConstants.IO_QUARKUS;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

import io.quarkus.devtools.commands.data.QuarkusCommandException;
import io.quarkus.devtools.commands.data.QuarkusCommandOutcome;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.QuarkusProjectHelper;
import io.quarkus.devtools.project.buildfile.MavenBuildFile;
import io.quarkus.devtools.project.extensions.ExtensionInstallPlan;
import io.quarkus.devtools.project.extensions.ExtensionManager.InstallResult;
import io.quarkus.devtools.project.extensions.ExtensionScope;
import io.quarkus.devtools.testing.SnapshotTesting;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.utilities.MojoUtils;

class AddMavenExtensionsTest extends AbstractAddExtensionsTest<Model> {

    @Override
    protected Model createProject() throws IOException, QuarkusCommandException {
        final File pom = getProjectPath().resolve("pom.xml").toFile();
        SnapshotTesting.deleteTestDirectory(getProjectPath().toFile());
        final QuarkusProject project = getQuarkusProject();
        new CreateProject(project)
                .groupId("org.acme")
                .artifactId("add-maven-extension-test")
                .version("0.0.1-SNAPSHOT")
                .execute();
        return MojoUtils.readPom(pom);
    }

    @Override
    protected Model readProject() throws IOException {
        return MojoUtils.readPom(getProjectPath().resolve("pom.xml").toFile());
    }

    @Override
    protected QuarkusCommandOutcome addExtensions(List<String> extensions) throws IOException, QuarkusCommandException {
        return new AddExtensions(getQuarkusProject())
                .extensions(new HashSet<>(extensions))
                .execute();
    }

    @Override
    protected long countDependencyOccurrences(final Model project, final String groupId, final String artifactId,
            final String version) {
        return project.getDependencies().stream().filter(d -> d.getGroupId().equals(groupId) &&
                d.getArtifactId().equals(artifactId) &&
                Objects.equals(d.getVersion(), version)).count();
    }

    @Override
    protected long countDependencyOccurrences(final Model project, final String groupId, final String artifactId,
            final String version, final ExtensionScope scope) {
        return project.getDependencies().stream().filter(d -> d.getGroupId().equals(groupId) &&
                d.getArtifactId().equals(artifactId) &&
                Objects.equals(d.getVersion(), version) &&
                scope == toExtensionScope(d)).count();
    }

    @Override
    protected InstallResult installExtensions(ExtensionInstallPlan plan) throws IOException {
        return getQuarkusProject().getExtensionManager().install(plan);
    }

    @Test
    void addAeshProcessor() throws Exception {
        createProject();
        addExtensions(List.of("aesh"));
        assertThat(addExtensions(List.of("aesh")).valueIs(AddExtensions.OUTCOME_UPDATED, false)).isTrue();

        Model project = readProject();
        assertThat(countDependencyOccurrences(project, IO_QUARKUS, "quarkus-aesh", null)).isOne();
        Plugin compiler = project.getBuild().getPluginsAsMap().get("org.apache.maven.plugins:maven-compiler-plugin");
        Xpp3Dom config = (Xpp3Dom) compiler.getExecutionsAsMap().get("default-compile").getConfiguration();
        assertThat(config.getChild("annotationProcessorPathsUseDepMgmt").getValue()).isEqualTo("true");
        assertThat(config.getChild("annotationProcessorPaths").getChildren()).singleElement().satisfies(path -> {
            assertThat(path.getChild("groupId").getValue()).isEqualTo("org.aesh");
            assertThat(path.getChild("artifactId").getValue()).isEqualTo("aesh-processor");
            assertThat(path.getChild("version")).isNull();
        });
    }

    @Test
    void addTestScopedExtensionAfterOtherDependencies() throws Exception {
        createProject();

        installExtensions(ExtensionInstallPlan.builder()
                .addManagedExtension(AGROAL, ExtensionScope.TEST)
                .build());
        installExtensions(ExtensionInstallPlan.builder()
                .addManagedExtension(ArtifactCoords.jar(IO_QUARKUS, "quarkus-hibernate-validator", null))
                .build());

        final List<Dependency> dependencies = readProject().getDependencies();
        assertThat(dependencies.get(dependencies.size() - 1).getArtifactId()).isEqualTo("quarkus-agroal");
        assertThat(indexOf(dependencies, "quarkus-hibernate-validator"))
                .isLessThan(indexOfFirstTestScoped(dependencies));
    }

    @Test
    void addTestScopedExtensionWithoutProjectModel() throws Exception {
        createProject();

        new MavenBuildFile(getProjectPath(), getExtensionsCatalog()).install(ExtensionInstallPlan.builder()
                .addManagedExtension(AGROAL, ExtensionScope.TEST)
                .build());

        final Model project = readProject();
        assertThat(countDependencyOccurrences(project, IO_QUARKUS, "quarkus-agroal", null, ExtensionScope.TEST)).isOne();
        assertThat(countDependencyOccurrences(project, IO_QUARKUS, "quarkus-agroal", null, ExtensionScope.ALL)).isZero();
        final List<Dependency> dependencies = project.getDependencies();
        assertThat(dependencies.get(dependencies.size() - 1).getArtifactId()).isEqualTo("quarkus-agroal");
    }

    private static ExtensionScope toExtensionScope(Dependency dependency) {
        if (dependency.getScope() == null || "compile".equals(dependency.getScope())) {
            return ExtensionScope.ALL;
        }
        return "test".equals(dependency.getScope()) ? ExtensionScope.TEST : null;
    }

    private static int indexOf(List<Dependency> dependencies, String artifactId) {
        for (int i = 0; i < dependencies.size(); i++) {
            if (dependencies.get(i).getArtifactId().equals(artifactId)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfFirstTestScoped(List<Dependency> dependencies) {
        for (int i = 0; i < dependencies.size(); i++) {
            if ("test".equals(dependencies.get(i).getScope())) {
                return i;
            }
        }
        return -1;
    }

    private QuarkusProject getQuarkusProject() {
        return QuarkusProjectHelper.getProject(getProjectPath(), BuildTool.MAVEN);
    }
}
