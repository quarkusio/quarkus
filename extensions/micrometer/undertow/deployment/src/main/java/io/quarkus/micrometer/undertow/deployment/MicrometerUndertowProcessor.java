package io.quarkus.micrometer.undertow.deployment;

import jakarta.servlet.DispatcherType;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.micrometer.deployment.binder.HttpBinderProcessor.HttpServerBinderEnabled;
import io.quarkus.undertow.deployment.FilterBuildItem;

/**
 * Registers the Micrometer HTTP server metrics filter with Undertow.
 * <p>
 * This lives in a separate extension, conditionally added only when {@code quarkus-undertow} is
 * present, so that applications without a servlet container do not need the Undertow deployment
 * SPI on the augmentation classpath. Build step method signatures are resolved for every
 * discovered processor regardless of launch mode or {@code onlyIf} guards, so a build step
 * referencing {@link FilterBuildItem} cannot live in the main Micrometer deployment module
 * without pinning that SPI there permanently.
 */
@BuildSteps(onlyIf = HttpServerBinderEnabled.class)
public class MicrometerUndertowProcessor {

    private static final String UNDERTOW_SERVLET_FILTER_CLASS_NAME = "io.quarkus.micrometer.undertow.runtime.VertxMeterBinderUndertowServletFilter";

    @BuildStep
    void enableHttpServerSupport(BuildProducer<FilterBuildItem> servletFilters,
            BuildProducer<AdditionalBeanBuildItem> additionalBeans) {

        servletFilters.produce(
                FilterBuildItem.builder("metricsFilter", UNDERTOW_SERVLET_FILTER_CLASS_NAME)
                        .setAsyncSupported(true)
                        .addFilterUrlMapping("*", DispatcherType.FORWARD)
                        .addFilterUrlMapping("*", DispatcherType.INCLUDE)
                        .addFilterUrlMapping("*", DispatcherType.REQUEST)
                        .addFilterUrlMapping("*", DispatcherType.ASYNC)
                        .addFilterUrlMapping("*", DispatcherType.ERROR)
                        .build());

        additionalBeans.produce(AdditionalBeanBuildItem.builder()
                .addBeanClass(UNDERTOW_SERVLET_FILTER_CLASS_NAME)
                .setUnremovable().build());
    }
}
