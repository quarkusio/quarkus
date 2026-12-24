package io.quarkus.devui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import tools.jackson.databind.JsonNode;

/**
 * The Quarkus build under test is a development build (999-SNAPSHOT), which must never be reported as outdated: the
 * check must not suggest an update to the latest release, and preview and apply must not touch the project.
 */
public class ProjectUpdateTest extends DevUIJsonRPCTest {

    @RegisterExtension
    static final QuarkusDevModeTest config = new QuarkusDevModeTest()
            .withEmptyApplication();

    public ProjectUpdateTest() {
        super("devui-project-update");
    }

    @Test
    public void developmentBuildIsNotChecked() throws Exception {
        JsonNode report = executeJsonRPCMethod("checkForUpdates");

        assertThat(report.get("status").asText()).isEqualTo("DEVELOPMENT_VERSION");
        assertThat(report.get("updateAvailable").asBoolean()).isFalse();
        assertThat(report.get("currentPlatformVersion").asText()).isEqualTo("999-SNAPSHOT");
        assertThat(report.get("canApply").asBoolean()).isTrue();
    }

    @Test
    public void developmentBuildHasNothingToPreviewOrApply() throws Exception {
        JsonNode preview = executeJsonRPCMethod("previewUpdate");
        assertThat(preview.get("success").asBoolean()).isFalse();
        assertThat(preview.get("message").asText()).isEqualTo("There is no update to preview");

        JsonNode apply = executeJsonRPCMethod("applyUpdate");
        assertThat(apply.get("success").asBoolean()).isFalse();
        assertThat(apply.get("message").asText()).isEqualTo("Preview the update first");
    }
}
