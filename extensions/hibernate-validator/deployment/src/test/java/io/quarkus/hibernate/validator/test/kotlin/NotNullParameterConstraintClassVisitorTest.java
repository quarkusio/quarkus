package io.quarkus.hibernate.validator.test.kotlin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.quarkus.deployment.util.AsmUtil;
import io.quarkus.hibernate.validator.deployment.kotlin.NotNullParameterConstraintClassVisitor;

public class NotNullParameterConstraintClassVisitorTest {
    private static final String JETBRAINS_NOT_NULL_DESCRIPTOR = "Lorg/jetbrains/annotations/NotNull;";
    private static final String STRING_METHOD_DESCRIPTOR = "(Ljava/lang/String;Ljava/lang/String;)V";
    private static final String INTEGER_METHOD_DESCRIPTOR = "(Ljava/lang/Integer;)V";
    private static final String OBJECT_METHOD_DESCRIPTOR = "(Ljava/lang/Object;)V";
    private static final String SUSPEND_METHOD_DESCRIPTOR = "(Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;";

    @Test
    void addsRuntimeVisibleAnnotationsOnlyToSelectedMethodsAndParameters() {
        byte[] transformed = transform(
                fixtureClass(),
                Map.of(
                        method("endpoint", STRING_METHOD_DESCRIPTOR), Set.of(1),
                        method("suspendEndpoint", SUSPEND_METHOD_DESCRIPTOR), Set.of(0)));

        Map<String, Map<Integer, List<ParameterAnnotation>>> annotations = annotations(transformed);

        assertThat(annotations.get(method("endpoint", STRING_METHOD_DESCRIPTOR)).get(0))
                .containsExactly(new ParameterAnnotation(JETBRAINS_NOT_NULL_DESCRIPTOR, false));
        assertThat(annotations.get(method("endpoint", STRING_METHOD_DESCRIPTOR)).get(1))
                .containsExactlyInAnyOrder(
                        new ParameterAnnotation(JETBRAINS_NOT_NULL_DESCRIPTOR, false),
                        new ParameterAnnotation(NotNullParameterConstraintClassVisitor.JAKARTA_NOT_NULL_DESCRIPTOR, true));
        assertThat(annotations.get(method("endpoint", INTEGER_METHOD_DESCRIPTOR)).get(0))
                .containsExactly(new ParameterAnnotation(JETBRAINS_NOT_NULL_DESCRIPTOR, false));
        assertThat(annotations.get(method("untouched", OBJECT_METHOD_DESCRIPTOR)).get(0))
                .containsExactly(new ParameterAnnotation(JETBRAINS_NOT_NULL_DESCRIPTOR, false));
        assertThat(annotations.get(method("suspendEndpoint", SUSPEND_METHOD_DESCRIPTOR)).get(0))
                .containsExactlyInAnyOrder(
                        new ParameterAnnotation(JETBRAINS_NOT_NULL_DESCRIPTOR, false),
                        new ParameterAnnotation(NotNullParameterConstraintClassVisitor.JAKARTA_NOT_NULL_DESCRIPTOR, true));
        assertThat(annotations.get(method("suspendEndpoint", SUSPEND_METHOD_DESCRIPTOR))).doesNotContainKey(1);
    }

    @Test
    void emptySelectionLeavesParameterAnnotationsUnchanged() {
        var fixture = fixtureClass();

        assertThat(annotations(transform(fixture, Map.of())))
                .isEqualTo(annotations(fixture));
    }

    // Shorter invocation.
    private static String method(String name, String descriptor) {
        return NotNullParameterConstraintClassVisitor.methodKey(name, descriptor);
    }

    private static byte[] transform(byte[] bytes, Map<String, Set<Integer>> selectedParameters) {
        var reader = new ClassReader(bytes);
        var writer = new ClassWriter(reader, 0);
        reader.accept(new NotNullParameterConstraintClassVisitor(writer, selectedParameters), 0);
        return writer.toByteArray();
    }

    private static Map<String, Map<Integer, List<ParameterAnnotation>>> annotations(byte[] bytes) {
        var result = new HashMap<String, Map<Integer, List<ParameterAnnotation>>>();
        new ClassReader(bytes).accept(new ClassVisitor(AsmUtil.ASM_API_VERSION) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                    String[] exceptions) {
                var methodAnnotations = new HashMap<Integer, List<ParameterAnnotation>>();
                result.put(method(name, descriptor), methodAnnotations);
                return new MethodVisitor(AsmUtil.ASM_API_VERSION) {
                    @Override
                    public AnnotationVisitor visitParameterAnnotation(int parameter, String annotationDescriptor,
                            boolean visible) {
                        methodAnnotations.computeIfAbsent(parameter, ignored -> new ArrayList<>())
                                .add(new ParameterAnnotation(annotationDescriptor, visible));
                        return null;
                    }
                };
            }
            // We only read annotations, skip the rest.
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        return result;
    }

    private static byte[] fixtureClass() {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "io/quarkus/test/Resource", null, "java/lang/Object", null);

        addVoidMethod(writer, "endpoint", STRING_METHOD_DESCRIPTOR, Set.of(0, 1));
        addVoidMethod(writer, "endpoint", INTEGER_METHOD_DESCRIPTOR, Set.of(0));
        addVoidMethod(writer, "untouched", OBJECT_METHOD_DESCRIPTOR, Set.of(0));

        var suspendVisitor = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "suspendEndpoint",
                SUSPEND_METHOD_DESCRIPTOR, null, null);
        // Only annotate the first parameter, ignore the Continuation.
        suspendVisitor.visitParameterAnnotation(0, JETBRAINS_NOT_NULL_DESCRIPTOR, false).visitEnd();
        suspendVisitor.visitCode();
        suspendVisitor.visitInsn(Opcodes.ACONST_NULL);
        suspendVisitor.visitInsn(Opcodes.ARETURN);
        suspendVisitor.visitMaxs(1, 2);
        suspendVisitor.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void addVoidMethod(ClassWriter writer, String name, String descriptor,
            Set<Integer> jetbrainsNotNullParameters) {
        var visitor = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, descriptor, null, null);
        for (int position : jetbrainsNotNullParameters) {
            visitor.visitParameterAnnotation(position, JETBRAINS_NOT_NULL_DESCRIPTOR, false).visitEnd();
        }
        visitor.visitCode();
        visitor.visitInsn(Opcodes.RETURN);
        visitor.visitMaxs(0, Type.getArgumentTypes(descriptor).length);
        visitor.visitEnd();
    }

    private record ParameterAnnotation(String descriptor, boolean visible) {
    }
}
