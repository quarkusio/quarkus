package io.quarkus.context.test;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.RequestScoped;

@RequestScoped
public class RequestBean {

    public static volatile int DESTROY_INVOKED = 0;
    public static volatile CountDownLatch LATCH;
    // Only the instances explicitly tracked by a test are counted: request scoped beans of unrelated, earlier
    // requests are destroyed once their request ends, which can happen after their response was received,
    // and would otherwise be counted by whichever test calls initState() next.
    private static final Set<RequestBean> TRACKED = ConcurrentHashMap.newKeySet();

    public String callMe() {
        return "Hello " + System.identityHashCode(this);
    }

    /**
     * Marks this instance so that its destruction is counted in {@link #DESTROY_INVOKED}.
     */
    public void track() {
        TRACKED.add(this);
    }

    @PreDestroy
    public void destroy() {
        // bean is also used in tests where destruction is not checked
        if (TRACKED.remove(this)) {
            DESTROY_INVOKED++;
            LATCH.countDown();
        }
    }

    public static void initState() {
        TRACKED.clear();
        LATCH = new CountDownLatch(2);
        DESTROY_INVOKED = 0;
    }
}
