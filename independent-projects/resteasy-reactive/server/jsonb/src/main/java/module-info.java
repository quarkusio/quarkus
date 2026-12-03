module io.quarkus.resteasy.reactive.server.jsonb {
    // Public API packages
    exports org.jboss.resteasy.reactive.server.jsonb;

    requires transitive io.quarkus.resteasy.reactive.server;
    requires transitive jakarta.json.bind;

    requires jakarta.cdi;
    requires jakarta.inject;
    requires jakarta.ws.rs;
    requires org.eclipse.yasson;
    requires org.jboss.logging;
}
