module io.quarkus.resteasy.reactive.server.processor {
    // Public API packages
    exports org.jboss.resteasy.reactive.server.processor;

    // Implementation packages exported for downstream server extension processors
    exports org.jboss.resteasy.reactive.server.processor.generation;
    exports org.jboss.resteasy.reactive.server.processor.generation.converters;
    exports org.jboss.resteasy.reactive.server.processor.generation.exceptionmappers;
    exports org.jboss.resteasy.reactive.server.processor.generation.filters;
    exports org.jboss.resteasy.reactive.server.processor.generation.injection;
    exports org.jboss.resteasy.reactive.server.processor.generation.multipart;
    exports org.jboss.resteasy.reactive.server.processor.reflection;
    exports org.jboss.resteasy.reactive.server.processor.scanning;
    exports org.jboss.resteasy.reactive.server.processor.util;

    requires transitive io.quarkus.resteasy.reactive.server;
    requires transitive io.quarkus.resteasy.reactive.common.processor;
    requires transitive io.quarkus.gizmo;
    requires transitive org.jboss.jandex;

    requires io.smallrye.mutiny;
    requires jakarta.annotation;
    requires jakarta.cdi;
    requires jakarta.ws.rs;
    requires org.jboss.logging;
    requires org.objectweb.asm;
}
