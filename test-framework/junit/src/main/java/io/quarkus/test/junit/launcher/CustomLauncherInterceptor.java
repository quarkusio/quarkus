package io.quarkus.test.junit.launcher;

import java.util.Optional;

import org.eclipse.microprofile.config.spi.ConfigProviderResolver;
import org.junit.platform.launcher.LauncherDiscoveryListener;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

import io.quarkus.test.junit.classloading.FacadeClassLoader;
import io.smallrye.config.SmallRyeConfigProviderResolver;

public class CustomLauncherInterceptor
        implements LauncherDiscoveryListener, LauncherSessionListener, TestExecutionListener {

    private static FacadeClassLoader facadeLoader = null;
    // Also use a static variable to store a 'first' starting state that we can reset to
    private static ClassLoader origCl = null;
    private static DiscoveryClassLoader discoveryLoader = null;
    private static boolean discoveryStarted = false;

    public CustomLauncherInterceptor() {
    }

    private static boolean isProductionModeTests() {
        // We're too early for config to be available, so just check the system props
        return System.getProperty("prod.mode.tests") != null;
    }

    @Override
    public void launcherSessionOpened(LauncherSession session) {
        /*
         * For gradle, test class loading happens fairly shortly after this is called,
         * before the formal discovery phase. So we need to intercept the TCCL.
         *
         * However, the Eclipse runner calls this twice, and the second invocation happens after discovery,
         * which means there is no one to unset the TCCL. That breaks integration tests, so we
         * need to add an ugly guard to not adjust the TCCL the second time round in that scenario.
         *
         * There is a similar issue with continuous testing, causing us to go into tests with the FacadeClassLoader set.
         * That's not the right CL, so in those cases skip setting it.
         *
         * We do not do any classloading dance for prod mode tests.
         */
        boolean shouldSetTCCL = !discoveryStarted;

        if (!isProductionModeTests() && shouldSetTCCL) {
            actuallyIntercept();
        }

    }

    private void actuallyIntercept() {
        if (origCl == null) {
            origCl = Thread.currentThread()
                    .getContextClassLoader();
        }
        initializeFacadeClassLoader();
        adjustContextClassLoader();

        // It's tempting to tidy up in a finally block by resetting the TCCL, but the gradle tests
        // do discovery 'between' invocation blocks, and outside the main

    }

    // Make a facade classloader if needed, so that we can close it at the end of the launcher session
    private void initializeFacadeClassLoader() {
        ClassLoader currentCl = Thread.currentThread().getContextClassLoader();
        // Be aware, this method might be called more than once, for different kinds of invocations; especially for Gradle executions, the executions could happen before the TCCL gets constructed and set by JUnitTestRunner
        // We might not be in the same classloader as the Facade ClassLoader, so use a name comparison instead of an instanceof
        if (currentCl == null
                || (currentCl != facadeLoader && !isFacadeClassLoader(currentCl))) {

            // We don't ever want more than one FacadeClassLoader active, especially since config gets initialised on it.
            // The gradle test execution can make more than one, perhaps because of its threading model.
            if (facadeLoader == null) {
                facadeLoader = new FacadeClassLoader(currentCl);
            }
        }

    }

    @Override
    public void launcherDiscoveryStarted(LauncherDiscoveryRequest request) {
        discoveryStarted = true;
        // If anything comes through this method for which there are non-null classloaders on the selectors, that will bypass our classloading
        // To check that case, the code would be something like this. We could detect and warn early, and possibly even filter that test out, but that's not necessarily a better UX than failing later
        // request.getSelectorsByType(ClassSelector.class).stream().map(ClassSelector::getClassLoader) ... and then check for non-emptiness on that field

        // Do not do any classloading dance for prod mode tests;
        if (!isProductionModeTests()) {
            initializeFacadeClassLoader();
            adjustContextClassLoader();
            // Test classes get loaded (and Quarkus applications built for them) during discovery, before JUnit applies these filters;
            // let the facade classloader know about them so it does not build applications for classes JUnit is going to drop anyway
            if (facadeLoader != null) {
                facadeLoader.setPostDiscoveryFilters(request.getPostDiscoveryFilters());
            }

            // we need to ensure that the Fork-Join pool will use our thread factory, otherwise the TCCL
            // of the threads could be wrong
            System.setProperty("java.util.concurrent.ForkJoinPool.common.threadFactory",
                    "io.quarkus.bootstrap.forkjoin.QuarkusForkJoinWorkerThreadFactory");
        }
    }

    private void adjustContextClassLoader() {
        ClassLoader currentCl = Thread.currentThread().getContextClassLoader();
        // Be aware, this method might be called more than once, for different kinds of invocations; especially for Gradle executions, the executions could happen before the TCCL gets constructed and set by JUnitTestRunner
        // We might not be in the same classloader as the Facade ClassLoader, so use a name comparison instead of an instanceof
        if (currentCl == null
                || (currentCl != facadeLoader && !isFacadeClassLoader(currentCl))) {
            // Gradle resets the TCCL between opening the session and the discovery, so this may be called more than once
            if (discoveryLoader == null) {
                discoveryLoader = new DiscoveryClassLoader(facadeLoader);
            }
            Thread.currentThread().setContextClassLoader(discoveryLoader);
        }
    }

    private static boolean isFacadeClassLoader(ClassLoader classLoader) {
        String className = classLoader.getClass().getName();
        return className.equals(FacadeClassLoader.class.getName()) || className.equals(DiscoveryClassLoader.class.getName());
    }

    @Override
    public void launcherDiscoveryFinished(LauncherDiscoveryRequest request) {
        if (!isProductionModeTests()) {
            // We need to support two somewhat incompatible scenarios.
            // If there are user extensions present which implement `ExecutionCondition`, and they call config in `evaluateExecutionCondition`,
            // they need the TCCL to be right for reading config (that is, the app classloader)
            // On the other hand, if the QuarkusTestExtension is registered by a service loader mechanism, it gets loaded after the discovery phase finishes,
            // so needs the TCCL to still be the facade classloader.
            // This compromise does mean you can't use the service loader mechanism to avoid having to use `@QuarkusTest` and also use Quarkus config in your own test extensions, but that combination is very unlikely.
            if (facadeLoader != null && !facadeLoader.isServiceLoaderMechanism()) {
                // Do not close the facade loader at this stage, because discovery finished may be called several times within a single run
                // Ideally we would reset to what the TCCL was when we started discovery, but we can't,
                // because the intercept method will have set something before the discovery start is triggered.
                // So, rather annoyingly and clumsily, reset the TCCL to what it was when the first interception happened
                resetContextClassLoader();

            }

            Optional<String> orderer = request.getConfigurationParameters().get(JUnitOrdererMisconfiguration.ORDERER_PROPERTY);

            if (JUnitOrdererMisconfiguration.isOrderMisconfigured(orderer)) {
                if (facadeLoader != null && facadeLoader.hasMultipleClassLoaders()) {
                    String message = JUnitOrdererMisconfiguration.failureMessage(orderer);
                    throw new IllegalStateException(message);
                }
            }
        }
    }

    private static void resetContextClassLoader() {
        Thread.currentThread().setContextClassLoader(origCl);
        releaseDiscoveryLoader();
    }

    private static void releaseDiscoveryLoader() {
        // The config is registered with the TCCL when the session opens or during discovery, which would keep the disposable classloader reachable
        if (discoveryLoader != null
                && ConfigProviderResolver.instance() instanceof SmallRyeConfigProviderResolver resolver) {
            resolver.releaseConfig(discoveryLoader);
        }
        discoveryLoader = null;
    }

    @Override
    public void launcherSessionClosed(LauncherSession session) {
        clearContextClassloader();
    }

    private static void clearContextClassloader() {
        try {
            // Tidy up classloaders we created, but not ones created upstream
            // Also make sure to reset the TCCL so we don't leave a closed classloader on the thread
            if (facadeLoader != null) {

                // Reset the TCCL if it's one we set, but not otherwise
                ClassLoader currentCl = Thread.currentThread().getContextClassLoader();
                if (currentCl == facadeLoader || currentCl instanceof DiscoveryClassLoader) {
                    resetContextClassLoader();
                }

                releaseDiscoveryLoader();
                facadeLoader.close();
                facadeLoader = null;

            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to close custom classloader", e);
        }
    }

    /**
     * Called when the execution of the {@link TestPlan} has started,
     * <em>before</em> any test has been executed.
     *
     * <p>
     * Called from the same thread as {@link #testPlanExecutionFinished(TestPlan)}.
     *
     * In continuous testing, the test plan listener seems not to be called, perhaps because it passes in its own
     * TestExecutionListener and that overrides what is found with service loading.
     *
     * @param testPlan describes the tree of tests about to be executed
     */
    @Override
    public void testPlanExecutionStarted(TestPlan testPlan) {
        // Do nothing, but have the method here for symmetry :)
    }

    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        if (facadeLoader != null) {
            facadeLoader.releaseClosedClassLoaders();
        }
    }

    /**
     * Called when the execution of the {@link TestPlan} has finished,
     * <em>after</em> all tests have been executed.
     *
     * <p>
     * Called from the same thread as {@link #testPlanExecutionStarted(TestPlan)}.
     *
     * If tests failed and are rerun by surefire, the same session will be used for all runs, so we need to get rid of the
     * FacadeClassLoader associated with the previous run, since its app will be closed and its classloaders will all be stale.
     *
     * In continuous testing, the test plan listener seems not to be called, perhaps because it passes in its own
     * TestExecutionListener and that overrides what is found with service loading.
     *
     * @param testPlan describes the tree of tests that have been executed
     */
    @Override
    public void testPlanExecutionFinished(TestPlan testPlan) {
        clearContextClassloader();
    }
}
