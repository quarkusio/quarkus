package io.quarkus.vertx.http;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

import io.quarkus.vertx.http.runtime.RouteConstants;
import io.vertx.ext.web.Router;

@Singleton
public class EncodedSlashRoute {

    void register(@Observes Router router) {
        // ordered after the static resources route, like the REST endpoints
        router.get("/route/:param")
                .order(RouteConstants.ROUTE_ORDER_AFTER_DEFAULT)
                .handler(rc -> rc.response().end(rc.pathParam("param")));
    }

}
