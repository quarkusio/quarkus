package io.quarkus.funqy.deployment.bindings;

import java.util.Optional;

import io.quarkus.amazon.lambda.deployment.AmazonLambdaCommonProcessor;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.deployment.SyntheticBeansRuntimeInitBuildItem;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.core.deployment.service.VoidServiceBuilder1;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.pkg.steps.NativeBuild;
import io.quarkus.funqy.deployment.FunctionInitializedBuildItem;
import io.quarkus.funqy.lambda.FunqyLambdaBindingRecorder;
import io.quarkus.funqy.lambda.config.FunqyAmazonBuildTimeConfig;
import io.quarkus.funqy.lambda.config.FunqyAmazonConfig;
import io.quarkus.funqy.runtime.FunctionRegistry;
import io.quarkus.funqy.runtime.FunqyConfig;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.value.registry.ValueRegistry;

public class FunqyLambdaBuildStep {

    public static final String FUNQY_AMAZON_LAMBDA = "funqy-amazon-lambda";

    private static final String INVOKER_SERVICE = "io.quarkus.funqy-amazon-lambda.invoker";

    /**
     * @deprecated A service now chooses the invoker, and no build step consumes this build item.
     */
    @Deprecated(forRemoval = true)
    public static final class RuntimeComplete extends SimpleBuildItem {
    }

    @BuildStep()
    public void init(ServiceRegistrar serviceRegistrar,
            BuildProducer<FeatureBuildItem> feature,
            Optional<FunctionInitializedBuildItem> hasFunctions) {
        if (!hasFunctions.isPresent() || hasFunctions.get() == null)
            return;
        feature.produce(new FeatureBuildItem(FUNQY_AMAZON_LAMBDA));
        serviceRegistrar
                .forService("io.quarkus.funqy-amazon-lambda.bindings")
                .atPhase(Phase.STATIC_INIT)
                .require(BeanContainer.class)
                .require(FunctionRegistry.class)
                .after(AmazonLambdaCommonProcessor.OBJECT_MAPPER_SERVICE)
                .onStart((ctx, beanContainer, registry) -> FunqyLambdaBindingRecorder.init(beanContainer, registry));
    }

    @BuildStep
    public RuntimeComplete choose(ServiceRegistrar serviceRegistrar,
            Optional<FunctionInitializedBuildItem> hasFunctions,
            FunqyAmazonBuildTimeConfig amazonBuildTimeConfig) {
        if (!hasFunctions.isPresent() || hasFunctions.get() == null) {
            throw new RuntimeException("There are no functions to process lambda");
        }
        serviceRegistrar
                .forService(INVOKER_SERVICE)
                .atPhase(Phase.INIT)
                .require(FunctionRegistry.class)
                .require(FunqyConfig.class)
                .require(FunqyAmazonConfig.class)
                .onStart((ctx, registry, config, amazonConfig) -> FunqyLambdaBindingRecorder.chooseInvoker(registry,
                        config, amazonBuildTimeConfig, amazonConfig));
        return new RuntimeComplete();
    }

    /**
     * This should only run when building a native image
     */
    @BuildStep(onlyIf = NativeBuild.class)
    public void startPoolLoop(ServiceRegistrar serviceRegistrar,
            LaunchModeBuildItem launchModeBuildItem) {
        LaunchMode launchMode = launchModeBuildItem.getLaunchMode();
        pollLoopService(serviceRegistrar)
                .onStart((ctx, container) -> FunqyLambdaBindingRecorder.startPollLoop(
                        container.instance(ValueRegistry.class).get(), ctx, launchMode));
    }

    @BuildStep(onlyIfNot = NativeBuild.class)
    public void startPoolLoopDevOrTest(ServiceRegistrar serviceRegistrar,
            LaunchModeBuildItem launchModeBuildItem) {
        LaunchMode mode = launchModeBuildItem.getLaunchMode();
        if (mode.isDevOrTest()) {
            pollLoopService(serviceRegistrar)
                    .onStart((ctx, container) -> FunqyLambdaBindingRecorder.startPollLoop(
                            container.instance(ValueRegistry.class).get(), ctx, mode));
        }
    }

    private static VoidServiceBuilder1<ArcContainer> pollLoopService(ServiceRegistrar serviceRegistrar) {
        return serviceRegistrar
                .forService("io.quarkus.funqy-amazon-lambda.poll-loop")
                .atPhase(Phase.SERVING)
                .after(INVOKER_SERVICE)
                .require(ArcContainer.class)
                // the value registry is a runtime-init synthetic bean
                .afterBuildItem(SyntheticBeansRuntimeInitBuildItem.class)
                // start polling once the other services have started
                .afterBuildItem(ServiceStartBuildItem.class);
    }
}
