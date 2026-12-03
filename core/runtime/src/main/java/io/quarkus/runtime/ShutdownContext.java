package io.quarkus.runtime;

import java.io.Closeable;
import java.io.IOException;

import org.jboss.logging.Logger;

/**
 * A context that can be passed into runtime recorders that allows for shutdown tasks to be added.
 *
 * Tasks are executed in the reverse order that they are added.
 *
 * @deprecated Use the {@code ServiceRegistrar} service model and register stop handlers via {@code ctx.onStop(Runnable)}
 *             instead.
 */
@Deprecated(since = "4.0")
public interface ShutdownContext {

    void addShutdownTask(Runnable runnable);

    /**
     * Register a shutdown task. Equivalent to {@link #addShutdownTask(Runnable)}.
     * <p>
     * Despite the name, this method never guaranteed that the task would run "last", and no such guarantee is
     * feasible: only one task can truly be last, and which one that is falls out of the service dependency
     * graph. A task registered here is really expressing an ordering constraint against some <em>particular</em>
     * service — "run once it is safe to do so" — which the caller should declare instead, by registering a
     * service whose stop handler performs the task and which is ordered against whatever the task must outlive.
     *
     * @param runnable the shutdown task (must not be {@code null})
     * @deprecated Use service dependency edges to control shutdown ordering instead.
     */
    @Deprecated(forRemoval = true)
    default void addLastShutdownTask(Runnable runnable) {
        addShutdownTask(runnable);
    }

    class CloseRunnable implements Runnable {

        static final Logger log = Logger.getLogger(ShutdownContext.class);

        private final Closeable closeable;

        public CloseRunnable(Closeable closeable) {
            this.closeable = closeable;
        }

        @Override
        public void run() {
            try {
                if (closeable != null) {
                    closeable.close();
                }
            } catch (IOException e) {
                log.error("Failed to close " + closeable, e);
            }
        }

        public String getShutdownInfo() {
            return closeable.getClass().getName();
        }
    }
}
