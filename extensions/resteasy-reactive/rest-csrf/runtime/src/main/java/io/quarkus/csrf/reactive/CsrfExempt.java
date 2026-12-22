package io.quarkus.csrf.reactive;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Exempts a resource method, or all the methods of a resource class, from the CSRF token verification when the request
 * can not be a forged browser request that relies on the user's cookies.
 * <p>
 * The exemption is conditional. The CSRF token is still required if the request has any cookie. By default, the request is
 * also rejected if its {@code Sec-Fetch-Site} or {@code Origin} header shows that it is a cross-origin browser request, see
 * {@link #verifyOrigin()}.
 * <p>
 * Only use this annotation on endpoints called by non-browser clients, such as an OAuth2 token endpoint or a webhook.
 * The endpoint must not authenticate its callers with cookies, HTTP Basic authentication credentials cached by the browser or
 * TLS client certificates, and it must not trust callers because of their network location.
 * <p>
 * An annotation on a resource method takes precedence over an annotation on a resource class. An annotation on a sub-resource
 * locator, or on its class, does not apply to the sub-resource, annotate the sub-resource instead.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.TYPE, ElementType.METHOD })
public @interface CsrfExempt {

    /**
     * Whether to reject cross-origin browser requests without cookies. Requests without the {@code Sec-Fetch-Site} and
     * {@code Origin} headers are assumed to be sent by clients that are not browsers and are accepted.
     * <p>
     * Disable this check only if browser applications from other origins must be able to call the endpoint. It still applies to
     * requests with HTTP Basic authentication credentials, because a browser that has cached them adds them to cross-origin
     * requests.
     */
    boolean verifyOrigin() default true;
}
