package io.quarkus.spiffe.client.runtime.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jboss.logging.Logger;

import io.quarkus.spiffe.client.SpiffeAuthorizationException;
import io.quarkus.spiffe.client.SpiffeConnectionException;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;

final class CachedSvid<T> {

    private static final Logger LOG = Logger.getLogger(CachedSvid.class);

    // the name of the SVID type in the messages, for example X.509-SVID
    private final String name;
    private final Vertx vertx;
    private final Duration reloadInterval;
    private final Duration requestTimeout;
    private final Supplier<Uni<T>> fetch;
    private final Function<T, Instant> expiry;
    private final AtomicBoolean reloadStarted = new AtomicBoolean();
    private final AtomicBoolean reloading = new AtomicBoolean();
    private volatile Kept<T> kept;
    private volatile long reloadTimer = -1;
    private volatile boolean closed;

    CachedSvid(String name, Vertx vertx, Duration reloadInterval, Duration requestTimeout, Supplier<Uni<T>> fetch,
            Function<T, Instant> expiry) {
        this.name = name;
        this.vertx = vertx;
        this.reloadInterval = reloadInterval;
        this.requestTimeout = requestTimeout;
        this.fetch = fetch;
        this.expiry = expiry;
    }

    Uni<T> get() {
        // deferred, so that every subscription looks for the SVID at its own time
        return Uni.createFrom().deferred(() -> {
            Kept<T> current = kept;
            if (current != null && Instant.now().isBefore(current.expiry())) {
                return Uni.createFrom().item(current.svid());
            }
            return load();
        });
    }

    void close() {
        closed = true;
        vertx.cancelTimer(reloadTimer);
        kept = null;
    }

    // a single request to the Workload API, the SVID that it brings is kept
    private Uni<T> load() {
        return fetch.get()
                // The Workload API can accept a request and never answer it. Without a deadline, such a request never
                // ends and keeps its stream of the connection.
                .ifNoItem().after(requestTimeout).failWith(() -> new SpiffeConnectionException(
                        "The SPIFFE Workload API did not answer the " + name + " request within " + requestTimeout))
                .onItem().invoke(this::keep);
    }

    private void keep(T svid) {
        if (closed) {
            return;
        }
        kept = new Kept<>(svid, expiry.apply(svid));
        // The reload starts with the first SVID, so a client that is never asked for the SVID never requests it.
        if (reloadStarted.compareAndSet(false, true)) {
            // Vert.x binds a periodic timer to the event loop context of the caller, not to the duplicated context of
            // the request that brought the first SVID, and runs every reload on a new duplicated context.
            reloadTimer = vertx.setPeriodic(reloadInterval.toMillis(), this::reload);
        }
        if (closed) {
            // closed meanwhile, a closed cache keeps nothing and does not reload
            kept = null;
            vertx.cancelTimer(reloadTimer);
        }
    }

    private void reload(Long timer) {
        // Skip a tick while the previous reload is still running, so that a slow Workload API does not get a new request
        // every interval. The request timeout ends every reload.
        if (closed || !reloading.compareAndSet(false, true)) {
            return;
        }
        try {
            load().subscribe().with(this::reloaded, this::reloadFailed);
        } catch (RuntimeException e) {
            // a failure that is thrown instead of reported must not stop the reloads for good
            reloadFailed(e);
        }
    }

    private void reloaded(T svid) {
        reloading.set(false);
        LOG.debugf("Reloaded the %s from the SPIFFE Workload API", name);
    }

    private void reloadFailed(Throwable failure) {
        reloading.set(false);
        if (closed) {
            return;
        }
        if (failure instanceof SpiffeAuthorizationException) {
            // The SPIFFE Workload API specification asks a client to cease using an SVID that the Workload API no longer
            // issues to it, for example in section 5.2.1 for X.509-SVIDs.
            kept = null;
            LOG.warnf("The SPIFFE Workload API denied the %s to this workload, the client holds none until a later"
                    + " request gets one: %s", name, failure.getMessage());
        } else {
            // the kept SVID stays until it expires, a caller that finds it expired requests a new one
            LOG.warnf(failure, "Failed to reload the %s from the SPIFFE Workload API, the next attempt is in %s", name,
                    reloadInterval);
        }
    }

    private record Kept<T>(T svid, Instant expiry) {
    }
}
