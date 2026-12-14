package io.quarkus.deployment.jvm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.jar.Attributes;

import org.junit.jupiter.api.Test;

import io.quarkus.builder.BuildException;
import io.quarkus.deployment.builditem.ModuleEnableNativeAccessBuildItem;
import io.quarkus.deployment.builditem.ModuleExportBuildItem;
import io.quarkus.deployment.builditem.ModuleOpenBuildItem;

public class ResolvedJVMRequirementsTest {

    @Test
    public void addOpensAreRenderedAsJvmArguments() throws BuildException {
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(
                List.of(new ModuleOpenBuildItem("java.base", "org.jboss.threads", "java.lang"),
                        new ModuleOpenBuildItem("java.base", "io.netty.common", "java.nio", "java.io")),
                List.of(),
                List.of());

        assertThat(requirements.renderAsJvmArguments()).containsExactly(
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.nio=ALL-UNNAMED");
    }

    @Test
    public void addExportsAreRenderedAsJvmArguments() throws BuildException {
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(
                List.of(),
                List.of(new ModuleExportBuildItem("java.base", "org.jboss.threads", "java.lang"),
                        new ModuleExportBuildItem("java.base", "io.netty.common", "java.nio", "java.io")),
                List.of());

        assertThat(requirements.renderAsJvmArguments()).containsExactly(
                "--add-exports=java.base/java.io=ALL-UNNAMED",
                "--add-exports=java.base/java.lang=ALL-UNNAMED",
                "--add-exports=java.base/java.nio=ALL-UNNAMED");
    }

    @Test
    public void modulesOutsideTheJdkAreNotRenderedAsJvmArguments() throws BuildException {
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(
                List.of(new ModuleOpenBuildItem("io.vertx.core", "io.quarkus.vertx.utils", "io.vertx.core.impl")),
                List.of(new ModuleExportBuildItem("io.vertx.core", "io.quarkus.vertx.utils", "io.vertx.core.impl.buffer"),
                        new ModuleExportBuildItem("java.base", "io.netty.common", "java.nio")),
                List.of());

        assertThat(requirements.renderAsJvmArguments()).containsExactly("--add-exports=java.base/java.nio=ALL-UNNAMED");
    }

    @Test
    public void modulesOutsideTheJdkAreNotRenderedToTheJarManifest() throws BuildException {
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(
                List.of(new ModuleOpenBuildItem("io.vertx.core", "io.quarkus.vertx.utils", "io.vertx.core.impl"),
                        new ModuleOpenBuildItem("java.base", "org.jboss.threads", "java.lang")),
                List.of(new ModuleExportBuildItem("org.graalvm.nativeimage.builder", "app", "com.oracle.svm.hosted"),
                        new ModuleExportBuildItem("io.vertx.core", "io.quarkus.vertx.utils", "io.vertx.core.impl.buffer"),
                        new ModuleExportBuildItem("java.base", "jcc", "sun.security.action")),
                List.of());
        Attributes attributes = new Attributes();

        requirements.renderAddOpensElementToJarManifest(attributes);

        assertThat(attributes.getValue("Add-Opens")).isEqualTo("java.base/java.lang");
        assertThat(attributes.getValue("Add-Exports")).isEqualTo("java.base/sun.security.action");
    }

    @Test
    public void jdkModulesMissingFromTheBuildJdkAreRendered() throws BuildException {
        // Java 21 has jdk.random but not jdk.internal.md, and Java 25 has jdk.internal.md but not jdk.random.
        // Whichever of the two runs this test, one of the modules is missing from it.
        // Both must still be rendered, because the application may run on the other JDK.
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(
                List.of(new ModuleOpenBuildItem("jdk.random", "app", "jdk.random")),
                List.of(new ModuleExportBuildItem("jdk.internal.md", "app", "jdk.internal.markdown")),
                List.of());
        Attributes attributes = new Attributes();

        requirements.renderAddOpensElementToJarManifest(attributes);

        assertThat(attributes.getValue("Add-Opens")).isEqualTo("jdk.random/jdk.random");
        assertThat(attributes.getValue("Add-Exports")).isEqualTo("jdk.internal.md/jdk.internal.markdown");
        assertThat(requirements.renderAsJvmArguments()).containsExactly(
                "--add-opens=jdk.random/jdk.random=ALL-UNNAMED",
                "--add-exports=jdk.internal.md/jdk.internal.markdown=ALL-UNNAMED");
    }

    @Test
    public void configuredManifestEntriesAreKeptWhenNoJdkModuleIsRequired() throws BuildException {
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(
                List.of(new ModuleOpenBuildItem("io.vertx.core", "io.quarkus.vertx.utils", "io.vertx.core.impl")),
                List.of(new ModuleExportBuildItem("org.graalvm.nativeimage.builder", "app", "com.oracle.svm.hosted")),
                List.of());
        Attributes attributes = new Attributes();
        attributes.putValue("Add-Opens", "java.base/java.util");
        attributes.putValue("Add-Exports", "java.base/sun.nio.ch");

        requirements.renderAddOpensElementToJarManifest(attributes);

        assertThat(attributes.getValue("Add-Opens")).isEqualTo("java.base/java.util");
        assertThat(attributes.getValue("Add-Exports")).isEqualTo("java.base/sun.nio.ch");
    }

    @Test
    public void nativeAccessIsRenderedAsJvmArgument() throws BuildException {
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(
                List.of(new ModuleOpenBuildItem("java.base", "org.jboss.threads", "java.lang")),
                List.of(),
                List.of(new ModuleEnableNativeAccessBuildItem("io.netty.common")));

        assertThat(requirements.renderAsJvmArguments()).containsExactly(
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--enable-native-access=ALL-UNNAMED");
    }

    @Test
    public void noRequirementsRenderNoJvmArguments() throws BuildException {
        ResolvedJVMRequirements requirements = new ResolvedJVMRequirements(List.of(), List.of(), List.of());

        assertThat(requirements.renderAsJvmArguments()).isEmpty();
    }
}
