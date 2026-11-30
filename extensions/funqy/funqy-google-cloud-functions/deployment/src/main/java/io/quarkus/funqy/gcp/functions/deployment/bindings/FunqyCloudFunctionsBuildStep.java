package io.quarkus.funqy.gcp.functions.deployment.bindings;

import java.util.List;
import java.util.Optional;

import io.quarkus.arc.deployment.BeanContainerBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.funqy.deployment.FunctionBuildItem;
import io.quarkus.funqy.deployment.FunctionInitializedBuildItem;
import io.quarkus.funqy.gcp.functions.FunqyCloudFunctionsBindingRecorder;
import io.quarkus.funqy.runtime.FunctionRegistry;
import io.quarkus.funqy.runtime.FunqyConfig;
import io.quarkus.jackson.runtime.JsonMapperProducer;
import tools.jackson.databind.ObjectMapper;

public class FunqyCloudFunctionsBuildStep {
    private static final String FEATURE_NAME = "funqy-google-cloud-functions";

    @BuildStep
    public FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE_NAME);
    }

    @BuildStep
    public RunTimeConfigurationDefaultBuildItem disableBanner() {
        // the banner is not displayed well inside the Google Cloud Function logs
        return new RunTimeConfigurationDefaultBuildItem("quarkus.banner.enabled", "false");
    }

    @BuildStep
    public void init(List<FunctionBuildItem> functions,
            ServiceRegistrar serviceRegistrar,
            Optional<FunctionInitializedBuildItem> hasFunctions) {
        if (!hasFunctions.isPresent())
            return;

        serviceRegistrar
                .forService("io.quarkus.funqy-google-cloud-functions.init")
                .atPhase(Phase.STATIC_INIT)
                .require(BeanContainer.class)
                .require(FunctionRegistry.class)
                .afterBuildItem(BeanContainerBuildItem.class) // make sure beanContainer is initialized
                .onStart((ctx, beanContainer, registry) -> FunqyCloudFunctionsBindingRecorder.init(beanContainer, registry));
    }

    @BuildStep
    public void choose(ServiceRegistrar serviceRegistrar, Optional<FunctionInitializedBuildItem> hasFunctions) {
        if (!hasFunctions.isPresent())
            return;

        serviceRegistrar
                .forService("io.quarkus.funqy-google-cloud-functions.invoker")
                .atPhase(Phase.APPLICATION)
                .require(FunqyConfig.class)
                .require(FunctionRegistry.class)
                .onStart((ctx, config, registry) -> FunqyCloudFunctionsBindingRecorder.chooseInvoker(config, registry));
    }

    @BuildStep
    public void markObjectMapperUnremovable(BuildProducer<UnremovableBeanBuildItem> unremovable) {
        unremovable.produce(new UnremovableBeanBuildItem(
                new UnremovableBeanBuildItem.BeanClassNameExclusion(ObjectMapper.class.getName())));
        unremovable.produce(new UnremovableBeanBuildItem(
                new UnremovableBeanBuildItem.BeanClassNameExclusion(JsonMapperProducer.class.getName())));
    }
}
