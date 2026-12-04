module io.quarkus.resteasy.reactive.common.processor {
    // Public API packages
    exports org.jboss.resteasy.reactive.common.processor;

    // Implementation packages exported for downstream processor modules (e.g. server/client processors)
    exports org.jboss.resteasy.reactive.common.processor.scanning;
    exports org.jboss.resteasy.reactive.common.processor.transformation;

    requires transitive io.quarkus.resteasy.reactive.common;
    requires transitive org.jboss.jandex;
    requires transitive io.quarkus.gizmo;

    requires io.smallrye.common.annotation;
    requires io.smallrye.mutiny;
    requires jakarta.annotation;
    requires jakarta.cdi;
    requires jakarta.ws.rs;
    requires org.jboss.logging;
    requires org.objectweb.asm;
    requires org.reactivestreams;
}
