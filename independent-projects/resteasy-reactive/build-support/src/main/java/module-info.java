module io.quarkus.resteasy.reactive.build.support {
    exports org.jboss.resteasy.reactive.build.support;

    requires io.quarkus.resteasy.reactive.common.types;
    requires static jakarta.ws.rs;
    requires static net.bytebuddy;
}
