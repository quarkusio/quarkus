package io.quarkus.hibernate.reactive.panache.common;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a constructor to be used for panache projections.
 * <p>
 * When a projection class declares several constructors, this annotation selects the one whose parameters will be used
 * to build the {@code SELECT} clause of the projection. It takes precedence over parameters annotated with
 * {@link ProjectedFieldName} and over the automatic selection of the constructor with the fewest parameters.
 * </p>
 * <p>
 * At most one constructor of a class can be annotated: if several constructors are annotated, the projection fails
 * with a {@code PanacheQueryException}.
 * </p>
 */
@Documented
@Target({ ElementType.CONSTRUCTOR })
@Retention(RetentionPolicy.RUNTIME)
public @interface ProjectedConstructor {
}