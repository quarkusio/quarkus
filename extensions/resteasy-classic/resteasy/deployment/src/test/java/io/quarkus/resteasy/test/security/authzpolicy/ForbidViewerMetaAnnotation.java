package io.quarkus.resteasy.test.security.authzpolicy;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import io.quarkus.vertx.http.security.AuthorizationPolicy;

@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.TYPE, ElementType.METHOD })
@AuthorizationPolicy(name = "forbid-all-but-viewer")
public @interface ForbidViewerMetaAnnotation {
}
