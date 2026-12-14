package io.quarkus.hibernate.reactive.panache.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Define a field's path or HQL expression for the SELECT statement when using a projection DTO.
 * <p>
 * It supports:
 * <ul>
 * <li>Simple field names</li>
 * <li>Dot notation for fields in referenced entities (e.g., {@code "owner.name"})</li>
 * <li>Any valid HQL expression, including aggregate functions (e.g., {@code "SUM(amount)"}, {@code "COUNT(id)"})</li>
 * </ul>
 * </p>
 * <p>
 * This annotation can be placed on a constructor parameter, or on a field with the same name as a constructor parameter.
 * When a projection class has several constructors and none is annotated with {@link ProjectedConstructor}, the constructor
 * with parameters annotated with this annotation is selected; at most one constructor can have such parameters,
 * otherwise the projection fails with a {@code PanacheQueryException}.
 * </p>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.PARAMETER, ElementType.FIELD })
public @interface ProjectedFieldName {
    String value();
}
