package io.quarkus.security.spi;

import java.util.Objects;

import org.jboss.jandex.DotName;

import io.quarkus.builder.item.MultiBuildItem;
import io.quarkus.security.spi.SecurityTransformer.AuthorizationType;

/**
 * Allows integrating extensions to signal they provide their own security annotation.
 * Standard security annotations cannot be combined and when two different annotations are applied,
 * one on the class level and second on the method level, the method level must win.
 * Without this build item, the Quarkus Security extension won't know about your security annotation integration.
 * Please beware that integrating extension-specific security annotation is responsibility of that extension.
 * This build item is intended for very specialized Quarkus core use cases, like integration of the authorization
 * policy in the Vert.x HTTP extension.
 */
public final class AdditionalSecurityAnnotationBuildItem extends MultiBuildItem {

    private final DotName securityAnnotationName;
    private final AuthorizationType authorizationType;
    private final boolean metaAnnotationSupported;

    @Deprecated(since = "4.1", forRemoval = true)
    public AdditionalSecurityAnnotationBuildItem(DotName securityAnnotationName) {
        this(securityAnnotationName, AuthorizationType.AUTHORIZATION_POLICY);
    }

    @Deprecated(since = "4.1", forRemoval = true)
    public AdditionalSecurityAnnotationBuildItem(DotName securityAnnotationName, AuthorizationType authorizationType) {
        this(securityAnnotationName, authorizationType, false);
    }

    /**
     * Registers additional security annotation. Currently, such a security annotation must not be repeatable.
     *
     * @param securityAnnotationName security annotation name
     * @param authorizationType authorization type
     * @param metaAnnotationSupported whether the security annotation can be used as a meta annotation;
     */
    public AdditionalSecurityAnnotationBuildItem(DotName securityAnnotationName, AuthorizationType authorizationType,
            boolean metaAnnotationSupported) {
        this.securityAnnotationName = Objects.requireNonNull(securityAnnotationName);
        this.authorizationType = Objects.requireNonNull(authorizationType);
        this.metaAnnotationSupported = metaAnnotationSupported;
    }

    public DotName getSecurityAnnotationName() {
        return securityAnnotationName;
    }

    public AuthorizationType getAuthorizationType() {
        return authorizationType;
    }

    public boolean isMetaAnnotationSupported() {
        return metaAnnotationSupported;
    }
}
