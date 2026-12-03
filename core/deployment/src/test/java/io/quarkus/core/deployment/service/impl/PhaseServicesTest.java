package io.quarkus.core.deployment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;

class PhaseServicesTest {

    /**
     * Dummy service for test registration.
     */
    static class DummyService {
    }

    enum TestEnum {
        FOO,
        BAR
    }

    @Test
    void testAfterEnumConstant() {
        List<ServiceMetadataBuildItem> metadataItems = new ArrayList<>();
        ServiceRegistrar builder = createBuilder(metadataItems);

        builder.forService(DummyService.class)
                .after(TestEnum.FOO)
                .onStart(ctx -> new DummyService());

        assertThat(metadataItems).hasSize(1);
        ServiceMetadataBuildItem meta = metadataItems.get(0);
        assertThat(meta.dependencies()).hasSize(1);
        Dependency dep = meta.dependencies().get(0);
        assertThat(dep.key()).isEqualTo("io.quarkus.core.deployment.service.impl.PhaseServicesTest$TestEnum\0FOO");
    }

    @Test
    void testAfterPhaseEnumConstant() {
        List<ServiceMetadataBuildItem> metadataItems = new ArrayList<>();
        ServiceRegistrar builder = createBuilder(metadataItems);

        builder.forService(DummyService.class)
                .after(Phase.DATA)
                .onStart(ctx -> new DummyService());

        assertThat(metadataItems).hasSize(1);
        ServiceMetadataBuildItem meta = metadataItems.get(0);
        assertThat(meta.dependencies()).hasSize(1);
        Dependency dep = meta.dependencies().get(0);
        assertThat(dep.key()).isEqualTo("io.quarkus.core.Phase\0DATA");
    }

    @Test
    void testBeforeEnumConstant() {
        List<ServiceMetadataBuildItem> metadataItems = new ArrayList<>();
        ServiceRegistrar builder = createBuilder(metadataItems);

        builder.forService(DummyService.class)
                .before(TestEnum.BAR)
                .onStart(ctx -> new DummyService());

        // The metadata item won't have beforeKeys, but we can verify it doesn't throw.
        assertThat(metadataItems).hasSize(1);
    }

    @Test
    void testBeforePhaseEnumConstantProhibited() {
        List<ServiceMetadataBuildItem> metadataItems = new ArrayList<>();
        ServiceRegistrar builder = createBuilder(metadataItems);

        assertThatThrownBy(() -> {
            builder.forService(DummyService.class)
                    .before(Phase.DATA)
                    .onStart(ctx -> new DummyService());
        })
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot declare a 'before' dependency on Phase");
    }

    @Test
    void testBeforePhaseClassProhibited() {
        List<ServiceMetadataBuildItem> metadataItems = new ArrayList<>();
        ServiceRegistrar builder = createBuilder(metadataItems);

        assertThatThrownBy(() -> {
            builder.forService(DummyService.class)
                    .before(Phase.class)
                    .onStart(ctx -> new DummyService());
        })
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot declare a 'before' dependency on Phase");
    }

    private static ServiceRegistrar createBuilder(List<ServiceMetadataBuildItem> metadataItems) {
        return new ServiceRegistrarImpl(
                m -> {
                },
                s -> {
                },
                metadataItems::add,
                s -> {
                },
                r -> {
                },
                "testBuildStep");
    }
}
