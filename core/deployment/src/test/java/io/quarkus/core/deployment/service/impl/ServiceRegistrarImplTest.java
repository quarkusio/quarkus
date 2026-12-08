package io.quarkus.core.deployment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.deployment.builditem.MainBytecodeRecorderBuildItem;
import io.quarkus.deployment.builditem.StaticBytecodeRecorderBuildItem;
import io.quarkus.deployment.recording.BytecodeRecorderImpl;
import io.quarkus.runtime.RuntimeValue;

/**
 * Tests for the service-to-recorder bridge methods in {@link ServiceRegistrarImpl}.
 * <p>
 * Only the {@code serviceAsRuntimeValue} family is tested here because
 * {@code getRecorderProxy} requires the deployment classloader
 * ({@code visibleDefineClass}) for {@link io.quarkus.deployment.proxy.ProxyFactory}.
 * Full end-to-end testing of {@code getRecorderProxy} is covered by
 * integration tests during extension migration.
 */
class ServiceRegistrarImplTest {

    /**
     * Dummy interface for testing service-to-recorder bridge methods.
     */
    interface TestService {
    }

    @Test
    void serviceAsRuntimeValueReturnsReturnedProxy() {
        List<MainBytecodeRecorderBuildItem> recorderItems = new ArrayList<>();
        ServiceRegistrarImpl builder = createBuilder(recorderItems, new ArrayList<>());

        RuntimeValue<TestService> rv = builder.serviceAsRuntimeValue(TestService.class);

        assertThat(rv).isInstanceOf(BytecodeRecorderImpl.ReturnedProxy.class);
        BytecodeRecorderImpl.ReturnedProxy proxy = (BytecodeRecorderImpl.ReturnedProxy) rv;
        assertThat(proxy.__returned$proxy$key())
                .isEqualTo("runtimevalue:io.quarkus.core.deployment.service.impl.ServiceRegistrarImplTest$TestService");
        assertThat(proxy.__static$$init()).isFalse();
    }

    @Test
    void serviceAsRuntimeValueProducesWrapperAction() {
        List<MainBytecodeRecorderBuildItem> recorderItems = new ArrayList<>();
        ServiceRegistrarImpl builder = createBuilder(recorderItems, new ArrayList<>());

        builder.serviceAsRuntimeValue(TestService.class);

        assertThat(recorderItems).hasSize(1);
        TransliteratedAction ta = recorderItems.get(0).getTransliteratedAction();
        assertThat(ta).isInstanceOf(TransliteratedAction.RuntimeValueWrapper.class);
        TransliteratedAction.RuntimeValueWrapper rvw = (TransliteratedAction.RuntimeValueWrapper) ta;
        assertThat(rvw.sourceServiceKey())
                .isEqualTo("io.quarkus.core.deployment.service.impl.ServiceRegistrarImplTest$TestService");
        assertThat(rvw.rvKey())
                .isEqualTo("runtimevalue:io.quarkus.core.deployment.service.impl.ServiceRegistrarImplTest$TestService");
        assertThat(rvw.staticInit()).isFalse();
    }

    @Test
    void namedServiceAsRuntimeValueUsesNameInKey() {
        List<MainBytecodeRecorderBuildItem> recorderItems = new ArrayList<>();
        ServiceRegistrarImpl builder = createBuilder(recorderItems, new ArrayList<>());

        RuntimeValue<TestService> rv = builder.serviceAsRuntimeValue(TestService.class, "primary");

        BytecodeRecorderImpl.ReturnedProxy proxy = (BytecodeRecorderImpl.ReturnedProxy) rv;
        assertThat(proxy.__returned$proxy$key())
                .isEqualTo(
                        "runtimevalue:io.quarkus.core.deployment.service.impl.ServiceRegistrarImplTest$TestService\0primary");
    }

    @Test
    void staticInitServiceAsRuntimeValueSetsStaticInitFlag() {
        List<StaticBytecodeRecorderBuildItem> staticItems = new ArrayList<>();
        ServiceRegistrarImpl builder = createBuilder(new ArrayList<>(), staticItems);

        RuntimeValue<TestService> rv = builder.staticInitServiceAsRuntimeValue(TestService.class);

        BytecodeRecorderImpl.ReturnedProxy proxy = (BytecodeRecorderImpl.ReturnedProxy) rv;
        assertThat(proxy.__static$$init()).isTrue();

        assertThat(staticItems).hasSize(1);
        TransliteratedAction ta = staticItems.get(0).getTransliteratedAction();
        assertThat(ta).isInstanceOf(TransliteratedAction.RuntimeValueWrapper.class);
        assertThat(ta.staticInit()).isTrue();
    }

    @Test
    void namedStaticInitServiceAsRuntimeValueUsesNameInKey() {
        List<StaticBytecodeRecorderBuildItem> staticItems = new ArrayList<>();
        ServiceRegistrarImpl builder = createBuilder(new ArrayList<>(), staticItems);

        RuntimeValue<TestService> rv = builder.staticInitServiceAsRuntimeValue(TestService.class, "named");

        BytecodeRecorderImpl.ReturnedProxy proxy = (BytecodeRecorderImpl.ReturnedProxy) rv;
        assertThat(proxy.__returned$proxy$key())
                .isEqualTo("runtimevalue:io.quarkus.core.deployment.service.impl.ServiceRegistrarImplTest$TestService\0named");
        assertThat(proxy.__static$$init()).isTrue();
    }

    // ── Helpers ──

    /**
     * Create an {@link ServiceRegistrarImpl} with capturing lists for produced build items.
     *
     * @param recorderItems list to capture runtime recorder items
     * @param staticItems list to capture static-init recorder items
     * @return the action builder
     */
    private static ServiceRegistrarImpl createBuilder(
            List<MainBytecodeRecorderBuildItem> recorderItems,
            List<StaticBytecodeRecorderBuildItem> staticItems) {
        return new ServiceRegistrarImpl(
                recorderItems::add,
                staticItems::add,
                m -> {
                },
                m -> {
                },
                m -> {
                },
                "testBuildStep");
    }
}
