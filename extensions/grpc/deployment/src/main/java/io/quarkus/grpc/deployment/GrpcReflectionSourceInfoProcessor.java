package io.quarkus.grpc.deployment;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.jboss.logging.Logger;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.InvalidProtocolBufferException;

import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.pkg.builditem.OutputTargetBuildItem;
import io.quarkus.grpc.reflection.service.SourceInfoDescriptors;

/**
 * Prepares the {@code .proto} comments the reflection service serves.
 * <p>
 * The descriptors embedded in the generated classes have no source info, so the reflection service cannot serve the
 * comments from them. This step collects descriptor sets that have it:
 * <ul>
 * <li>{@code META-INF/grpc/descriptor_set.dsc} in the application and in its dependencies, one per jar (a shared
 * model library can publish its own),</li>
 * <li>the set written by the code generation for the application's own protos, when
 * {@code quarkus.generate-code.grpc.descriptor-set.include-source-info} is set.</li>
 * </ul>
 * Each file is compared with the descriptor of the generated classes, and kept only when it describes the same schema,
 * so a stale set can never change what a client sees. The files kept are written as one generated resource, read by
 * the reflection service at runtime.
 */
public class GrpcReflectionSourceInfoProcessor {

    static final String DESCRIPTOR_SET_RESOURCE = "META-INF/grpc/descriptor_set.dsc";

    private static final Logger LOG = Logger.getLogger(GrpcReflectionSourceInfoProcessor.class);

    private static final String CODEGEN_PREFIX = "quarkus.generate-code.grpc.descriptor-set.";

    @BuildStep
    void collect(OutputTargetBuildItem outputTarget,
            BuildProducer<GeneratedResourceBuildItem> generatedResources,
            BuildProducer<NativeImageResourceBuildItem> nativeResources) throws IOException {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        Map<String, FileDescriptorProto> byName = new LinkedHashMap<>();

        Path codeGenSet = codeGenDescriptorSet(ConfigProvider.getConfig(), outputTarget.getOutputDirectory());
        if (codeGenSet != null) {
            try (InputStream in = Files.newInputStream(codeGenSet)) {
                addFiles(FileDescriptorSet.parseFrom(in), codeGenSet.toString(), byName);
            }
        }
        Enumeration<URL> sets = classLoader.getResources(DESCRIPTOR_SET_RESOURCE);
        while (sets.hasMoreElements()) {
            URL url = sets.nextElement();
            try (InputStream in = url.openStream()) {
                addFiles(FileDescriptorSet.parseFrom(in), url.toString(), byName);
            }
        }

        List<FileDescriptorProto> kept = new ArrayList<>();
        for (FileDescriptorProto file : byName.values()) {
            FileDescriptor generated = generatedDescriptor(file, classLoader);
            if (generated == null) {
                LOG.debugf("No generated class found for %s, its comments are not served", file.getName());
            } else if (!sameSchema(file, generated.toProto())) {
                LOG.warnf("The descriptor set entry for %s does not match the generated classes (stale descriptor set?);"
                        + " the reflection service serves it without comments", file.getName());
            } else {
                kept.add(file);
            }
        }
        if (kept.isEmpty()) {
            return;
        }
        LOG.debugf("The gRPC reflection service serves the comments of %d files", kept.size());
        generatedResources.produce(new GeneratedResourceBuildItem(SourceInfoDescriptors.RESOURCE,
                FileDescriptorSet.newBuilder().addAllFile(kept).build().toByteArray()));
        nativeResources.produce(new NativeImageResourceBuildItem(SourceInfoDescriptors.RESOURCE));
    }

    private static void addFiles(FileDescriptorSet set, String source, Map<String, FileDescriptorProto> byName) {
        for (FileDescriptorProto file : set.getFileList()) {
            if (!file.hasSourceCodeInfo()) {
                continue;
            }
            FileDescriptorProto previous = byName.putIfAbsent(file.getName(), file);
            if (previous != null && !previous.equals(file)) {
                LOG.warnf("Two descriptor sets describe %s differently; keeping the first one, ignoring %s", file.getName(),
                        source);
            }
        }
    }

    /**
     * The set written by {@code GrpcCodeGen} for the application's own protos, when it includes the source info. It is
     * written next to the generated sources, not on the classpath, so it is looked up where the code generation puts
     * it.
     */
    static Path codeGenDescriptorSet(Config config, Path buildDir) {
        if (!config.getOptionalValue(CODEGEN_PREFIX + "generate", Boolean.class).orElse(false)
                || !config.getOptionalValue(CODEGEN_PREFIX + "include-source-info", Boolean.class).orElse(false)) {
            return null;
        }
        String name = config.getOptionalValue(CODEGEN_PREFIX + "name", String.class).orElse("descriptor_set.dsc");
        Optional<String> outputDir = config.getOptionalValue(CODEGEN_PREFIX + "output-dir", String.class);
        List<Path> candidates = outputDir.isPresent()
                ? List.of(buildDir.resolve(outputDir.get()))
                // the default output directory of the code generation: Maven, then Gradle
                : List.of(buildDir.resolve("generated-sources").resolve("grpc"),
                        buildDir.resolve("classes/java/quarkus-generated-sources").resolve("grpc"));
        for (Path dir : candidates) {
            Path set = dir.resolve(name).normalize();
            if (Files.isRegularFile(set)) {
                return set;
            }
        }
        LOG.warnf("The descriptor set of the code generation was not found in %s; its comments are not served", candidates);
        return null;
    }

    /** The descriptor embedded in the generated classes for this file, or {@code null} when there is no such class. */
    static FileDescriptor generatedDescriptor(FileDescriptorProto file, ClassLoader classLoader) {
        try {
            Class<?> outer = Class.forName(outerClassName(file), false, classLoader);
            return (FileDescriptor) outer.getMethod("getDescriptor").invoke(null);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            return null;
        }
    }

    /** The name protoc gives to the outer class of a file, following the rules of the Java code generator. */
    static String outerClassName(FileDescriptorProto file) {
        String outer = file.getOptions().getJavaOuterClassname();
        if (outer.isEmpty()) {
            String base = file.getName().substring(file.getName().lastIndexOf('/') + 1);
            if (base.endsWith(".proto")) {
                base = base.substring(0, base.length() - ".proto".length());
            }
            outer = underscoresToCamelCase(base);
            if (hasTopLevelType(file, outer)) {
                outer += "OuterClass";
            }
        }
        String javaPackage = file.getOptions().hasJavaPackage() ? file.getOptions().getJavaPackage() : file.getPackage();
        return javaPackage.isEmpty() ? outer : javaPackage + "." + outer;
    }

    private static String underscoresToCamelCase(String input) {
        StringBuilder result = new StringBuilder();
        boolean capitalizeNext = true;
        for (char c : input.toCharArray()) {
            if (c >= 'a' && c <= 'z') {
                result.append(capitalizeNext ? Character.toUpperCase(c) : c);
                capitalizeNext = false;
            } else if (c >= 'A' && c <= 'Z') {
                result.append(c);
                capitalizeNext = false;
            } else if (c >= '0' && c <= '9') {
                result.append(c);
                capitalizeNext = true;
            } else {
                capitalizeNext = true;
            }
        }
        return result.toString();
    }

    private static boolean hasTopLevelType(FileDescriptorProto file, String name) {
        return file.getMessageTypeList().stream().anyMatch(m -> m.getName().equals(name))
                || file.getEnumTypeList().stream().anyMatch(e -> e.getName().equals(name))
                || file.getServiceList().stream().anyMatch(s -> s.getName().equals(name));
    }

    /**
     * Whether a file of a descriptor set describes the same schema as the descriptor of the generated classes. Both are
     * parsed again without an extension registry first: a set read from a file keeps custom options (for example a
     * method option defined in another {@code .proto} file) as unknown fields, while the generated descriptor has them
     * resolved as extensions, so the same option would otherwise not compare as equal.
     */
    static boolean sameSchema(FileDescriptorProto withSourceInfo, FileDescriptorProto generated) {
        return withoutSourceInfoAndJsonNames(reparsed(withSourceInfo)).equals(reparsed(generated));
    }

    private static FileDescriptorProto reparsed(FileDescriptorProto file) {
        try {
            return FileDescriptorProto.parseFrom(file.toByteString());
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalStateException("Cannot parse the descriptor of " + file.getName(), e);
        }
    }

    /**
     * The descriptor embedded in the generated classes has no source info and no {@code json_name}: protoc strips both,
     * while it keeps them in a descriptor set. Remove them to compare the schema only.
     */
    static FileDescriptorProto withoutSourceInfoAndJsonNames(FileDescriptorProto file) {
        FileDescriptorProto.Builder builder = file.toBuilder().clearSourceCodeInfo();
        for (DescriptorProto.Builder message : builder.getMessageTypeBuilderList()) {
            clearJsonNames(message);
        }
        for (FieldDescriptorProto.Builder extension : builder.getExtensionBuilderList()) {
            extension.clearJsonName();
        }
        return builder.build();
    }

    private static void clearJsonNames(DescriptorProto.Builder message) {
        for (FieldDescriptorProto.Builder field : message.getFieldBuilderList()) {
            field.clearJsonName();
        }
        for (FieldDescriptorProto.Builder extension : message.getExtensionBuilderList()) {
            extension.clearJsonName();
        }
        for (DescriptorProto.Builder nested : message.getNestedTypeBuilderList()) {
            clearJsonNames(nested);
        }
    }
}
