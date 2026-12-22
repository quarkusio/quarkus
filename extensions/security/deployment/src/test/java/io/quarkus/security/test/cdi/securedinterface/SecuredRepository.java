package io.quarkus.security.test.cdi.securedinterface;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the interfaces whose security annotations apply to their implementations.
 * <p>
 * It is not in the package of the tests on purpose: the parent interfaces that are in the package of this annotation
 * are ignored, as they are expected to be the ones of the library providing the annotation.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface SecuredRepository {
}
