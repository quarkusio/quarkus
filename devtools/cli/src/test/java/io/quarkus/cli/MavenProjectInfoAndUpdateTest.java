package io.quarkus.cli;

import static io.quarkus.devtools.messagewriter.MessageIcons.UP_TO_DATE_ICON;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.quarkus.bootstrap.resolver.maven.workspace.ModelUtils;
import io.quarkus.devtools.testing.registry.client.TestRegistryClientBuilder;
import io.quarkus.maven.dependency.ArtifactCoords;
import picocli.CommandLine;

public class MavenProjectInfoAndUpdateTest extends RegistryClientBuilderTestBase {

    @BeforeAll
    static void configureRegistryAndMavenRepo() {
        TestRegistryClientBuilder.newInstance()
                .baseDir(registryConfigDir())
                .newRegistry("registry.acme.org")
                .newPlatform("org.acme.quarkus.platform")
                .newStream("2.0")
                .newRelease("2.0.0")
                .quarkusVersion(getCurrentQuarkusVersion())
                .addCoreMember()
                .alignPluginsOnQuarkusVersion()
                .addDefaultCodestartExtensions()
                .release()
                .newMember("acme-bom").addExtension("acme-quarkus-supersonic").addExtension("acme-quarkus-subatomic")
                .release().stream().platform()
                .newStream("1.0")
                .newRelease("1.0.0")
                .quarkusVersion(getCurrentQuarkusVersion())
                .addCoreMember()
                .alignPluginsOnQuarkusVersion()
                .addDefaultCodestartExtensions()
                .release()
                .newMember("acme-bom").addExtension("acme-quarkus-supersonic").addExtension("acme-quarkus-subatomic")
                .registry()
                .newNonPlatformCatalog(getCurrentQuarkusVersion())
                .addExtension("org.acme", "acme-quarkiverse-extension", "1.0")
                .registry()
                .clientBuilder()
                .build();
    }

    @Test
    void testClean() throws Exception {

        final CliDriver.Result createResult = run(workDir(), "create", "app", "acme-clean",
                "-x supersonic,acme-quarkiverse-extension");
        assertThat(createResult.exitCode).isEqualTo(CommandLine.ExitCode.OK)
                .as(() -> "Expected OK return code." + createResult);
        assertThat(createResult.stdout).contains("SUCCESS")
                .as(() -> "Expected confirmation that the project has been created." + createResult);

        final Path projectDir = workDir().resolve("acme-clean");
        final CliDriver.Result infoResult = run(projectDir, "info");
        assertThat(infoResult.getExitCode()).isEqualTo(0);

        assertQuarkusPlatformBoms(infoResult.stdout,
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme.quarkus.platform:quarkus-bom:pom:2.0.0",
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme.quarkus.platform:acme-bom:pom:2.0.0");

        assertPlatformBomExtensions(infoResult.stdout, ArtifactCoords.pom("org.acme.quarkus.platform", "quarkus-bom", "2.0.0"),
                UP_TO_DATE_ICON.iconOrMessage() + "       io.quarkus:quarkus-arc");

        assertPlatformBomExtensions(infoResult.stdout, ArtifactCoords.pom("org.acme.quarkus.platform", "acme-bom", "2.0.0"),
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme.quarkus.platform:acme-quarkus-supersonic");

        assertRegistryExtensions(infoResult.stdout, "registry.acme.org",
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme:acme-quarkiverse-extension:1.0");

        final CliDriver.Result updateResult = run(projectDir, "update", "-N");
        assertThat(updateResult.getExitCode()).isEqualTo(0);
        assertThat(updateResult.stdout).contains("The project is up-to-date " + UP_TO_DATE_ICON.iconOrMessage());
    }

    @Test
    void testMisalignedPlatformExtensionVersion() throws Exception {

        final CliDriver.Result createResult = run(workDir(), "create", "app", "acme-misaligned-ext-version",
                "-x supersonic,acme-quarkiverse-extension,org.acme.quarkus.platform:acme-quarkus-subatomic:1.0.0");
        assertThat(createResult.exitCode).isEqualTo(CommandLine.ExitCode.OK)
                .as(() -> "Expected OK return code." + createResult);
        assertThat(createResult.stdout).contains("SUCCESS")
                .as(() -> "Expected confirmation that the project has been created." + createResult);

        Path projectDir = workDir().resolve("acme-misaligned-ext-version");
        final CliDriver.Result infoResult = run(projectDir, "info");

        assertQuarkusPlatformBoms(infoResult.stdout,
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme.quarkus.platform:quarkus-bom:pom:2.0.0",
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme.quarkus.platform:acme-bom:pom:2.0.0");
        assertPlatformBomExtensions(infoResult.stdout, ArtifactCoords.pom("org.acme.quarkus.platform", "quarkus-bom", "2.0.0"),
                UP_TO_DATE_ICON.iconOrMessage() + "       io.quarkus:quarkus-arc");
        assertPlatformBomExtensions(infoResult.stdout, ArtifactCoords.pom("org.acme.quarkus.platform", "acme-bom", "2.0.0"),
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme.quarkus.platform:acme-quarkus-supersonic",
                "-       org.acme.quarkus.platform:acme-quarkus-subatomic:[1.0.0 -> managed]");
        assertRegistryExtensions(infoResult.stdout, "registry.acme.org",
                UP_TO_DATE_ICON.iconOrMessage() + "       org.acme:acme-quarkiverse-extension:1.0");

        CliDriver.Result updateResult = run(projectDir, "update", "--platform-version=1.0.0", "--no-rewrite");
        assertThat(updateResult.getExitCode()).isEqualTo(0);

        assertThat(updateResult.stdout)
                .contains(
                        "-       org.acme.quarkus.platform:acme-quarkus-subatomic:[1.0.0 -> managed]");
        assertQuarkusPlatformBomUpdates(updateResult.stdout,
                ArtifactCoords.pom("org.acme.quarkus.platform", "quarkus-bom", "[2.0.0 -> 1.0.0]"),
                ArtifactCoords.pom("org.acme.quarkus.platform", "acme-bom", "[2.0.0 -> 1.0.0]"));

        updateResult = run(projectDir, "update", "-Dquarkus.platform.version=1.0.0", "--no-rewrite");
        assertThat(updateResult.getExitCode()).isEqualTo(0);
        assertQuarkusPlatformBomUpdates(updateResult.stdout,
                ArtifactCoords.pom("org.acme.quarkus.platform", "quarkus-bom", "[1.0.0 -> 2.0.0]"),
                ArtifactCoords.pom("org.acme.quarkus.platform", "acme-bom", "[1.0.0 -> 2.0.0]"));
    }

    @Test
    void testUpdateRecipeIncludesAllImportedPlatformBoms() throws Exception {

        final CliDriver.Result createResult = run(workDir(), "create", "app", "acme-multi-platform-update",
                "-x supersonic,acme-quarkiverse-extension");
        assertThat(createResult.exitCode).isEqualTo(CommandLine.ExitCode.OK)
                .as(() -> "Expected OK return code." + createResult);
        assertThat(createResult.stdout).contains("SUCCESS")
                .as(() -> "Expected confirmation that the project has been created." + createResult);

        final Path projectDir = workDir().resolve("acme-multi-platform-update");
        final CliDriver.Result updateResult = run(projectDir, "update", "--platform-version=1.0.0", "--no-rewrite");
        assertThat(updateResult.getExitCode()).isEqualTo(0);
        assertQuarkusPlatformBomUpdates(updateResult.stdout,
                ArtifactCoords.pom("org.acme.quarkus.platform", "quarkus-bom", "[2.0.0 -> 1.0.0]"),
                ArtifactCoords.pom("org.acme.quarkus.platform", "acme-bom", "[2.0.0 -> 1.0.0]"));

        final Path recipe = projectDir.resolve("target").resolve("rewrite").resolve("rewrite.yaml");
        assertThat(recipe)
                .as(() -> "Expected the update command to generate an OpenRewrite recipe. " + updateResult)
                .exists();
        final String yaml = Files.readString(recipe);
        assertThat(yaml)
                .contains("groupId: org.acme.quarkus.platform")
                .contains("artifactId: quarkus-bom")
                .contains("artifactId: acme-bom")
                .contains("newVersion: 1.0.0");
    }

    @Test
    void testUpdateMultiModuleProjectFromParentPom() throws Exception {

        final CliDriver.Result createResult = run(workDir(), "create", "app", "acme-multi-module-update",
                "-x supersonic,acme-quarkiverse-extension");
        assertThat(createResult.exitCode).isEqualTo(CommandLine.ExitCode.OK)
                .as(() -> "Expected OK return code." + createResult);
        assertThat(createResult.stdout).contains("SUCCESS")
                .as(() -> "Expected confirmation that the project has been created." + createResult);

        // turn the application into a nested module of a parent POM that imports the platform BOMs
        final Path projectDir = workDir().resolve("acme-multi-module-update");
        final Path modulesDir = Files.createDirectory(projectDir.resolve("modules"));
        final Path moduleDir = Files.createDirectory(modulesDir.resolve("app"));
        Files.move(projectDir.resolve("src"), moduleDir.resolve("src"));
        Files.move(projectDir.resolve("pom.xml"), moduleDir.resolve("pom.xml"));

        final Model moduleModel = ModelUtils.readModel(moduleDir.resolve("pom.xml"));
        final Model parentModel = new Model();
        parentModel.setModelVersion(moduleModel.getModelVersion());
        parentModel.setGroupId(moduleModel.getGroupId());
        parentModel.setArtifactId(moduleModel.getArtifactId() + "-parent");
        parentModel.setVersion(moduleModel.getVersion());
        parentModel.setPackaging("pom");
        parentModel.setProperties(moduleModel.getProperties());
        parentModel.setDependencyManagement(moduleModel.getDependencyManagement());
        parentModel.addModule(modulesDir.getFileName().toString());
        ModelUtils.persistModel(projectDir.resolve("pom.xml"), parentModel);

        // an aggregator between the parent POM and the application module
        final Model modulesModel = new Model();
        modulesModel.setModelVersion(parentModel.getModelVersion());
        modulesModel.setParent(newParent(parentModel.getGroupId(), parentModel.getArtifactId(), parentModel.getVersion()));
        modulesModel.setArtifactId(moduleModel.getArtifactId() + "-modules");
        modulesModel.setPackaging("pom");
        modulesModel.addModule(moduleDir.getFileName().toString());
        ModelUtils.persistModel(modulesDir.resolve("pom.xml"), modulesModel);

        moduleModel.setParent(newParent(parentModel.getGroupId(), modulesModel.getArtifactId(), parentModel.getVersion()));
        moduleModel.setGroupId(null);
        moduleModel.setVersion(null);
        moduleModel.setProperties(new Properties());
        moduleModel.setDependencyManagement(null);
        ModelUtils.persistModel(moduleDir.resolve("pom.xml"), moduleModel);

        final CliDriver.Result updateResult = run(projectDir, "update", "--platform-version=1.0.0", "--no-rewrite");
        assertThat(updateResult.getExitCode()).isEqualTo(0);
        assertQuarkusPlatformBomUpdates(updateResult.stdout,
                ArtifactCoords.pom("org.acme.quarkus.platform", "quarkus-bom", "[2.0.0 -> 1.0.0]"),
                ArtifactCoords.pom("org.acme.quarkus.platform", "acme-bom", "[2.0.0 -> 1.0.0]"));

        final Path recipe = projectDir.resolve("target").resolve("rewrite").resolve("rewrite.yaml");
        assertThat(recipe)
                .as(() -> "Expected the update command to generate an OpenRewrite recipe. " + updateResult)
                .exists();
        final String yaml = Files.readString(recipe);
        assertThat(yaml)
                .contains("groupId: org.acme.quarkus.platform")
                .contains("artifactId: quarkus-bom")
                .contains("artifactId: acme-bom")
                .contains("newVersion: 1.0.0");
    }

    private static Parent newParent(String groupId, String artifactId, String version) {
        final Parent parent = new Parent();
        parent.setGroupId(groupId);
        parent.setArtifactId(artifactId);
        parent.setVersion(version);
        return parent;
    }

    private static void assertPlatformBomExtensions(String output, ArtifactCoords bom, String... extensions) {
        final StringWriter buf = new StringWriter();
        try (BufferedWriter writer = new BufferedWriter(buf)) {
            writer.write("[INFO] Extensions from ");
            writer.write(bom.getGroupId());
            writer.write(":");
            writer.write(bom.getArtifactId());
            writer.write(":");
            writer.newLine();
            for (String c : extensions) {
                writer.write("[INFO]  ");
                writer.write(c);
                writer.newLine();
            }
            writer.write("[INFO] ");
            writer.newLine();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to compose output fragment", e);
        }
        assertThat(output).contains(buf.getBuffer().toString());
    }

    private static void assertRegistryExtensions(String output, String id, String... extensions) {
        final StringWriter buf = new StringWriter();
        try (BufferedWriter writer = new BufferedWriter(buf)) {
            writer.write("[INFO] Extensions from ");
            writer.write(id);
            writer.write(":");
            writer.newLine();
            for (String c : extensions) {
                writer.write("[INFO]  ");
                writer.write(c);
                writer.newLine();
            }
            writer.write("[INFO] ");
            writer.newLine();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to compose output fragment", e);
        }
        assertThat(output).contains(buf.getBuffer().toString());
    }

    private static void assertQuarkusPlatformBoms(String output, String... coords) {
        final StringWriter buf = new StringWriter();
        try (BufferedWriter writer = new BufferedWriter(buf)) {
            writer.write("[INFO] Quarkus platform BOMs:");
            writer.newLine();
            for (String c : coords) {
                writer.write("[INFO]  ");
                writer.write(c);
                writer.newLine();
            }
            writer.write("[INFO] ");
            writer.newLine();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to compose output fragment", e);
        }
        assertThat(output).contains(buf.getBuffer().toString());
    }

    private static void assertQuarkusPlatformBomUpdates(String output, ArtifactCoords... coords) {
        final StringWriter buf = new StringWriter();
        try (BufferedWriter writer = new BufferedWriter(buf)) {
            writer.write("[INFO] Suggested Quarkus platform BOM updates:");
            writer.newLine();
            for (ArtifactCoords c : coords) {
                writer.write("[INFO]  ~       ");
                writer.write(c.toCompactCoords());
                writer.newLine();
            }
            writer.write("[INFO] ");
            writer.newLine();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to compose output fragment", e);
        }
        assertThat(output).contains(buf.getBuffer().toString());
    }
}
