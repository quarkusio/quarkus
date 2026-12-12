package io.quarkus.runtime;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

import org.jboss.logging.Logger;
import org.jboss.threads.ContextHandler;
import org.jboss.threads.EnhancedQueueExecutor;
import org.jboss.threads.JBossExecutors;
import org.jboss.threads.JBossThreadFactory;

import io.quarkus.runtime.util.NoopShutdownScheduledExecutorService;
import io.smallrye.common.cpu.ProcessorInfo;

/**
 * Creates and manages the main executor service for blocking tasks.
 */
public class ExecutorRecorder {
    private static final Logger log = Logger.getLogger("io.quarkus.thread-pool");

    private static volatile Executor current;
    private static volatile EnhancedQueueExecutor underlying;
    private static volatile ThreadPoolConfig shutdownConfig;
    private static volatile LaunchMode shutdownLaunchMode;

    private ExecutorRecorder() {
    }

    /**
     * Create and configure the main executor service.
     * <p>
     * In production and test modes, the returned executor wraps the underlying
     * {@link EnhancedQueueExecutor} in a {@link NoopShutdownScheduledExecutorService}
     * to prevent application code from shutting it down prematurely.
     *
     * @param threadPoolConfig the thread pool configuration
     * @param launchMode the current launch mode
     * @param threadFactory the thread factory, or {@code null} for the default
     * @param contextHandler the context handler, or {@code null} for none
     * @return the configured executor service
     */
    public static ScheduledExecutorService setupRunTime(ThreadPoolConfig threadPoolConfig,
            LaunchMode launchMode, ThreadFactory threadFactory, ContextHandler<Object> contextHandler) {
        final EnhancedQueueExecutor eqe = createExecutor(threadPoolConfig, threadFactory, contextHandler);
        if (threadPoolConfig.prefill()) {
            eqe.prestartAllCoreThreads();
        }
        underlying = eqe;
        shutdownConfig = threadPoolConfig;
        shutdownLaunchMode = launchMode;
        ScheduledExecutorService managed = eqe;
        // In prod and test mode, wrap so that application code cannot shut down the executor prematurely
        // (see https://github.com/quarkusio/quarkus/issues/16833#issuecomment-1917042589
        //  and https://github.com/quarkusio/quarkus/issues/43228)
        if (launchMode != LaunchMode.DEVELOPMENT) {
            managed = new NoopShutdownScheduledExecutorService(eqe);
        }
        current = managed;
        return managed;
    }

    /**
     * Shut down the executor synchronously, using the configuration and launch mode that
     * {@link #setupRunTime} was called with.
     * <p>
     * Like {@link #shutdownExecutor(ThreadPoolConfig, LaunchMode)}, this does nothing if the
     * executor was never created: that check is on the executor itself, so it stays in one place.
     */
    public static void shutdownExecutor() {
        shutdownExecutor(shutdownConfig, shutdownLaunchMode);
    }

    /**
     * Shut down the executor synchronously.
     * <p>
     * In development mode, performs an immediate {@code shutdownNow()}.
     * In production and test modes, performs an orderly shutdown with
     * configurable timeout and interrupt behavior.
     *
     * @param threadPoolConfig the thread pool configuration (for timeout/interrupt settings)
     * @param launchMode the current launch mode
     */
    public static void shutdownExecutor(ThreadPoolConfig threadPoolConfig, LaunchMode launchMode) {
        final EnhancedQueueExecutor eqe = underlying;
        if (eqe == null) {
            return;
        }

        if (launchMode == LaunchMode.DEVELOPMENT) {
            for (Runnable i : eqe.shutdownNow()) {
                Thread thread = new Thread(i, "Shutdown task thread");
                thread.setDaemon(true);
                thread.start();
            }
        } else {
            performOrderlyShutdown(eqe, threadPoolConfig);
        }
        underlying = null;
        current = null;
    }

    /**
     * Perform an orderly shutdown of the executor, blocking until terminated
     * or the configured timeout expires.
     *
     * @param executor the executor to shut down
     * @param threadPoolConfig the configuration with timeout and interrupt settings
     */
    private static void performOrderlyShutdown(EnhancedQueueExecutor executor, ThreadPoolConfig threadPoolConfig) {
        executor.shutdown();
        final Duration shutdownTimeout = threadPoolConfig.shutdownTimeout();
        final Optional<Duration> optionalInterval = threadPoolConfig.shutdownCheckInterval();
        long remaining = shutdownTimeout.toNanos();
        final long interval = optionalInterval.orElse(Duration.ofNanos(Long.MAX_VALUE)).toNanos();
        long intervalRemaining = interval;
        long interruptRemaining = threadPoolConfig.shutdownInterrupt().toNanos();

        long start = System.nanoTime();
        int loop = 1;
        for (;;) {
            log.debugf("loop: %s, remaining: %s, intervalRemaining: %s, interruptRemaining: %s", loop++, remaining,
                    intervalRemaining, interruptRemaining);
            try {
                if (!executor.awaitTermination(Math.min(remaining, intervalRemaining), TimeUnit.NANOSECONDS)) {
                    long end = System.nanoTime();
                    long elapsed = Math.max(0, end - start);
                    start = end;
                    intervalRemaining -= elapsed;
                    remaining -= elapsed;
                    interruptRemaining -= elapsed;
                    if (interruptRemaining <= 0) {
                        executor.shutdown(true);
                    }
                    if (remaining <= 0) {
                        final List<Runnable> runnables = executor.shutdownNow();
                        if (!runnables.isEmpty()) {
                            log.warnf("Thread pool shutdown failed: discarding %d tasks, %d threads still running",
                                    runnables.size(), executor.getActiveCount());
                        } else {
                            log.warnf("Thread pool shutdown failed: %d threads still running",
                                    executor.getActiveCount());
                        }
                        break;
                    }
                    if (intervalRemaining <= 0) {
                        intervalRemaining = interval;
                        final int queueSize = executor.getQueueSize();
                        final Thread[] runningThreads = executor.getRunningThreads();
                        if (queueSize <= 0) {
                            log.infof("Awaiting thread pool shutdown; %d thread(s) running",
                                    runningThreads.length);
                        } else {
                            log.infof("Awaiting thread pool shutdown; %d thread(s) running with %d task(s) waiting",
                                    runningThreads.length, queueSize);
                        }
                        // make sure no threads are stuck in exit()
                        int realWaiting = runningThreads.length;
                        for (Thread thr : runningThreads) {
                            final StackTraceElement[] stackTrace = thr.getStackTrace();
                            for (int i = 0; i < stackTrace.length && i < 8; i++) {
                                if (stackTrace[i].getClassName().equals("java.lang.System")
                                        && stackTrace[i].getMethodName().equals("exit")) {
                                    final Throwable t = new Throwable();
                                    t.setStackTrace(stackTrace);
                                    log.errorf(t, "Thread %s is blocked in System.exit(); pooled (Executor) threads "
                                            + "should never call this method because it never returns, thus preventing "
                                            + "the thread pool from shutting down in a timely manner.  This is the "
                                            + "stack trace of the call", thr.getName());
                                    realWaiting--;
                                    break;
                                }
                            }
                        }
                        if (realWaiting == 0) {
                            executor.shutdownNow();
                            break;
                        }
                    }
                } else {
                    return;
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static EnhancedQueueExecutor createExecutor(ThreadPoolConfig threadPoolConfig, ThreadFactory threadFactory,
            ContextHandler<Object> contextHandler) {
        if (threadFactory == null) {
            threadFactory = new JBossThreadFactory(new ThreadGroup("executor"), Boolean.TRUE, null,
                    "executor-thread-%t", JBossExecutors.loggingExceptionHandler("org.jboss.executor.uncaught"), null);
        }
        final EnhancedQueueExecutor.Builder builder = new EnhancedQueueExecutor.Builder()
                .setRegisterMBean(false)
                .setHandoffExecutor(JBossExecutors.rejectingExecutor())
                .setThreadFactory(JBossExecutors.resettingThreadFactory(threadFactory));
        // run time config variables
        builder.setCorePoolSize(threadPoolConfig.coreThreads());
        int maxThreads = getMaxSize(threadPoolConfig);
        builder.setMaximumPoolSize(maxThreads);
        boolean queueLimited = false;
        if (threadPoolConfig.queueSize().isPresent()) {
            if (threadPoolConfig.queueSize().getAsInt() < 0) {
                builder.setMaximumQueueSize(Integer.MAX_VALUE);
                builder.setQueueLimited(false);
            } else {
                builder.setMaximumQueueSize(threadPoolConfig.queueSize().getAsInt());
                queueLimited = true;
            }
        } else {
            builder.setQueueLimited(false);
        }
        builder.setGrowthResistance(threadPoolConfig.growthResistance());
        builder.setKeepAliveTime(threadPoolConfig.keepAliveTime());

        if (queueLimited && maxThreads < Integer.MAX_VALUE) {
            log.warnf("The thread pool is configured with both a queue limit (%d) and a thread limit (%d). "
                    + "This configuration can cause tasks to be rejected when the thread pool is saturated, which may have significant and undesirable side-effects. "
                    + "Thread pool rejection should not be used for load limiting; please use dedicated load-limiting mechanisms instead. "
                    + "Configuring both a queue and thread limit is deprecated and will be forbidden in a future release.",
                    threadPoolConfig.queueSize().getAsInt(), maxThreads);
        }

        if (contextHandler != null) {
            builder.setContextHandler(contextHandler);
        }

        return builder.build();
    }

    /**
     * Get the maximum pool size from the configuration.
     *
     * @param threadPoolConfig the thread pool configuration
     * @return the maximum pool size
     */
    public static int getMaxSize(ThreadPoolConfig threadPoolConfig) {
        return threadPoolConfig.maxThreads().orElseGet(MaxThreadsCalculator.INSTANCE);
    }

    /**
     * Calculate the default maximum number of threads.
     *
     * @return the default max thread count
     */
    public static int calculateMaxThreads() {
        return MaxThreadsCalculator.INSTANCE.getAsInt();
    }

    /**
     * NOTE: This is not folded at native image build time, so it works as expected
     */
    private static final class MaxThreadsCalculator implements IntSupplier {

        private static final MaxThreadsCalculator INSTANCE = new MaxThreadsCalculator();

        private MaxThreadsCalculator() {
        }

        @Override
        public int getAsInt() {
            return Holder.CALCULATION;
        }

        private static class Holder {
            private static final int DEFAULT_MAX_THREADS = 200;
            private static final int CALCULATION = Math.max(8 * ProcessorInfo.availableProcessors(), DEFAULT_MAX_THREADS);
        }
    }

    /**
     * Get the current executor.
     *
     * @return the current executor, or {@code null} if not yet initialized
     */
    public static Executor getCurrent() {
        return current;
    }
}
