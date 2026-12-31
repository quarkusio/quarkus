package io.quarkus.deployment.steps;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;

import org.jboss.logging.Logger;

import io.quarkus.deployment.GeneratedClassGizmo2Adaptor;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.BytecodeTransformerBuildItem;
import io.quarkus.deployment.builditem.GeneratedClassBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.GeneratedServiceProviderBuildItem;
import io.quarkus.deployment.builditem.MaterializeLambdasBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ConstantBootstrapBuildItem;
import io.quarkus.deployment.lambda.LambdaMaterializer;
import io.quarkus.deployment.util.IoUtil;
import io.quarkus.gizmo2.ClassOutput;
import io.smallrye.classfile.ClassHierarchyResolver;

/**
 * Rewrites the lambdas of the classes listed by {@link MaterializeLambdasBuildItem}s into generated classes.
 */
public class LambdaMaterializationBuildStep {

    private static final Logger log = Logger.getLogger(LambdaMaterializationBuildStep.class);

    @BuildStep
    void materializeLambdas(List<MaterializeLambdasBuildItem> classes,
            BuildProducer<BytecodeTransformerBuildItem> transformers,
            BuildProducer<GeneratedClassBuildItem> generatedClasses,
            BuildProducer<GeneratedResourceBuildItem> generatedResources,
            BuildProducer<GeneratedServiceProviderBuildItem> generatedServiceProviders,
            BuildProducer<ConstantBootstrapBuildItem> constantBootstraps) throws IOException {
        ClassOutput output = new GeneratedClassGizmo2Adaptor(generatedClasses, generatedResources,
                generatedServiceProviders, constantBootstraps, false);
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        ClassHierarchyResolver classHierarchyResolver = ClassHierarchyResolver.ofResourceParsing(classLoader).cached();
        Set<String> seen = new HashSet<>();
        for (MaterializeLambdasBuildItem item : classes) {
            String className = item.getClassName();
            if (!seen.add(className)) {
                continue;
            }
            byte[] bytes = IoUtil.readClassAsBytes(classLoader, className);
            if (bytes == null) {
                throw new IllegalArgumentException("Cannot rewrite the lambdas of " + className + ": class not found");
            }
            // the generated classes are produced now, from the class as it is on the class path; the host class is
            // rewritten when the transformers run, from the bytes it has by then, which lead to the same classes
            LambdaMaterializer.Result result;
            try {
                result = LambdaMaterializer.materialize(bytes, output, classHierarchyResolver);
            } catch (IllegalArgumentException e) {
                // the stack maps of the rewritten methods depend on a class that is not there, an optional
                // dependency for instance: the class works as it is, only its lambdas are not rewritten
                log.warnf("Cannot rewrite the lambdas of %s, leaving them as they are: %s", className, e.getMessage());
                continue;
            }
            if (result.generatedClasses() == 0) {
                log.debugf("No lambda to rewrite in %s", className);
                continue;
            }
            transformers.produce(new BytecodeTransformerBuildItem.Builder()
                    .setClassToTransform(className)
                    .setCacheable(true)
                    .setInputTransformer(new BiFunction<String, byte[], byte[]>() {
                        @Override
                        public byte[] apply(String name, byte[] input) {
                            // the generated classes were produced above
                            return LambdaMaterializer.rewrite(input, classHierarchyResolver);
                        }
                    })
                    .build());
            log.debugf("Rewrote %d lambdas of %s", result.generatedClasses(), className);
        }
    }
}
