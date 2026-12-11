package io.quarkus.deployment.steps;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.quarkus.bootstrap.json.Json;
import io.quarkus.bootstrap.json.Json.JsonArrayBuilder;
import io.quarkus.bootstrap.json.Json.JsonObjectBuilder;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.LambdaReflectionBuildItem;
import io.quarkus.deployment.pkg.steps.NativeOrNativeSourcesBuild;

/**
 * Generates lambda reflection metadata for serializable lambdas in native mode.
 * <p>
 * @formatter:off
 * Schema used:
 * <a href="https://github.com/graalvm/graalvm-community-jdk25u/blob/master/docs/reference-manual/native-image/assets/reachability-metadata-schema-v1.2.0.json">reachability-metadata-schema-v1.2.0.json</a>
 * <p>
 * See <a href="https://www.graalvm.org/latest/reference-manual/native-image/metadata/#serialization-metadata-registration-in-code">serialization-metadata</a>
 * and <a href="https://github.com/oracle/graal/issues/13665">Lambda deserialization ergonomics</a>
 * Notes on proper testing: At least integration-tests modules main and native-image-annotations.
 * @formatter:on
 */
public class NativeImageLambdaReflectionConfigStep {

    private static final String JAVA_IO_SERIALIZABLE = "java.io.Serializable";

    @BuildStep(onlyIf = NativeOrNativeSourcesBuild.class)
    void generateLambdaReflectionConfig(BuildProducer<GeneratedResourceBuildItem> lambdaReflectionConfig,
            List<LambdaReflectionBuildItem> lambdaReflectionBuildItems) {

        final Map<String, Set<LambdaReflectionBuildItem>> lambdasByDeclaringClass = new HashMap<>();

        for (LambdaReflectionBuildItem lambda : lambdaReflectionBuildItems) {
            lambdasByDeclaringClass.computeIfAbsent(lambda.getDeclaringClass(), k -> new HashSet<>()).add(lambda);
        }

        if (lambdasByDeclaringClass.isEmpty()) {
            return;
        }

        final JsonObjectBuilder root = Json.object();
        final JsonArrayBuilder reflectionArray = buildReflectionArray(lambdasByDeclaringClass);
        if (!reflectionArray.isEmpty()) {
            root.put("reflection", reflectionArray);
        }
        try (StringWriter writer = new StringWriter()) {
            root.appendTo(writer);
            lambdaReflectionConfig.produce(new GeneratedResourceBuildItem(
                    "META-INF/native-image/lambda/reachability-metadata.json",
                    writer.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private JsonArrayBuilder buildReflectionArray(
            Map<String, Set<LambdaReflectionBuildItem>> lambdasByDeclaringClass) {
        // We use sorted array so as the order of elements remains the same between builds.
        final JsonArrayBuilder reflectionArray = Json.sortedArray();
        // lambda metadata for each declaring class
        for (Map.Entry<String, Set<LambdaReflectionBuildItem>> entry : lambdasByDeclaringClass.entrySet()) {
            final String declaringClass = entry.getKey();
            // $deserializeLambda$ method registration for the declaring class
            // Why? https://github.com/oracle/graal/issues/13665
            reflectionArray.add(Json.object()
                    .put("type", declaringClass)
                    .put("methods", Json.sortedArray()
                            .add(Json.object()
                                    .put("name", "$deserializeLambda$")
                                    // We don't sort parameter types, order matters.
                                    .put("parameterTypes", Json.array()
                                            .add("java.lang.invoke.SerializedLambda")))));
            // add lambda descriptor for each lambda
            for (LambdaReflectionBuildItem lambda : entry.getValue()) {
                final JsonObjectBuilder lambdaObj = Json.object();
                final JsonObjectBuilder lambdaDescriptor = Json.object();
                lambdaDescriptor.put("declaringClass", lambda.getDeclaringClass());
                if (lambda.getDeclaringMethod() != null) {
                    // When present, declaringMethod is guaranteed to be not blank
                    final JsonObjectBuilder declaringMethodObj = Json.object();
                    declaringMethodObj.put("name", lambda.getDeclaringMethod());
                    final JsonArrayBuilder paramTypesArray = Json.array();
                    paramTypesArray.addAll(Arrays.asList(lambda.getParameterTypes()));
                    declaringMethodObj.put("parameterTypes", paramTypesArray);
                    lambdaDescriptor.put("declaringMethod", declaringMethodObj);
                }

                final Set<String> interfaces = new HashSet<>(Arrays.asList(lambda.getInterfaces()));
                interfaces.add(JAVA_IO_SERIALIZABLE);
                final JsonArrayBuilder interfacesArray = Json.sortedArray();
                interfacesArray.addAll(interfaces);
                lambdaDescriptor.put("interfaces", interfacesArray);
                lambdaObj.put("lambda", lambdaDescriptor);
                reflectionArray.add(Json.object()
                        .put("type", lambdaObj)
                        .put("allDeclaredFields", true)
                        .put("allDeclaredMethods", true));
            }
        }
        return reflectionArray;
    }
}
