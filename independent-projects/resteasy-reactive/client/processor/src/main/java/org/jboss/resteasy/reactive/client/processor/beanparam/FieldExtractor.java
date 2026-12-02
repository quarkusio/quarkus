package org.jboss.resteasy.reactive.client.processor.beanparam;

import java.lang.reflect.Modifier;
import java.util.Optional;

import org.jboss.jandex.FieldInfo;

import io.quarkus.gizmo.BytecodeCreator;
import io.quarkus.gizmo.FieldDescriptor;
import io.quarkus.gizmo.MethodDescriptor;
import io.quarkus.gizmo.ResultHandle;

/**
 * Reads a field of a bean param class without using reflection: a public field is read directly, any other field is
 * read through a public accessor that has to be added to the class that declares the field.
 *
 * @see #accessorName(FieldInfo)
 */
public class FieldExtractor extends ValueExtractor {

    private static final String ACCESSOR_PREFIX = "__quarkus_rest_client_get_";

    private final FieldInfo field;

    public FieldExtractor(FieldInfo field) {
        this.field = field;
    }

    /**
     * @return the name of the no-args method, returning the type of the field, that a non-public field is read through
     */
    public static String accessorName(FieldInfo field) {
        return ACCESSOR_PREFIX + field.name();
    }

    @Override
    ResultHandle extract(BytecodeCreator bytecodeCreator, ResultHandle containingObject) {
        FieldDescriptor descriptor = FieldDescriptor.of(field);
        if (Modifier.isPublic(field.flags())) {
            return bytecodeCreator.readInstanceField(descriptor, containingObject);
        }
        return bytecodeCreator.invokeVirtualMethod(
                MethodDescriptor.ofMethod(descriptor.getDeclaringClass(), accessorName(field), descriptor.getType()),
                containingObject);
    }

    @Override
    Optional<FieldInfo> fieldNeedingAccessor() {
        return Modifier.isPublic(field.flags()) ? Optional.empty() : Optional.of(field);
    }
}
