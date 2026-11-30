package io.quarkus.micrometer.deployment;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.BytecodeTransformerBuildItem;

/**
 * LatencyUtils is an optional dependency of Micrometer, only needed for pause detection.
 * <p>
 * When it is not on the classpath, we remove the references to it from {@code AbstractTimer} so that native image builds
 * don't fail on the unresolved LatencyUtils types.
 * <p>
 * Executed even if the extension is disabled as {@code AbstractTimer} might still end up in the native executable.
 */
public class MicrometerLatencyUtilsProcessor {

    @BuildStep
    void removeLatencyUtilsReferences(BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformers) {
        if (QuarkusClassLoader.isClassPresentAtRuntime(LatencyUtilsStrippingClassVisitor.LATENCY_UTILS_CLASS)) {
            // LatencyUtils is present, pause detection is fully supported
            return;
        }
        if (!QuarkusClassLoader.isClassPresentAtRuntime(LatencyUtilsStrippingClassVisitor.ABSTRACT_TIMER)) {
            // micrometer-core is a dependency of the extension so this should never happen:
            // if it does, Micrometer has been refactored and the transformation needs to be revisited
            throw new IllegalStateException("Unable to find " + LatencyUtilsStrippingClassVisitor.ABSTRACT_TIMER
                    + ", " + MicrometerLatencyUtilsProcessor.class.getName() + " needs to be updated");
        }

        bytecodeTransformers.produce(new BytecodeTransformerBuildItem.Builder()
                .setClassToTransform(LatencyUtilsStrippingClassVisitor.ABSTRACT_TIMER)
                .setCacheable(true)
                .setVisitorFunction(LatencyUtilsStrippingClassVisitor::new)
                .build());
    }
}
