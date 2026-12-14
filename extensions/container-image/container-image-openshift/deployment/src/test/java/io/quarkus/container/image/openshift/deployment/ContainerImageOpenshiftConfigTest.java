package io.quarkus.container.image.openshift.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.quarkus.deployment.images.ContainerImages;
import io.quarkus.deployment.pkg.builditem.CompiledJavaVersionBuildItem;

class ContainerImageOpenshiftConfigTest {

    @Test
    void unknownJavaVersionUsesJava21Image() {
        assertThat(ContainerImageOpenshiftConfig.getDefaultJvmImage(CompiledJavaVersionBuildItem.unknown().getJavaVersion()))
                .isEqualTo(ContainerImages.S2I_JAVA_21);
    }
}
