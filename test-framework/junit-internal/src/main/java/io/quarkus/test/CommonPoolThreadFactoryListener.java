package io.quarkus.test;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Installs the Quarkus thread factory for the {@link java.util.concurrent.ForkJoinPool#commonPool() common pool}
 * as soon as the JUnit launcher session opens.
 * <p>
 * The JDK reads {@value #THREAD_FACTORY_PROPERTY} only once, when the common pool is created. Since JDK 25 the default
 * common pool threads reset their context class loader to the system class loader after every task, so setting the
 * property later, when the application starts, leaves tasks running with a class loader that cannot load application
 * classes and resources.
 */
public class CommonPoolThreadFactoryListener implements LauncherSessionListener {

    private static final String THREAD_FACTORY_PROPERTY = "java.util.concurrent.ForkJoinPool.common.threadFactory";
    private static final String QUARKUS_THREAD_FACTORY = "io.quarkus.bootstrap.forkjoin.QuarkusForkJoinWorkerThreadFactory";

    @Override
    public void launcherSessionOpened(LauncherSession session) {
        if (System.getProperty(THREAD_FACTORY_PROPERTY) == null) {
            System.setProperty(THREAD_FACTORY_PROPERTY, QUARKUS_THREAD_FACTORY);
        }
    }
}
