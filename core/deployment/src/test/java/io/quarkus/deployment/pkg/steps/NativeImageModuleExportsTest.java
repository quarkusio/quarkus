package io.quarkus.deployment.pkg.steps;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.deployment.builditem.ModuleExportBuildItem;

class NativeImageModuleExportsTest {
    @Test
    void exportsAllPackagesAndDeduplicatesTargets() {
        List<String> args = new ArrayList<>();
        NativeImageBuildStep.addModuleExports(args, List.of(
                new ModuleExportBuildItem("java.base", "first.module", "java.lang", "java.io"),
                new ModuleExportBuildItem("java.base", "second.module", "java.lang")));
        assertThat(args).containsExactly("-J--add-exports=java.base/java.io=ALL-UNNAMED",
                "-J--add-exports=java.base/java.lang=ALL-UNNAMED");
    }

    @Test
    void includesExportsFromDifferentToolVersions() {
        List<String> args = new ArrayList<>();
        NativeImageBuildStep.addModuleExports(args, List.of(
                new ModuleExportBuildItem("org.graalvm.old", "app.module", "old.package"),
                new ModuleExportBuildItem("org.graalvm.new", "app.module", "new.package")));
        assertThat(args).containsExactly("-J--add-exports=org.graalvm.new/new.package=ALL-UNNAMED",
                "-J--add-exports=org.graalvm.old/old.package=ALL-UNNAMED");
    }

    @Test
    void skipsLibraryModulesAsTheyAreOnTheBuilderClassPath() {
        List<String> args = new ArrayList<>();
        NativeImageBuildStep.addModuleExports(args, List.of(
                new ModuleExportBuildItem("io.vertx.core", "io.quarkus.vertx.utils", "io.vertx.core.impl"),
                new ModuleExportBuildItem("io.quarkus.resteasy.reactive.client", "io.quarkus.rest.client",
                        "org.jboss.resteasy.reactive.client.impl"),
                new ModuleExportBuildItem("org.graalvm.nativeimage.builder", "app.module", "com.oracle.svm.hosted"),
                new ModuleExportBuildItem("java.base", "jcc", "sun.security.action")));
        assertThat(args).containsExactly("-J--add-exports=java.base/sun.security.action=ALL-UNNAMED",
                "-J--add-exports=org.graalvm.nativeimage.builder/com.oracle.svm.hosted=ALL-UNNAMED");
    }
}
