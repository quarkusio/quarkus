package io.quarkus.jaxrs.client.reactive.deployment;

import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_SYNTHETIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.IRETURN;

import java.util.Collection;
import java.util.function.BiFunction;

import org.jboss.jandex.FieldInfo;
import org.jboss.resteasy.reactive.client.processor.beanparam.FieldExtractor;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

import io.quarkus.gizmo.FieldDescriptor;
import io.quarkus.gizmo.Gizmo;

/**
 * Adds a public accessor for each of the given non-public fields of a bean param class.
 * <p>
 * The generated REST Client lives in the package of the client interface, so it cannot read such fields directly.
 * Calling the accessor avoids having to read them with reflection, which would also require looking up the class
 * from the context ClassLoader of whichever thread the client is called from.
 * <p>
 * For example, for the following field:
 *
 * <pre>
 * &#64;HeaderParam("X-Api-Key")
 * private String apiKey;
 * </pre>
 *
 * this adds the equivalent of:
 *
 * <pre>
 * public String __quarkus_rest_client_get_apiKey() {
 *     return apiKey;
 * }
 * </pre>
 */
class BeanParamFieldAccessorTransformer implements BiFunction<String, ClassVisitor, ClassVisitor> {

    private final Collection<FieldInfo> fields;

    BeanParamFieldAccessorTransformer(Collection<FieldInfo> fields) {
        this.fields = fields;
    }

    @Override
    public ClassVisitor apply(String className, ClassVisitor outputClassVisitor) {
        return new ClassVisitor(Gizmo.ASM_API_VERSION, outputClassVisitor) {
            @Override
            public void visitEnd() {
                for (FieldInfo field : fields) {
                    FieldDescriptor descriptor = FieldDescriptor.of(field);
                    MethodVisitor mv = super.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, FieldExtractor.accessorName(field),
                            "()" + descriptor.getType(), null, null);
                    mv.visitCode();
                    mv.visitVarInsn(ALOAD, 0);
                    mv.visitFieldInsn(GETFIELD, descriptor.getDeclaringClass(), field.name(), descriptor.getType());
                    mv.visitInsn(Type.getType(descriptor.getType()).getOpcode(IRETURN));
                    mv.visitMaxs(0, 0);
                    mv.visitEnd();
                }
                super.visitEnd();
            }
        };
    }
}
