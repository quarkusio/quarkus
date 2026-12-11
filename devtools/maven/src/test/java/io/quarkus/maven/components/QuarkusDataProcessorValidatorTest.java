package io.quarkus.maven.components;

import static io.quarkus.maven.components.QuarkusDataProcessorValidator.HIBERNATE_PROCESSOR;
import static io.quarkus.maven.components.QuarkusDataProcessorValidator.HIBERNATE_PROCESSOR_CLASS;
import static io.quarkus.maven.components.QuarkusDataProcessorValidator.QUARKUS_DATA_HIBERNATE;
import static io.quarkus.maven.components.QuarkusDataProcessorValidator.QUARKUS_DATA_PROCESSOR;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class QuarkusDataProcessorValidatorTest {

    private static final Set<String> WITH_DATA = Set.of(QUARKUS_DATA_HIBERNATE);

    @Test
    void hibernateProcessorInProcessorPaths() {
        assertThat(QuarkusDataProcessorValidator.validate(WITH_DATA, List.of(HIBERNATE_PROCESSOR), List.of(), false))
                .contains(QUARKUS_DATA_PROCESSOR);
    }

    @Test
    void quarkusProcessorInProcessorPaths() {
        assertThat(QuarkusDataProcessorValidator.validate(WITH_DATA, List.of(QUARKUS_DATA_PROCESSOR), List.of(), false))
                .isNull();
    }

    @Test
    void hibernateProcessorDiscoveredOnClasspath() {
        assertThat(QuarkusDataProcessorValidator.validate(Set.of(QUARKUS_DATA_HIBERNATE, HIBERNATE_PROCESSOR),
                List.of(), List.of(), false)).isNotNull();
        assertThat(QuarkusDataProcessorValidator.validate(
                Set.of(QUARKUS_DATA_HIBERNATE, HIBERNATE_PROCESSOR, QUARKUS_DATA_PROCESSOR),
                List.of(), List.of(), false)).isNull();
    }

    @Test
    void explicitProcessorPathsTakePrecedenceOverClasspath() {
        assertThat(QuarkusDataProcessorValidator.validate(Set.of(QUARKUS_DATA_HIBERNATE, HIBERNATE_PROCESSOR),
                List.of("some:other-processor"), List.of(), false)).isNull();
    }

    @Test
    void notUsingQuarkusData() {
        assertThat(QuarkusDataProcessorValidator.validate(Set.of(HIBERNATE_PROCESSOR), List.of(HIBERNATE_PROCESSOR),
                List.of(), false)).isNull();
    }

    @Test
    void processingDisabledOrHibernateProcessorNotRun() {
        assertThat(QuarkusDataProcessorValidator.validate(WITH_DATA, List.of(HIBERNATE_PROCESSOR), List.of(), true))
                .isNull();
        assertThat(QuarkusDataProcessorValidator.validate(WITH_DATA, List.of(HIBERNATE_PROCESSOR),
                List.of("some.Other"), false)).isNull();
        assertThat(QuarkusDataProcessorValidator.validate(WITH_DATA, List.of(HIBERNATE_PROCESSOR),
                List.of(HIBERNATE_PROCESSOR_CLASS), false)).isNotNull();
    }
}
