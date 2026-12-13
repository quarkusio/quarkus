package io.quarkus.jacoco.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.jacoco.runtime.JacocoConfig;
import io.quarkus.test.QuarkusExtensionTest;

class JacocoFormatsConfigTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.jacoco.report", "false")
            .overrideConfigKey("quarkus.jacoco.formats", "XML");

    @Inject
    JacocoConfig config;

    @Test
    void shouldBindFormatsConfig() {
        assertThat(config.formats()).containsExactly(JacocoConfig.ReportFormat.XML);
    }
}
