package io.quarkus.test.junit;

import static io.quarkus.test.junit.IntegrationTestUtil.activateLogging;
import static org.junit.jupiter.api.extension.ExtensionContext.Namespace.GLOBAL;

import java.io.Closeable;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.util.List;
import java.util.function.Function;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestWatcher;
import org.junit.platform.commons.support.AnnotationSupport;
import org.opentest4j.TestAbortedException;

import io.quarkus.bootstrap.logging.InitialConfigurator;
import io.quarkus.test.common.TestResourceManager;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.common.http.TestHTTPResourceManager;
import io.quarkus.test.config.ConfigInjector;
import io.quarkus.test.config.ValueRegistryInjector;
import io.quarkus.value.registry.ValueRegistry;
import io.smallrye.config.Config;

public abstract class AbstractQuarkusTestWithContextExtension extends AbstractTestWithCallbacksExtension
        implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler, TestWatcher {

    private static final Logger LOG = Logger.getLogger(AbstractQuarkusTestWithContextExtension.class);

    public static final String IO_QUARKUS_TESTING_TYPE = "io.quarkus.testing.type";

    @Override
    public void handleTestExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
        markTestAsFailed(context, throwable);

        throw throwable;
    }

    @Override
    public void handleAfterAllMethodExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
        markTestAsFailed(context, throwable);

        throw throwable;
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
        markTestAsFailed(context, throwable);

        throw throwable;
    }

    @Override
    public void handleBeforeAllMethodExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
        markTestAsFailed(context, throwable);

        throw throwable;
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
        markTestAsFailed(context, throwable);

        throw throwable;
    }

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        markTestAsFailed(context, cause);
    }

    protected QuarkusTestExtensionState getState(ExtensionContext context) {
        ExtensionContext.Store store = getStoreFromContext(context);
        Object o = store.get(QuarkusTestExtensionState.class.getName());
        if (o != null) {

            QuarkusTestExtensionState state;

            // It's quite possible the state was created in another classloader, and if so, we will need to clone it across into this classloader
            if (o instanceof QuarkusTestExtensionState) {
                state = (QuarkusTestExtensionState) o;
            } else {
                state = QuarkusTestExtensionState.clone(o);
            }

            Class<?> testingTypeOfState = store.get(IO_QUARKUS_TESTING_TYPE, Class.class);
            if (!this.getTestingType().equals(testingTypeOfState)) {
                // The current state was created by a different testing type, so we need to renew it, so the new state is
                // compatible with the current testing type.
                try {
                    state.close();
                } catch (IOException ignored) {
                    LOG.debug(ignored);
                    // ignoring exceptions when closing state.

                } finally {
                    store.remove(QuarkusTestExtensionState.class.getName());
                    store.remove(ValueRegistry.class.getName());
                    store.remove(Config.class.getName());
                    ValueRegistryInjector.clear(context);
                    ConfigInjector.clear(context);
                }

                return null;
            }
            return state;

        } else {
            return null;
        }

    }

    protected void setState(ExtensionContext context, QuarkusTestExtensionState state) {
        ExtensionContext.Store store = getStoreFromContext(context);
        store.put(ValueRegistry.class.getName(), context.getStore(GLOBAL).get(ValueRegistry.class.getName()));
        store.put(Config.class.getName(), context.getStore(GLOBAL).get(Config.class.getName()));
        store.put(QuarkusTestExtensionState.class.getName(), state);
        store.put(IO_QUARKUS_TESTING_TYPE, this.getTestingType());
    }

    protected ExtensionContext.Store getStoreFromContext(ExtensionContext context) {
        // TODO if we would add some ugly code here to jump up to the
        // system classloader, we could load QuarkusTestExtension with the test's classloader, and
        // avoid a whole bunch of reflection
        // TODO #store

        ExtensionContext root = context.getRoot();
        return root.getStore(GLOBAL);
    }

    /**
     * Whether the test class, or one of its enclosing test classes, is annotated with the annotation.
     */
    protected static boolean isTestClassAnnotated(ExtensionContext context, Class<? extends Annotation> annotationType) {
        return AnnotationSupport.findAnnotation(context.getRequiredTestClass(), annotationType,
                context.getEnclosingTestClasses()).isPresent();
    }

    /**
     * Whether the parameter is a {@link ValueRegistry} (or a value registered in it) or a {@link Config}, which every
     * Quarkus testing type resolves.
     */
    protected static boolean supportsInjectedParameter(ParameterContext parameterContext,
            ExtensionContext extensionContext) {
        return ValueRegistryInjector.PARAMETER_RESOLVER.supportsParameter(parameterContext, extensionContext)
                || ConfigInjector.PARAMETER_RESOLVER.supportsParameter(parameterContext, extensionContext);
    }

    /**
     * Resolves a parameter for which {@link #supportsInjectedParameter} returned {@code true}.
     */
    protected static Object resolveInjectedParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        if (ValueRegistryInjector.PARAMETER_RESOLVER.supportsParameter(parameterContext, extensionContext)) {
            return ValueRegistryInjector.PARAMETER_RESOLVER.resolveParameter(parameterContext, extensionContext);
        }
        return ConfigInjector.PARAMETER_RESOLVER.resolveParameter(parameterContext, extensionContext);
    }

    protected void markTestAsFailed(ExtensionContext context, Throwable throwable) {
        QuarkusTestExtensionState state = getState(context);
        if (state != null) {
            state.setTestFailed(throwable);
        }
    }

    /**
     * Injects the {@link ValueRegistry}, the {@link Config}, the {@code @TestHTTPResource} fields and the test resources
     * into a test instance.
     */
    protected void injectTestInstance(Object testInstance, ValueRegistry valueRegistry, Config config,
            List<Function<Class<?>, String>> testHttpEndpointProviders, Object testResourceManager) {
        ValueRegistryInjector.inject(testInstance, valueRegistry);
        ConfigInjector.inject(testInstance, config);
        TestHTTPResourceManager.inject(testInstance, valueRegistry, config, testHttpEndpointProviders);
        if (!(testResourceManager instanceof TestResourceManager)) {
            throw new RuntimeException(
                    "An unexpected situation occurred while trying to instantiate the testing infrastructure. Have you perhaps mixed @QuarkusTest and @QuarkusIntegrationTest in the same test run?");
        }
        ((TestResourceManager) testResourceManager).inject(valueRegistry, testInstance);
    }

    /**
     * The path of the endpoint set with {@code @TestHTTPEndpoint} in the test method, the test class, its superclasses
     * or its enclosing classes, or {@code null} if there is none.
     */
    public static String getEndpointPath(ExtensionContext context, List<Function<Class<?>, String>> testHttpEndpointProviders) {
        String endpointPath = null;

        TestHTTPEndpoint testHTTPEndpoint = context.getRequiredTestMethod().getAnnotation(TestHTTPEndpoint.class);

        // the hierarchy is searched by hand, because @TestHTTPEndpoint is not @Inherited and JUnit's AnnotationSupport
        // only searches the superclasses for inherited annotations
        if (testHTTPEndpoint == null) {
            Class<?> clazz = context.getRequiredTestClass();
            while (true) {
                // go up the hierarchy because most Native tests extend from a regular Quarkus test
                testHTTPEndpoint = clazz.getAnnotation(TestHTTPEndpoint.class);
                if (testHTTPEndpoint != null) {
                    break;
                }
                clazz = clazz.getSuperclass();
                if (clazz == Object.class) {
                    break;
                }
            }
        }
        if (testHTTPEndpoint == null) {
            Class<?> enclosing = context.getRequiredTestClass().getEnclosingClass();
            while (enclosing != null) {
                testHTTPEndpoint = enclosing.getAnnotation(TestHTTPEndpoint.class);
                if (testHTTPEndpoint != null) {
                    break;
                }
                enclosing = enclosing.getEnclosingClass();
            }
        }
        if (testHTTPEndpoint != null) {
            Class<?> value = testHTTPEndpoint.value();
            for (Function<Class<?>, String> i : testHttpEndpointProviders) {
                endpointPath = i.apply(value);
                if (endpointPath != null) {
                    break;
                }
            }
            if (endpointPath == null) {
                throw new RuntimeException("Cannot determine HTTP path for endpoint " + value
                        + " for test method " + context.getRequiredTestMethod());
            }

        }
        if (endpointPath != null) {
            if (endpointPath.indexOf(':') != -1) {
                return sanitizeEndpointPath(endpointPath);
            }
        }

        return endpointPath;
    }

    /**
     * Remove any sort of regex restrictions from "variables in the path"
     */
    private static String sanitizeEndpointPath(String path) {
        int openBrackets = 0;
        boolean inRegex = false;
        StringBuilder replaced = new StringBuilder(path.length() - 1);
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '{') {
                openBrackets++;
            } else if (c == '}') {
                openBrackets--;
                if (openBrackets == 0) {
                    inRegex = false;
                }
            } else if ((c == ':') && (openBrackets > 0)) {
                inRegex = true;
            }
            if (!inRegex) {
                replaced.append(c);
            }

        }
        return replaced.toString();
    }

    /**
     * Handles a failure to start the application: activates the logging, so the log records of the failed start are
     * printed, and closes the test resources.
     *
     * @return the exception to throw
     */
    protected Throwable startFailed(Throwable failure, Closeable testResourceManager) {
        if (!InitialConfigurator.DELAYED_HANDLER.isActivated()) {
            activateLogging();
        }

        Throwable effectiveException = determineEffectiveException(failure);

        try {
            if (testResourceManager != null) {
                testResourceManager.close();
            }
        } catch (Exception ex) {
            effectiveException.addSuppressed(determineEffectiveException(ex));
        }

        return effectiveException;
    }

    /**
     * The exception to report for a failure to start the application or to close the test resources.
     */
    protected Throwable determineEffectiveException(Throwable e) {
        return e;
    }

    /**
     * Registers the cleanup of a failed boot, which runs when the test run ends.
     */
    protected void registerFailedCleanup(ExtensionContext context, Runnable cleanup) {
        getStoreFromContext(context).put(getTestingType().getName() + "$FailedCleanup", new FailedCleanup(cleanup));
    }

    /**
     * Records that the application failed to start. The first test to run afterwards fails with the cause, and the
     * following tests are aborted. Each extension keeps its own instance, so the boot failure of one testing type does
     * not leak into another.
     */
    static final class BootFailure {

        private boolean failed;
        // if this is set then it will be thrown from the very first test that is run, the rest are aborted
        private Throwable firstException;

        boolean isFailed() {
            return failed;
        }

        void record(Throwable cause) {
            failed = true;
            firstException = cause;
        }

        /**
         * The exception to throw from a test: the cause of the boot failure the first time it is called, and a
         * {@link TestAbortedException} afterwards.
         */
        RuntimeException exception() {
            if (firstException != null) {
                Throwable throwable = firstException;
                firstException = null;
                return new RuntimeException(throwable);
            } else {
                return new TestAbortedException("Boot failed");
            }
        }

        void clear() {
            firstException = null;
            failed = false;
        }

        // visible for testing
        Throwable firstException() {
            return firstException;
        }
    }

    /**
     * Stored in the root store, which JUnit closes when the test run ends.
     */
    private static final class FailedCleanup implements AutoCloseable {

        private final Runnable cleanup;

        FailedCleanup(Runnable cleanup) {
            this.cleanup = cleanup;
        }

        @Override
        public void close() {
            cleanup.run();
        }
    }
}
