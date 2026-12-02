package io.quarkus.rest.client.reactive.runtime;

import java.io.Closeable;
import java.io.IOException;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import org.jboss.logging.Logger;

import io.quarkus.arc.ClientProxy;
import io.quarkus.arc.NoClassInterceptors;
import io.quarkus.runtime.MockedThroughWrapper;

public abstract class RestClientReactiveCDIWrapperBase<T extends Closeable> implements Closeable, MockedThroughWrapper {
    private static final Logger log = Logger.getLogger(RestClientReactiveCDIWrapperBase.class);

    private final Class<T> jaxrsInterface;
    private final String baseUriFromAnnotation;
    private final String configKey;
    private final boolean lazyDelegate;

    private T delegate;
    private Object mock;

    public RestClientReactiveCDIWrapperBase(Class<T> jaxrsInterface, String baseUriFromAnnotation,
            String configKey, boolean lazyDelegate) {
        this.jaxrsInterface = jaxrsInterface;
        this.baseUriFromAnnotation = baseUriFromAnnotation;
        this.configKey = configKey;
        this.lazyDelegate = lazyDelegate;
    }

    @PostConstruct
    @NoClassInterceptors
    void init() {
        if (!lazyDelegate &&
        // we don't want to create an instance when the instance is one of Arc's client proxies as this means
        // that we would have multiple HTTP clients and could cause leaks
                (!(this instanceof ClientProxy))) {
            constructDelegate();
        }
    }

    @Override
    @NoClassInterceptors
    public void close() throws IOException {
        if (mock == null && delegate != null) {
            delegate.close();
        }
    }

    @PreDestroy
    @NoClassInterceptors
    public void destroy() {
        try {
            if (mock == null) {
                close();
            }
        } catch (IOException e) {
            log.warn("Failed to close cdi-created rest client instance", e);
        }
    }

    // used by generated code
    @SuppressWarnings("unused")
    @NoClassInterceptors
    public Object getDelegate() {
        return mock == null ? constructDelegate() : mock;
    }

    @Override
    @NoClassInterceptors
    public void setMock(Object mock) {
        this.mock = mock;
    }

    @Override
    @NoClassInterceptors
    public void clearMock() {
        this.mock = null;
    }

    @NoClassInterceptors
    private T constructDelegate() {
        if (delegate == null) {
            try {
                delegate = createDelegate();
            } catch (RuntimeException e) {
                delegate = createDelegateUsingOwnClassLoader(e);
            }
        }

        return delegate;
    }

    @NoClassInterceptors
    private T createDelegate() {
        return RestClientCDIDelegateBuilder.createDelegate(jaxrsInterface, baseUriFromAnnotation, configKey);
    }

    /**
     * HACK: creating the client depends on the TCCL being the Quarkus ClassLoader, which is not the case in dev mode when
     * the first call comes from a thread that is not managed by Quarkus. As a last resort, try again with the ClassLoader
     * of the generated subclass, which is the Quarkus one.
     */
    @NoClassInterceptors
    private T createDelegateUsingOwnClassLoader(RuntimeException originalFailure) {
        ClassLoader oldCL = Thread.currentThread().getContextClassLoader();
        ClassLoader ownCL = getClass().getClassLoader();
        if (oldCL == ownCL) {
            throw originalFailure;
        }
        Thread.currentThread().setContextClassLoader(ownCL);
        try {
            return createDelegate();
        } finally {
            Thread.currentThread().setContextClassLoader(oldCL);
        }
    }
}
