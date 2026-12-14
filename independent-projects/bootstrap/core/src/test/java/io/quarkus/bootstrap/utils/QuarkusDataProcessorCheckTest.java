package io.quarkus.bootstrap.utils;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class QuarkusDataProcessorCheckTest {

    private static final Set<String> DATA = Set.of(QuarkusDataProcessorCheck.QUARKUS_DATA_HIBERNATE);
    private static final Set<String> DATA_AND_HIBERNATE_PROCESSOR = Set.of(QuarkusDataProcessorCheck.QUARKUS_DATA_HIBERNATE,
            QuarkusDataProcessorCheck.HIBERNATE_PROCESSOR);

    @Test
    void hibernateProcessorOnClasspathIsRejected() {
        assertThat(QuarkusDataProcessorCheck.validate(DATA_AND_HIBERNATE_PROCESSOR, List.of(), true, List.of(), false))
                .contains("hibernate-processor").contains(QuarkusDataProcessorCheck.SKIP_PROPERTY);
    }

    @Test
    void hibernateProcessorPathIsRejected() {
        assertThat(QuarkusDataProcessorCheck.validate(DATA, List.of(QuarkusDataProcessorCheck.HIBERNATE_PROCESSOR), false,
                List.of(), false)).isNotNull();
    }

    @Test
    void noProcessorIsAccepted() {
        assertThat(QuarkusDataProcessorCheck.validate(DATA, List.of(), true, List.of(), false)).isNull();
        assertThat(QuarkusDataProcessorCheck.validate(DATA, List.of(), false, List.of(), false)).isNull();
    }

    @Test
    void otherProcessorIsAccepted() {
        assertThat(QuarkusDataProcessorCheck.validate(DATA, List.of("io.quarkus:quarkus-extension-processor"), true,
                List.of(), false)).isNull();
    }

    @Test
    void quarkusDataProcessorIsAccepted() {
        assertThat(QuarkusDataProcessorCheck.validate(DATA, List.of(QuarkusDataProcessorCheck.QUARKUS_DATA_PROCESSOR), true,
                List.of(), false)).isNull();
        // explicit processor paths override discovery on the classpath
        assertThat(QuarkusDataProcessorCheck.validate(DATA_AND_HIBERNATE_PROCESSOR,
                List.of(QuarkusDataProcessorCheck.QUARKUS_DATA_PROCESSOR), true, List.of(), false)).isNull();
    }

    @Test
    void disabledOrUnrelated() {
        assertThat(QuarkusDataProcessorCheck.validate(DATA_AND_HIBERNATE_PROCESSOR, List.of(), true, List.of(), true)).isNull();
        assertThat(QuarkusDataProcessorCheck.validate(Set.of(QuarkusDataProcessorCheck.HIBERNATE_PROCESSOR), List.of(), true,
                List.of(), false)).isNull();
        assertThat(QuarkusDataProcessorCheck.validate(DATA_AND_HIBERNATE_PROCESSOR, List.of(), true,
                List.of("org.acme.Other"), false)).isNull();
    }
}
