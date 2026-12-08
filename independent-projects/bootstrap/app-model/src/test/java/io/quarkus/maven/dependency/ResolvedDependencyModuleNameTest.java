package io.quarkus.maven.dependency;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.attribute.ModuleAttribute;
import io.smallrye.classfile.extras.constant.ModuleDesc;

public class ResolvedDependencyModuleNameTest {

    @TempDir
    Path content;

    @Test
    void quteExtensionDoesNotTakeTheQuteEngineModuleName() {
        assertThat(moduleName("io.quarkus", "quarkus-qute")).isEqualTo("io.quarkus.qute.runtime");
    }

    @Test
    void derivedNameDropsTheRepeatedGroupPart() {
        assertThat(moduleName("io.quarkus", "quarkus-cache")).isEqualTo("io.quarkus.cache");
    }

    @Test
    void moduleDescriptorCompiledForJava27() throws IOException {
        ClassFile.of().buildModuleTo(content.resolve("module-info.class"),
                ModuleAttribute.of(ModuleDesc.of("org.acme.descriptor"), mb -> {
                }),
                cb -> cb.withVersion(ClassFile.JAVA_27_VERSION, 0));
        assertThat(moduleName("org.acme", "acme-java27")).isEqualTo("org.acme.descriptor");
    }

    private String moduleName(String groupId, String artifactId) {
        return ResolvedDependencyBuilder.newInstance()
                .setGroupId(groupId)
                .setArtifactId(artifactId)
                .setVersion("1.0")
                .setResolvedPath(content)
                .build()
                .getModuleName();
    }
}
