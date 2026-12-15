package io.quarkus.extest.deployment;

import java.lang.invoke.SerializedLambda;
import java.util.function.Function;

import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.nativeimage.LambdaReflectionBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.extest.runtime.lambda.MethodlessLambdaHolder;

public class LambdaSerializationBuildStep {

    @BuildStep
    void registerMethodlessLambda(BuildProducer<LambdaReflectionBuildItem> lambdaReflection,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClass) {
        // Lambda serialization needs SerializedLambda and the types it uses internally registered
        reflectiveClass.produce(ReflectiveClassBuildItem
                .builder(SerializedLambda.class.getName(), String.class.getName(), Object[].class.getName())
                .reason(getClass().getName())
                .serialization()
                .build());
        lambdaReflection.produce(LambdaReflectionBuildItem.builder(MethodlessLambdaHolder.class.getName())
                .interfaces(Function.class.getName())
                .build());
    }
}
