module io.quarkus.resteasy.reactive.server.jackson {
    // Public API packages
    exports org.jboss.resteasy.reactive.server.jackson;

    requires transitive io.quarkus.resteasy.reactive.server;
    requires transitive tools.jackson.databind;
    requires transitive tools.jackson.core;

    requires com.fasterxml.jackson.annotation;
    requires jakarta.cdi;
    requires jakarta.inject;
    requires jakarta.ws.rs;
    requires org.jboss.logging;
}
