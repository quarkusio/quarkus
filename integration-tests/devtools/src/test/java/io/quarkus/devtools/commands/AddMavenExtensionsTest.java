package io.quarkus.devtools.commands;

import static io.quarkus.platform.tools.ToolsConstants.IO_QUARKUS;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.plugin.DefaultPluginConfigurationExpander;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

import io.quarkus.bootstrap.resolver.maven.BootstrapMavenContext;
import io.quarkus.devtools.commands.data.QuarkusCommandException;
import io.quarkus.devtools.commands.data.QuarkusCommandOutcome;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.QuarkusProjectHelper;
import io.quarkus.devtools.project.buildfile.MavenBuildFile;
import io.quarkus.devtools.project.extensions.ExtensionInstallPlan;
import io.quarkus.devtools.project.extensions.ExtensionManager.InstallResult;
import io.quarkus.devtools.project.extensions.ExtensionScope;
import io.quarkus.devtools.project.extensions.Extensions;
import io.quarkus.devtools.testing.SnapshotTesting;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.maven.utilities.MojoUtils;

class AddMavenExtensionsTest extends AbstractAddExtensionsTest<Model> {

    @Override
    protected Model createProject() throws IOException, QuarkusCommandException {
        return createProject(Set.of());
    }

    private Model createProject(Set<String> extensions) throws IOException, QuarkusCommandException {
        final File pom = getProjectPath().resolve("pom.xml").toFile();
        SnapshotTesting.deleteTestDirectory(getProjectPath().toFile());
        final QuarkusProject project = getQuarkusProject();
        new CreateProject(project)
                .groupId("org.acme")
                .artifactId("add-maven-extension-test")
                .version("0.0.1-SNAPSHOT")
                .extensions(extensions)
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
    void addAnnotationProcessorOnlyToMainCompilation() throws Exception {
        createProject();
        addExtensions(List.of("quarkus-data-hibernate"));
        assertThat(addExtensions(List.of("quarkus-data-hibernate")).valueIs(AddExtensions.OUTCOME_UPDATED, false)).isTrue();

        Model project = readProject();
        assertThat(countDependencyOccurrences(project, IO_QUARKUS, "quarkus-data-hibernate", null)).isOne();
        assertThat(project.getDependencies()).extracting(Dependency::getArtifactId).doesNotContain("quarkus-data-processor");
        Plugin compiler = compiler(project);
        Xpp3Dom pluginConfig = (Xpp3Dom) compiler.getConfiguration();
        assertThat(pluginConfig.getChild("parameters").getValue()).isEqualTo("true");
        assertThat(pluginConfig.getChild("annotationProcessorPaths")).isNull();
        assertThat(pluginConfig.getChild("annotationProcessorPathsUseDepMgmt")).isNull();
        assertThat(compiler.getExecutionsAsMap()).containsOnlyKeys("default-compile");
        Xpp3Dom config = (Xpp3Dom) compiler.getExecutionsAsMap().get("default-compile").getConfiguration();
        assertThat(config.getChild("annotationProcessorPathsUseDepMgmt").getValue()).isEqualTo("true");
        assertThat(config.getChild("annotationProcessorPaths").getChildren()).singleElement().satisfies(path -> {
            assertThat(path.getChild("groupId").getValue()).isEqualTo(IO_QUARKUS);
            assertThat(path.getChild("artifactId").getValue()).isEqualTo("quarkus-data-processor");
            assertThat(path.getChild("version")).isNull();
        });
    }

    @Test
    void skipAnnotationProcessorWithoutMatchingPlatform() throws Exception {
        Model project = createProject();
        // Manage the extension directly without importing the platform BOM that manages its processor.
        Dependency data = MojoUtils.parse("io.quarkus:quarkus-data-hibernate:" + getQuarkusCoreVersion());
        project.getDependencies().clear();
        project.getDependencyManagement().setDependencies(List.of(data));
        MojoUtils.write(project, getProjectPath().resolve("pom.xml").toFile());

        installExtensions(ExtensionInstallPlan.builder().addManagedExtension(Extensions.toCoords(data)).build());

        Model updated = readProject();
        assertThat(countDependencyOccurrences(updated, IO_QUARKUS, "quarkus-data-hibernate", null)).isOne();
        assertThat(((Xpp3Dom) compiler(updated).getConfiguration()).getChild("annotationProcessorPaths")).isNull();
        assertThat(compiler(updated).getExecutionsAsMap()).doesNotContainKey("default-compile");
    }

    @Test
    void preserveInheritedProcessor() throws Exception {
        Model project = createProject();
        Parent parent = new Parent();
        parent.setGroupId("org.acme");
        parent.setArtifactId("parent");
        parent.setVersion("1.0");
        parent.setRelativePath("parent/pom.xml");
        project.setParent(parent);
        MojoUtils.write(project, getProjectPath().resolve("pom.xml").toFile());
        Files.writeString(Files.createDirectories(getProjectPath().resolve("parent")).resolve("pom.xml"), """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.acme</groupId>
                    <artifactId>parent</artifactId>
                    <version>1.0</version>
                    <packaging>pom</packaging>
                    <build><plugins><plugin>
                        <artifactId>maven-compiler-plugin</artifactId>
                        <configuration><annotationProcessorPaths><path>
                            <groupId>org.projectlombok</groupId>
                            <artifactId>lombok</artifactId>
                            <version>1.18.42</version>
                        </path></annotationProcessorPaths></configuration>
                    </plugin></plugins></build>
                </project>
                """);

        addExtensions(List.of("quarkus-data-hibernate"));

        Model effective = new BootstrapMavenContext(BootstrapMavenContext.config()
                .setCurrentProject(getProjectPath().toAbsolutePath().toString())
                .setEffectiveModelBuilder(true)).getCurrentProject().getEffectiveModel();
        // The bootstrap model builder skips Maven's expansion of plugin configuration into executions.
        new DefaultPluginConfigurationExpander().expandPluginConfiguration(effective, null, null);
        Xpp3Dom config = (Xpp3Dom) compiler(effective).getExecutionsAsMap().get("default-compile").getConfiguration();
        assertThat(config.getChild("annotationProcessorPaths").getChildren())
                .extracting(path -> path.getChild("artifactId").getValue())
                .containsExactly("lombok", "quarkus-data-processor");
    }

    @Test
    void preserveProcessorAlreadyConfiguredAtPluginLevel() throws Exception {
        Model project = createProject(Set.of("quarkus-data-hibernate"));
        Plugin compiler = compiler(project);
        compiler.setConfiguration(compiler.getExecutionsAsMap().get("default-compile").getConfiguration());
        compiler.getExecutions().clear();
        project.getDependencies().removeIf(d -> "quarkus-data-hibernate".equals(d.getArtifactId()));
        MojoUtils.write(project, getProjectPath().resolve("pom.xml").toFile());

        addExtensions(List.of("data-hibernate"));

        Plugin updated = compiler(readProject());
        assertThat(updated.getExecutions()).isEmpty();
        assertThat(((Xpp3Dom) updated.getConfiguration()).getChild("annotationProcessorPaths").getChildren())
                .extracting(path -> path.getChild("artifactId").getValue())
                .containsExactly("quarkus-data-processor");
    }

    @Test
    void preserveExistingProcessorInCodestartExecution() throws Exception {
        createProject(Set.of("quarkus-data-hibernate"));
        getQuarkusProject().getExtensionManager().uninstall(List.of(ArtifactKey.of(IO_QUARKUS, "quarkus-data-hibernate")));
        assertDataProcessorInCodestartExecution();
        addExtensions(List.of("data-hibernate"));
        assertDataProcessorInCodestartExecution();
    }

    private void assertDataProcessorInCodestartExecution() throws IOException {
        Plugin compiler = compiler(readProject());
        assertThat(((Xpp3Dom) compiler.getConfiguration()).getChild("annotationProcessorPaths")).isNull();
        Xpp3Dom config = (Xpp3Dom) compiler.getExecutionsAsMap().get("default-compile").getConfiguration();
        assertThat(config.getChild("annotationProcessorPaths").getChildren())
                .extracting(path -> path.getChild("artifactId").getValue())
                .containsExactly("quarkus-data-processor");
    }

    private static Plugin compiler(Model model) {
        return model.getBuild().getPluginsAsMap().get("org.apache.maven.plugins:maven-compiler-plugin");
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
