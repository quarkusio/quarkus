package io.quarkus.csrf.reactive.deployment;

import java.util.List;
import java.util.Map;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.MethodInfo;
import org.jboss.resteasy.reactive.common.processor.EndpointIndexer;
import org.jboss.resteasy.reactive.common.processor.transformation.AnnotationStore;
import org.jboss.resteasy.reactive.server.model.HandlerChainCustomizer;
import org.jboss.resteasy.reactive.server.processor.scanning.MethodScanner;

import io.quarkus.csrf.reactive.CsrfExempt;
import io.quarkus.csrf.reactive.runtime.CsrfExemptCustomizer;

class CsrfExemptMethodScanner implements MethodScanner {

    private static final DotName CSRF_EXEMPT = DotName.createSimple(CsrfExempt.class);

    @Override
    public List<HandlerChainCustomizer> scan(MethodInfo method, ClassInfo actualEndpointClass,
            Map<String, Object> methodContext) {
        AnnotationStore annotationStore = (AnnotationStore) methodContext.get(EndpointIndexer.METHOD_CONTEXT_ANNOTATION_STORE);
        AnnotationInstance csrfExempt = findCsrfExempt(method, actualEndpointClass, annotationStore);
        if (csrfExempt == null) {
            return List.of();
        }
        AnnotationValue verifyOrigin = csrfExempt.value("verifyOrigin");
        return List.of(new CsrfExemptCustomizer(verifyOrigin == null || verifyOrigin.asBoolean()));
    }

    /**
     * Method annotations take precedence over class annotations, and the endpoint class takes precedence over its interface.
     */
    private static AnnotationInstance findCsrfExempt(MethodInfo method, ClassInfo actualEndpointClass,
            AnnotationStore annotationStore) {
        ClassInfo declaringClass = method.declaringClass();
        AnnotationInstance csrfExempt = null;
        if (declaringClass.isInterface()) {
            MethodInfo implementation = actualEndpointClass.method(method.name(), method.parameterTypes());
            if (implementation != null) {
                csrfExempt = annotationStore.getAnnotation(implementation, CSRF_EXEMPT);
            }
        }
        if (csrfExempt == null) {
            csrfExempt = annotationStore.getAnnotation(method, CSRF_EXEMPT);
        }
        if (csrfExempt == null) {
            csrfExempt = annotationStore.getAnnotation(actualEndpointClass, CSRF_EXEMPT);
        }
        if (csrfExempt == null && declaringClass.isInterface()) {
            csrfExempt = annotationStore.getAnnotation(declaringClass, CSRF_EXEMPT);
        }
        return csrfExempt;
    }
}
