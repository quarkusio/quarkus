package io.quarkus.devtools.codestarts.extension;

import static io.quarkus.devtools.codestarts.extension.QuarkusExtensionCodestartCatalog.selectBaseCodestartsArtifactCoords;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.devtools.messagewriter.MessageWriter;

class QuarkusExtensionCodestartCatalogTest {

    private static final String BUNDLED = "io.quarkus:quarkus-devtools-base-codestarts:3.30.2";

    private final List<String> resolved = new ArrayList<>();
    private final RecordingMessageWriter log = new RecordingMessageWriter();

    @Test
    void sameVersionUsesBundledCodestarts() {
        String coords = selectBaseCodestartsArtifactCoords(BUNDLED, "3.30.2", this::resolve, log);

        assertThat(coords).isEqualTo(BUNDLED);
        assertThat(resolved).isEmpty();
        assertThat(log.warnings).isEmpty();
    }

    @Test
    void missingTargetVersionUsesBundledCodestarts() {
        String coords = selectBaseCodestartsArtifactCoords(BUNDLED, null, this::resolve, log);

        assertThat(coords).isEqualTo(BUNDLED);
        assertThat(resolved).isEmpty();
    }

    @Test
    void resolvableTargetVersionUsesTargetCodestarts() {
        String coords = selectBaseCodestartsArtifactCoords(BUNDLED, "4.0.0", this::resolve, log);

        assertThat(coords).isEqualTo("io.quarkus:quarkus-devtools-base-codestarts:4.0.0");
        assertThat(resolved).containsExactly("io.quarkus:quarkus-devtools-base-codestarts:4.0.0");
        assertThat(log.warnings).isEmpty();
    }

    @Test
    void unresolvableNewerMajorFallsBackToBundledCodestartsWithWarning() {
        String coords = selectBaseCodestartsArtifactCoords(BUNDLED, "4.0.0", this::doNotResolve, log);

        assertThat(coords).isEqualTo(BUNDLED);
        assertThat(log.warnings).singleElement().asString()
                .contains("Quarkus 4.0.0")
                .contains("Quarkus 3.30.2")
                .contains("may not build");
    }

    @Test
    void unresolvableSameMajorFallsBackToBundledCodestartsWithoutWarning() {
        String coords = selectBaseCodestartsArtifactCoords(BUNDLED, "3.31.0", this::doNotResolve, log);

        assertThat(coords).isEqualTo(BUNDLED);
        assertThat(log.warnings).isEmpty();
    }

    @Test
    void unresolvableOlderMajorFallsBackToBundledCodestartsWithoutWarning() {
        String coords = selectBaseCodestartsArtifactCoords(BUNDLED, "2.16.12.Final", this::doNotResolve, log);

        assertThat(coords).isEqualTo(BUNDLED);
        assertThat(log.warnings).isEmpty();
    }

    private boolean resolve(String coords) {
        resolved.add(coords);
        return true;
    }

    private boolean doNotResolve(String coords) {
        return false;
    }

    private static class RecordingMessageWriter implements MessageWriter {

        final List<String> warnings = new ArrayList<>();

        @Override
        public void info(String msg) {
        }

        @Override
        public void error(String msg) {
        }

        @Override
        public boolean isDebugEnabled() {
            return false;
        }

        @Override
        public void debug(String msg) {
        }

        @Override
        public void warn(String msg) {
            warnings.add(msg);
        }
    }
}
