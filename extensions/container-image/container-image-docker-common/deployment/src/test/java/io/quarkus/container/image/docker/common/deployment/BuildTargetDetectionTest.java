package io.quarkus.container.image.docker.common.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class BuildTargetDetectionTest {

    @Test
    void noAdditionalArgs() {
        assertThat(CommonProcessor.selectsBuildTarget(Optional.empty())).isFalse();
    }

    @Test
    void additionalArgsWithoutTarget() {
        assertThat(CommonProcessor.selectsBuildTarget(Optional.of(List.of("--pull", "--network=host")))).isFalse();
    }

    @Test
    void targetAsSeparateArgument() {
        assertThat(CommonProcessor.selectsBuildTarget(Optional.of(List.of("--pull", "--target", "app")))).isTrue();
    }

    @Test
    void targetWithEqualsSign() {
        assertThat(CommonProcessor.selectsBuildTarget(Optional.of(List.of("--target=app")))).isTrue();
    }

    @Test
    void targetWithSpaceInOneArgument() {
        assertThat(CommonProcessor.selectsBuildTarget(Optional.of(List.of(" --target app ")))).isTrue();
    }

    @Test
    void otherOptionStartingWithTargetText() {
        assertThat(CommonProcessor.selectsBuildTarget(Optional.of(List.of("--targets-file=x")))).isFalse();
    }
}
