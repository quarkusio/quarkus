package io.quarkus.deployment.steps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.LambdaReflectionBuildItem;

class NativeImageLambdaReflectionConfigStepTest {

    @Test
    void methodScopedLambdaIncludesDeclaringMethod() {
        String json = generateJson(List.of(LambdaReflectionBuildItem.builder("org.acme.Holder", "getLambda")
                .parameterTypes("java.lang.String")
                .interfaces("java.util.function.Function")
                .build()));

        assertThat(json).contains("\"declaringClass\":\"org.acme.Holder\"");
        assertThat(json).contains("\"declaringMethod\":{");
        assertThat(json).contains("\"name\":\"getLambda\"");
        assertThat(json).contains("\"parameterTypes\":[\"java.lang.String\"]");
        assertThat(json).contains("\"interfaces\":[\"java.io.Serializable\",\"java.util.function.Function\"]");
    }

    @Test
    void classScopedLambdaOmitsDeclaringMethod() {
        String json = generateJson(List.of(LambdaReflectionBuildItem.builder("org.acme.Holder")
                .interfaces("java.util.function.Function")
                .build()));

        assertThat(json).contains("\"declaringClass\":\"org.acme.Holder\"");
        assertThat(json).contains("\"interfaces\":[\"java.io.Serializable\",\"java.util.function.Function\"]");
        assertThat(json).doesNotContain("declaringMethod");
        assertThat(json).doesNotContain("null");
        // $deserializeLambda$ is still registered for the declaring class
        assertThat(json).contains("\"type\":\"org.acme.Holder\"");
        assertThat(json).contains("\"name\":\"$deserializeLambda$\"");
    }

    @Test
    void noLambdasProducesNoResource() {
        List<GeneratedResourceBuildItem> resources = new ArrayList<>();
        new NativeImageLambdaReflectionConfigStep().generateLambdaReflectionConfig(resources::add, List.of());
        assertThat(resources).isEmpty();
    }

    @Test
    void twoArgumentBuilderRejectsNullDeclaringMethod() {
        assertThatThrownBy(() -> LambdaReflectionBuildItem.builder("org.acme.Holder", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("declaringMethod");
    }

    @Test
    void blankDeclaringMethodIsRejected() {
        assertThatThrownBy(() -> LambdaReflectionBuildItem.builder("org.acme.Holder", " ")
                .interfaces("java.util.function.Function")
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("declaringMethod");
    }

    @Test
    void classScopedLambdaRejectsParameterTypes() {
        assertThatThrownBy(() -> LambdaReflectionBuildItem.builder("org.acme.Holder")
                .parameterTypes("java.lang.String")
                .interfaces("java.util.function.Function")
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("parameterTypes");
    }

    private static String generateJson(List<LambdaReflectionBuildItem> lambdas) {
        List<GeneratedResourceBuildItem> resources = new ArrayList<>();
        new NativeImageLambdaReflectionConfigStep().generateLambdaReflectionConfig(resources::add, lambdas);
        assertThat(resources).hasSize(1);
        assertThat(resources.get(0).getName()).isEqualTo("META-INF/native-image/lambda/reachability-metadata.json");
        return new String(resources.get(0).getData(), StandardCharsets.UTF_8);
    }
}
