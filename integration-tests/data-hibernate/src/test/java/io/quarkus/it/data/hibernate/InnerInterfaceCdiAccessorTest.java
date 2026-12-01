package io.quarkus.it.data.hibernate;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

/**
 * Regression test for the historical hibernate/hibernate-orm#13090
 * (HHH-20707) shape.
 * <p>
 * Guards call-site qualification in {@code QuarkusDataHibernateExtension}: the
 * generated CDI accessor must reference the nested interface by its qualified
 * name. A regression from {@code getQualifiedName()} to {@code getSimpleName()}
 * at that call site produces an unusable nested type reference and fails
 * metamodel compilation.
 * <p>
 * The primary assertion is implicit: if the annotation processor emits the
 * inner interface type without a proper import, the generated
 * {@code EntityWithBareInnerInterface_} will not compile and this test class
 * will never load.
 */
@QuarkusTest
public class InnerInterfaceCdiAccessorTest {

    @Test
    void generatedMetamodelHasCdiAccessorForBareInnerInterface() throws Exception {
        Class<?> metamodel = EntityWithBareInnerInterface_.class;
        Method accessor = metamodel.getDeclaredMethod("queries");

        assertThat(Modifier.isStatic(accessor.getModifiers()))
                .as("CDI accessor method 'queries()' should be static")
                .isTrue();
        assertThat(accessor.getReturnType())
                .as("CDI accessor should return the inner interface type")
                .isEqualTo(EntityWithBareInnerInterface.Queries.class);
    }
}
