package io.quarkus.http3.runtime;

import java.time.Duration;

import org.jboss.logging.Logger;

import io.smallrye.config.Config;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.RoutingContext;

/**
 * This handler advertises the availability of HTTP/3 when HTTP/1 or HTTP/2 is used.
 * HTTP/1 uses a response header. HTTP/2 uses a custom frame.
 */
public class Http3AltSvcHandler implements Handler<RoutingContext> {

    private static final Logger LOG = Logger.getLogger(Http3AltSvcHandler.class);

    private final long maxAgeSeconds;

    public Http3AltSvcHandler() {
        this.maxAgeSeconds = Config.get()
                .getOptionalValue("quarkus.http3.alt-svc-max-age", Duration.class).map(Duration::getSeconds).orElse(86400L);
    }

    @Override
    public void handle(RoutingContext rc) {
        if (rc.request().isSSL() && rc.request().version() != HttpVersion.HTTP_3) {
            // For HTTP/1, the advertisement is a response header, so the head must not have been written yet.
            // For HTTP/2, writeAltSvc defers the ALTSVC frame until the head is written, so no guard is needed.
            if (rc.request().version() == HttpVersion.HTTP_2 || !rc.response().headWritten()) {
                int port = rc.request().localAddress().port();
                String advertisement = "h3=\":" + port + "\"; ma=" + maxAgeSeconds;
                try {
                    rc.response().writeAltSvc(advertisement)
                            .onFailure(t -> LOG.debug("Failed to write Alt-Svc advertisement", t));
                } catch (Exception e) {
                    LOG.debugf(e, "Failed to write Alt-Svc advertisement");
                }
            } else {
                LOG.debug("Failed to write Alt-Svc advertisement, head already written");
            }
        }
        rc.next();
    }
}
