package io.quarkus.hibernate.validator.deployment.kotlin;

import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;

import io.quarkus.deployment.util.AsmUtil;

/**
 * Annotate Kotlin REST parameters with {@link jakarta.validation.constraints.NotNull}.
 *
 * @see <a href="https://asm.ow2.io/documentation.html">ASM Documentation</a>
 */
public final class NotNullParameterConstraintClassVisitor extends ClassVisitor {
    public static final String JAKARTA_NOT_NULL_DESCRIPTOR = "Ljakarta/validation/constraints/NotNull;";

    private final Map<String, Set<Integer>> parameterPositionsByMethod;

    public NotNullParameterConstraintClassVisitor(ClassVisitor classVisitor,
            Map<String, Set<Integer>> parameterPositionsByMethod) {
        super(AsmUtil.ASM_API_VERSION, classVisitor);
        this.parameterPositionsByMethod = parameterPositionsByMethod;
    }

    /**
     * Identifies a method in a class, distinct from overloads.
     * e.g., {@code methodName(Ljava/lang/String;Ljava/lang/String;)V}
     */
    public static String methodKey(String name, String descriptor) {
        return name + descriptor;
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
        var methodVisitor = super.visitMethod(access, name, descriptor, signature, exceptions);
        Set<Integer> positions = parameterPositionsByMethod.get(methodKey(name, descriptor));
        if (positions == null) {
            // No parameter to annotate.
            return methodVisitor;
        }

        return new MethodVisitor(AsmUtil.ASM_API_VERSION, methodVisitor) {
            @Override
            public void visitEnd() {
                for (int position : positions) {
                    // Add an annotation to the specified parameters.
                    var annotationVisitor = super.visitParameterAnnotation(position, JAKARTA_NOT_NULL_DESCRIPTOR, true);
                    if (annotationVisitor != null) {
                        annotationVisitor.visitEnd();
                    }
                }
                super.visitEnd();
            }
        };
    }
}
