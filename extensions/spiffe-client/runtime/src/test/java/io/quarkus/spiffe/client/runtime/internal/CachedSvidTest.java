package io.quarkus.spiffe.client.runtime.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.awaitility.core.ConditionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.quarkus.spiffe.client.SpiffeAuthorizationException;
import io.quarkus.spiffe.client.SpiffeConnectionException;
import io.smallrye.common.vertx.ContextLocals;
import io.smallrye.common.vertx.VertxContext;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.subscription.UniEmitter;
import io.vertx.core.Context;
import io.vertx.core.Vertx;

class CachedSvidTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    // long enough that no reload happens during a test
    private static final Duration NO_RELOAD = Duration.ofMinutes(5);
    private static final Duration EVERY_100_MILLIS = Duration.ofMillis(100);
    // long enough that no request times out during a test
    private static final Duration PATIENT = Duration.ofMinutes(1);
    private static final Duration IMPATIENT = Duration.ofMillis(200);
    private static final String REQUEST_DATA = "request-data";

    private static Vertx vertx;

    private final List<CachedSvid<Svid>> caches = new ArrayList<>();

    @BeforeAll
    static void startVertx() {
        vertx = Vertx.vertx();
    }

    @AfterAll
    static void closeVertx() throws Exception {
        vertx.close().await(TIMEOUT);
    }

    @AfterEach
    void closeCaches() {
        caches.forEach(CachedSvid::close);
    }

    @Test
    void nothingIsRequestedBeforeTheFirstCall() {
        StubWorkloadApi api = new StubWorkloadApi();
        cache(api, EVERY_100_MILLIS, PATIENT);
        // several reload intervals pass
        eventually().during(Duration.ofMillis(500)).until(() -> api.requests.get() == 0);
    }

    @Test
    void firstCallRequestsTheSvidAndTheNextCallsGetItFromMemory() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, NO_RELOAD, PATIENT);
        assertThat(get(cache)).isSameAs(api.svid);
        assertThat(get(cache)).isSameAs(api.svid);
        assertThat(get(cache)).isSameAs(api.svid);
        assertThat(api.requests).hasValue(1);
    }

    @Test
    void failedRequestFailsTheCallAndTheNextCallRequestsAgain() {
        StubWorkloadApi api = new StubWorkloadApi();
        api.failuresLeft.set(1);
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, PATIENT);
        assertThatThrownBy(() -> get(cache)).hasCause(api.failure);
        // no SVID arrived, so there is nothing to reload
        eventually().during(Duration.ofMillis(500)).until(() -> api.requests.get() == 1);
        assertThat(get(cache)).isSameAs(api.svid);
    }

    @Test
    void expiredSvidIsRequestedAgain() {
        StubWorkloadApi api = new StubWorkloadApi();
        Svid shortLived = new Svid(Instant.now().plusMillis(500));
        api.svid = shortLived;
        CachedSvid<Svid> cache = cache(api, NO_RELOAD, PATIENT);
        assertThat(get(cache)).isSameAs(shortLived);
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(1)));
        eventually().until(() -> Instant.now().isAfter(shortLived.expiry()));
        assertThat(get(cache)).isSameAs(api.svid);
        assertThat(api.requests).hasValue(2);
    }

    @Test
    void uniLooksForTheSvidWhenItIsSubscribed() {
        StubWorkloadApi api = new StubWorkloadApi();
        Svid shortLived = new Svid(Instant.now().plusMillis(500));
        api.svid = shortLived;
        CachedSvid<Svid> cache = cache(api, NO_RELOAD, PATIENT);
        get(cache);
        // An application may keep the Uni and subscribe to it again and again. This Uni is created while the SVID is
        // kept, so a Uni that took the SVID at its creation would hand out the expired one forever.
        Uni<Svid> uni = cache.get();
        assertThat(uni.await().atMost(TIMEOUT)).isSameAs(shortLived);
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(1)));
        eventually().until(() -> Instant.now().isAfter(shortLived.expiry()));
        assertThat(uni.await().atMost(TIMEOUT)).isSameAs(api.svid);
    }

    @Test
    void svidIsReloadedEveryInterval() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, PATIENT);
        get(cache);
        // a timer that fired only once would bring the first of these two SVIDs, but not the second one
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(2)));
        eventually().until(() -> get(cache) == api.svid);
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(3)));
        eventually().until(() -> get(cache) == api.svid);
    }

    @Test
    void reloadDoesNotRunOnTheContextOfTheRequestThatBroughtTheFirstSvid() {
        // the context of each request to the Workload API, and the request data that the request saw
        List<Context> contexts = new CopyOnWriteArrayList<>();
        List<String> requestData = new CopyOnWriteArrayList<>();
        Svid svid = new Svid(Instant.now().plus(Duration.ofDays(1)));
        CachedSvid<Svid> cache = new CachedSvid<>("test SVID", vertx, EVERY_100_MILLIS, PATIENT, () -> {
            contexts.add(Vertx.currentContext());
            requestData.add(ContextLocals.get(REQUEST_DATA, "none"));
            return Uni.createFrom().item(svid);
        }, Svid::expiry);
        caches.add(cache);
        // Vert.x handles each HTTP request on a duplicated context of its own, and the request keeps its data there
        Context request = VertxContext.createNewDuplicatedContext(vertx.getOrCreateContext());
        CompletableFuture<Svid> first = new CompletableFuture<>();
        request.runOnContext(ignored -> {
            ContextLocals.put(REQUEST_DATA, "the request that brought the first SVID");
            cache.get().subscribe().with(first::complete, first::completeExceptionally);
        });
        assertThat(first).succeedsWithin(TIMEOUT).isSameAs(svid);
        // the first request and two reloads
        eventually().until(() -> contexts.size() >= 3);
        List<Context> seen = List.copyOf(contexts);
        assertThat(seen.get(0)).isSameAs(request);
        assertThat(seen.subList(1, 3)).allSatisfy(reload -> {
            assertThat(reload).isNotSameAs(request);
            assertThat(VertxContext.isDuplicatedContext(reload)).as("the reload runs on a duplicated context").isTrue();
        });
        assertThat(seen.get(1)).as("each reload has a context of its own").isNotSameAs(seen.get(2));
        assertThat(List.copyOf(requestData).subList(0, 3))
                .containsExactly("the request that brought the first SVID", "none", "none");
    }

    @Test
    void failedReloadKeepsTheSvidAndTheNextReloadReplacesIt() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, PATIENT);
        Svid first = get(cache);
        api.failuresLeft.set(Integer.MAX_VALUE);
        // the first request and at least three failed reloads
        eventually().until(() -> api.requests.get() >= 4);
        assertThat(get(cache)).isSameAs(first);
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(2)));
        api.failuresLeft.set(0);
        eventually().until(() -> get(cache) == api.svid);
    }

    @Test
    void deniedWorkloadLosesTheSvid() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, PATIENT);
        assertThat(get(cache)).isSameAs(api.svid);
        api.failure = new SpiffeAuthorizationException("PERMISSION_DENIED: no identity issued");
        api.failuresLeft.set(Integer.MAX_VALUE);
        // a reload dropped the SVID, so the call requests it and is denied as well
        eventually().untilAsserted(() -> assertThatThrownBy(() -> get(cache)).hasCause(api.failure));
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(2)));
        api.failuresLeft.set(0);
        assertThat(get(cache)).isSameAs(api.svid);
    }

    @Test
    void requestThatIsNeverAnsweredTimesOutAndIsCancelled() {
        StubWorkloadApi api = new StubWorkloadApi();
        api.holdsLeft.set(1);
        CachedSvid<Svid> cache = cache(api, NO_RELOAD, IMPATIENT);
        assertThatThrownBy(() -> get(cache))
                .hasCauseInstanceOf(SpiffeConnectionException.class)
                .hasRootCauseMessage("The SPIFFE Workload API did not answer the test SVID request within " + IMPATIENT);
        assertThat(api.cancelled).hasValue(1);
        assertThat(get(cache)).isSameAs(api.svid);
    }

    @Test
    void reloadThatIsNeverAnsweredDoesNotStopTheReload() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, IMPATIENT);
        Svid first = get(cache);
        api.holdsLeft.set(Integer.MAX_VALUE);
        // the reloads keep coming, and each one gives up its request
        eventually().until(() -> api.cancelled.get() >= 3);
        assertThat(get(cache)).isSameAs(first);
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(2)));
        api.holdsLeft.set(0);
        eventually().until(() -> get(cache) == api.svid);
        // no request is left without an answer
        eventually().until(api.pending::isEmpty);
    }

    @Test
    void reloadIsSkippedWhileThePreviousOneRuns() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, PATIENT);
        Svid first = get(cache);
        api.holdsLeft.set(Integer.MAX_VALUE);
        eventually().until(() -> api.pending.size() == 1);
        int requests = api.requests.get();
        // several reload intervals pass while the reload waits for its answer, and no other request is sent
        eventually().during(Duration.ofMillis(500)).until(() -> api.requests.get() == requests);
        assertThat(get(cache)).isSameAs(first);
        api.holdsLeft.set(0);
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(2)));
        api.release();
        // the reloads go on once the answer arrived
        eventually().until(() -> api.requests.get() > requests);
        assertThat(get(cache)).isSameAs(api.svid);
    }

    @Test
    void fetchThatThrowsFailsTheCall() {
        StubWorkloadApi api = new StubWorkloadApi();
        api.throwsLeft.set(1);
        CachedSvid<Svid> cache = cache(api, NO_RELOAD, PATIENT);
        assertThatThrownBy(() -> get(cache)).isInstanceOf(IllegalStateException.class);
        assertThat(get(cache)).isSameAs(api.svid);
    }

    @Test
    void fetchThatThrowsDoesNotStopTheReload() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, PATIENT);
        get(cache);
        // first the failures, so that no reload brings the new SVID before them
        api.throwsLeft.set(3);
        api.svid = new Svid(Instant.now().plus(Duration.ofDays(2)));
        eventually().until(() -> get(cache) == api.svid);
        // the first request, the three that threw and the one that brought the SVID
        assertThat(api.requests.get()).isGreaterThanOrEqualTo(5);
    }

    @Test
    void closeStopsTheReload() {
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = cache(api, EVERY_100_MILLIS, PATIENT);
        get(cache);
        eventually().until(() -> api.requests.get() >= 3);
        cache.close();
        int requests = api.requests.get();
        // several reload intervals pass, and only a reload that had already started when the cache was closed may come
        eventually().during(Duration.ofMillis(500)).until(() -> api.requests.get() <= requests + 1);
    }

    @Test
    void closeWhileTheFirstRequestRunsKeepsNothingAndStartsNoReload() {
        TimerTracker timers = new TimerTracker(vertx);
        StubWorkloadApi api = new StubWorkloadApi();
        api.holdsLeft.set(1);
        CachedSvid<Svid> cache = new CachedSvid<>("test SVID", timers.vertx(), EVERY_100_MILLIS, PATIENT, api::fetch,
                Svid::expiry);
        caches.add(cache);
        CompletableFuture<Svid> caller = cache.get().subscribeAsCompletionStage();
        eventually().until(() -> api.pending.size() == 1);
        cache.close();
        api.release();
        // the caller gets the answer to its request, but the closed cache neither keeps it nor reloads it
        assertThat(caller).succeedsWithin(TIMEOUT).isSameAs(api.svid);
        assertThat(timers.active()).isEmpty();
        eventually().during(Duration.ofMillis(500)).until(() -> api.requests.get() == 1);
        get(cache);
        assertThat(api.requests).hasValue(2);
    }

    @Test
    void closeCancelsTheReloadTimer() {
        // A reload that only does nothing after the close would keep its timer. In dev mode the Vert.x instance outlives
        // the application, so that timer would fire forever and hold on to the stopped application.
        TimerTracker timers = new TimerTracker(vertx);
        StubWorkloadApi api = new StubWorkloadApi();
        CachedSvid<Svid> cache = new CachedSvid<>("test SVID", timers.vertx(), EVERY_100_MILLIS, PATIENT, api::fetch,
                Svid::expiry);
        caches.add(cache);
        assertThat(timers.active()).isEmpty();
        get(cache);
        assertThat(timers.active()).hasSize(1);
        cache.close();
        assertThat(timers.active()).isEmpty();
    }

    private CachedSvid<Svid> cache(StubWorkloadApi api, Duration reloadInterval, Duration requestTimeout) {
        CachedSvid<Svid> cache = new CachedSvid<>("test SVID", vertx, reloadInterval, requestTimeout, api::fetch,
                Svid::expiry);
        caches.add(cache);
        return cache;
    }

    private static Svid get(CachedSvid<Svid> cache) {
        return cache.get().await().atMost(TIMEOUT);
    }

    private static ConditionFactory eventually() {
        return await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(20));
    }

    private record Svid(Instant expiry) {
    }

    // a Vert.x instance that knows which of its periodic timers are still scheduled
    private static final class TimerTracker {

        private final Set<Long> active = ConcurrentHashMap.newKeySet();
        private final Vertx vertx;

        TimerTracker(Vertx delegate) {
            this.vertx = (Vertx) Proxy.newProxyInstance(Vertx.class.getClassLoader(), new Class<?>[] { Vertx.class },
                    (proxy, method, args) -> {
                        Object result = method.invoke(delegate, args);
                        if (method.getName().equals("setPeriodic")) {
                            active.add((Long) result);
                        } else if (method.getName().equals("cancelTimer")) {
                            active.remove((Long) args[0]);
                        }
                        return result;
                    });
        }

        Vertx vertx() {
            return vertx;
        }

        Set<Long> active() {
            return Set.copyOf(active);
        }
    }

    // the fake Workload API: throws, holds the request, fails it, or answers with the current SVID, in this order
    private static final class StubWorkloadApi {

        final AtomicInteger requests = new AtomicInteger();
        final AtomicInteger cancelled = new AtomicInteger();
        final AtomicInteger throwsLeft = new AtomicInteger();
        final AtomicInteger holdsLeft = new AtomicInteger();
        final AtomicInteger failuresLeft = new AtomicInteger();
        final List<UniEmitter<? super Svid>> pending = new CopyOnWriteArrayList<>();
        volatile Svid svid = new Svid(Instant.now().plus(Duration.ofDays(1)));
        volatile Throwable failure = new SpiffeConnectionException("Failed to connect to SPIRE agent");

        Uni<Svid> fetch() {
            requests.incrementAndGet();
            if (takeOne(throwsLeft)) {
                throw new IllegalStateException("This fetch throws instead of returning a failed Uni");
            }
            return Uni.createFrom().emitter(emitter -> {
                if (takeOne(holdsLeft)) {
                    pending.add(emitter);
                    // a request that is still pending when it terminates was cancelled by the subscriber
                    emitter.onTermination(() -> {
                        if (pending.remove(emitter)) {
                            cancelled.incrementAndGet();
                        }
                    });
                } else if (takeOne(failuresLeft)) {
                    emitter.fail(failure);
                } else {
                    emitter.complete(svid);
                }
            });
        }

        void release() {
            for (UniEmitter<? super Svid> emitter : pending) {
                if (pending.remove(emitter)) {
                    emitter.complete(svid);
                }
            }
        }

        private static boolean takeOne(AtomicInteger left) {
            return left.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0;
        }
    }
}
