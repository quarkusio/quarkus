package io.quarkus.micrometer.deployment;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.quarkus.gizmo.Gizmo;

/**
 * Removes all references to LatencyUtils from Micrometer's {@code AbstractTimer} when LatencyUtils is not on the classpath.
 * <p>
 * Since Micrometer 1.17, LatencyUtils is an optional dependency: {@code AbstractTimer} stores the LatencyUtils objects in
 * fields typed as {@code Object} and checks for the presence of LatencyUtils with {@code Class.forName()} before using it.
 * When LatencyUtils is absent, the code using it is never executed, but it is still present in the bytecode, which breaks
 * native image builds as we use {@code --link-at-build-time}.
 * <p>
 * This visitor neutralizes each instruction referencing a LatencyUtils type while keeping the stack consistent:
 * <ul>
 * <li>{@code CHECKCAST} is removed (the value is typed {@code Object} anyway),</li>
 * <li>{@code INSTANCEOF} is replaced by {@code false},</li>
 * <li>{@code NEW} is replaced by {@code null},</li>
 * <li>method calls and {@code invokedynamic} pop their arguments (and receiver) and push the default value of their return
 * type.</li>
 * </ul>
 * The {@code Class.forName()} check is kept untouched so the behavior is exactly the one of Micrometer without LatencyUtils:
 * pause detection is disabled, and a warning is logged if a {@code ClockDriftPauseDetector} is configured.
 * <p>
 * Any other kind of reference to LatencyUtils, or the absence of any reference to LatencyUtils, makes the transformation
 * fail so that we detect changes in Micrometer early.
 */
class LatencyUtilsStrippingClassVisitor extends ClassVisitor {

    static final String ABSTRACT_TIMER = "io.micrometer.core.instrument.AbstractTimer";
    static final String LATENCY_UTILS_CLASS = "org.LatencyUtils.IntervalEstimator";

    private static final String LATENCY_UTILS_PACKAGE = "org/LatencyUtils/";

    private final String className;
    private boolean transformed;

    LatencyUtilsStrippingClassVisitor(String className, ClassVisitor classVisitor) {
        super(Gizmo.ASM_API_VERSION, classVisitor);
        this.className = className;
    }

    @Override
    public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
        if (isLatencyUtilsReference(descriptor) || isLatencyUtilsReference(signature)) {
            throw unsupported("<field>", name + " " + descriptor);
        }
        return super.visitField(access, name, descriptor, signature, value);
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
        if (isLatencyUtilsReference(descriptor) || isLatencyUtilsReference(signature)) {
            throw unsupported(name, "method signature " + descriptor);
        }
        return new LatencyUtilsStrippingMethodVisitor(name,
                super.visitMethod(access, name, descriptor, signature, exceptions));
    }

    private class LatencyUtilsStrippingMethodVisitor extends MethodVisitor {

        private final String methodName;

        LatencyUtilsStrippingMethodVisitor(String methodName, MethodVisitor methodVisitor) {
            super(Gizmo.ASM_API_VERSION, methodVisitor);
            this.methodName = methodName;
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            if (!isLatencyUtilsType(type)) {
                super.visitTypeInsn(opcode, type);
                return;
            }
            transformed = true;
            switch (opcode) {
                case Opcodes.CHECKCAST:
                    // the value is kept as is, it is an Object anyway
                    break;
                case Opcodes.INSTANCEOF:
                    super.visitInsn(Opcodes.POP);
                    super.visitInsn(Opcodes.ICONST_0);
                    break;
                case Opcodes.NEW:
                    // the constructor call will be neutralized too
                    super.visitInsn(Opcodes.ACONST_NULL);
                    break;
                default:
                    throw unsupported(methodName, "type instruction " + opcode + " on " + type);
            }
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
            if (isLatencyUtilsType(owner)) {
                transformed = true;
                popArguments(descriptor);
                if (opcode != Opcodes.INVOKESTATIC) {
                    // the receiver, which is null for constructors as we replaced the NEW instruction
                    super.visitInsn(Opcodes.POP);
                }
                pushDefaultValue(Type.getReturnType(descriptor));
                return;
            }
            if (isLatencyUtilsReference(descriptor)) {
                throw unsupported(methodName, "call to " + owner + "#" + name + descriptor);
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrapMethodHandle,
                Object... bootstrapMethodArguments) {
            if (isLatencyUtilsReference(descriptor) || isLatencyUtilsReference(bootstrapMethodArguments)) {
                transformed = true;
                popArguments(descriptor);
                pushDefaultValue(Type.getReturnType(descriptor));
                return;
            }
            super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
            if (isLatencyUtilsType(owner) || isLatencyUtilsReference(descriptor)) {
                throw unsupported(methodName, "field access " + owner + "#" + name + " " + descriptor);
            }
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitLdcInsn(Object value) {
            // String constants are fine: this is how Micrometer checks for the presence of LatencyUtils
            if (!(value instanceof String) && isLatencyUtilsReference(value)) {
                throw unsupported(methodName, "constant " + value);
            }
            super.visitLdcInsn(value);
        }

        @Override
        public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
            if (isLatencyUtilsReference(descriptor)) {
                throw unsupported(methodName, "array creation " + descriptor);
            }
            super.visitMultiANewArrayInsn(descriptor, numDimensions);
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
            if (isLatencyUtilsType(type)) {
                throw unsupported(methodName, "exception handler for " + type);
            }
            super.visitTryCatchBlock(start, end, handler, type);
        }

        @Override
        public void visitLocalVariable(String name, String descriptor, String signature, Label start, Label end,
                int index) {
            if (isLatencyUtilsReference(descriptor) || isLatencyUtilsReference(signature)) {
                // debug information only, the local variable now holds an Object
                return;
            }
            super.visitLocalVariable(name, descriptor, signature, start, end, index);
        }

        @Override
        public void visitFrame(int type, int numLocal, Object[] local, int numStack, Object[] stack) {
            // frames are recomputed by the class writer and might reference LatencyUtils types
        }

        private void popArguments(String descriptor) {
            Type[] argumentTypes = Type.getArgumentTypes(descriptor);
            for (int i = argumentTypes.length - 1; i >= 0; i--) {
                super.visitInsn(argumentTypes[i].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
            }
        }

        private void pushDefaultValue(Type type) {
            switch (type.getSort()) {
                case Type.VOID:
                    break;
                case Type.BOOLEAN:
                case Type.CHAR:
                case Type.BYTE:
                case Type.SHORT:
                case Type.INT:
                    super.visitInsn(Opcodes.ICONST_0);
                    break;
                case Type.LONG:
                    super.visitInsn(Opcodes.LCONST_0);
                    break;
                case Type.FLOAT:
                    super.visitInsn(Opcodes.FCONST_0);
                    break;
                case Type.DOUBLE:
                    super.visitInsn(Opcodes.DCONST_0);
                    break;
                default:
                    super.visitInsn(Opcodes.ACONST_NULL);
                    break;
            }
        }
    }

    @Override
    public void visitEnd() {
        if (!transformed) {
            throw new IllegalStateException("No reference to LatencyUtils found in " + className.replace('/', '.')
                    + ": Micrometer has probably stopped using LatencyUtils and "
                    + LatencyUtilsStrippingClassVisitor.class.getName() + " and "
                    + MicrometerLatencyUtilsProcessor.class.getName() + " can be removed.");
        }
        super.visitEnd();
    }

    private IllegalStateException unsupported(String member, String reference) {
        return new IllegalStateException("Unable to remove the LatencyUtils references from " + className.replace('/', '.')
                + ": unsupported reference to LatencyUtils in " + member + ": " + reference
                + ". Micrometer has probably changed the way it uses LatencyUtils and "
                + LatencyUtilsStrippingClassVisitor.class.getName() + " needs to be updated.");
    }

    private static boolean isLatencyUtilsType(String internalName) {
        return internalName != null && internalName.startsWith(LATENCY_UTILS_PACKAGE);
    }

    private static boolean isLatencyUtilsReference(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Object[] values) {
            for (Object v : values) {
                if (isLatencyUtilsReference(v)) {
                    return true;
                }
            }
            return false;
        }
        if (value instanceof Handle handle) {
            return isLatencyUtilsType(handle.getOwner()) || isLatencyUtilsReference(handle.getDesc());
        }
        if (value instanceof Type type) {
            return isLatencyUtilsReference(type.getDescriptor());
        }
        if (value instanceof String string) {
            // descriptors and signatures use the internal form with a L prefix
            return string.contains("L" + LATENCY_UTILS_PACKAGE);
        }
        return false;
    }
}
