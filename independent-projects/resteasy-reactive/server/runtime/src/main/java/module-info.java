module io.quarkus.resteasy.reactive.server {
    // Public API packages
    exports org.jboss.resteasy.reactive.server;
    exports org.jboss.resteasy.reactive.server.exceptionmappers;
    exports org.jboss.resteasy.reactive.server.filters;
    exports org.jboss.resteasy.reactive.server.jaxrs;
    exports org.jboss.resteasy.reactive.server.mapping;
    exports org.jboss.resteasy.reactive.server.model;
    exports org.jboss.resteasy.reactive.server.multipart;
    exports org.jboss.resteasy.reactive.server.providers.serialisers;
    exports org.jboss.resteasy.reactive.server.providers.serialisers.json;
    exports org.jboss.resteasy.reactive.server.providers.serialisers.jsonp;
    exports org.jboss.resteasy.reactive.server.spi;

    // Implementation packages exported for server runtime integration, generated endpoint bytecode, and server extensions
    exports org.jboss.resteasy.reactive.server.core;
    exports org.jboss.resteasy.reactive.server.core.multipart;
    exports org.jboss.resteasy.reactive.server.core.parameters;
    exports org.jboss.resteasy.reactive.server.core.parameters.converters;
    exports org.jboss.resteasy.reactive.server.core.reflection;
    exports org.jboss.resteasy.reactive.server.core.request;
    exports org.jboss.resteasy.reactive.server.core.serialization;
    exports org.jboss.resteasy.reactive.server.core.startup;
    exports org.jboss.resteasy.reactive.server.handlers;
    exports org.jboss.resteasy.reactive.server.injection;
    exports org.jboss.resteasy.reactive.server.util;

    requires transitive io.quarkus.resteasy.reactive.common;
    requires transitive jakarta.ws.rs;

    requires io.smallrye.common.annotation;
    requires io.smallrye.mutiny;
    requires io.smallrye.mutiny.zero.flow.adapters;
    requires jakarta.annotation;
    requires jakarta.cdi;
    requires org.jboss.logging;
    requires org.reactivestreams;

    provides org.jboss.resteasy.reactive.common.core.ResponseBuilderFactory with
        org.jboss.resteasy.reactive.server.core.ServerResponseBuilderFactory;
}
