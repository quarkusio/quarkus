package io.quarkus.hibernate.orm.deployment.discoverable;

import static java.lang.annotation.ElementType.PACKAGE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import jakarta.persistence.spi.Discoverable;

/**
 * A user-defined discoverable annotation for packages.
 */
@Discoverable
@Retention(RUNTIME)
@Target(PACKAGE)
public @interface CustomDiscoverablePackageAnnotation {
}
