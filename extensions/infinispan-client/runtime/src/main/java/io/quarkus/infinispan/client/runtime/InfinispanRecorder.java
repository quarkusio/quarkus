package io.quarkus.infinispan.client.runtime;

import java.util.Map;
import java.util.Properties;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Default;
import jakarta.enterprise.inject.literal.NamedLiteral;
import jakarta.enterprise.util.AnnotationLiteral;

import org.infinispan.client.hotrod.RemoteCache;
import org.infinispan.client.hotrod.RemoteCacheManager;

import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.arc.runtime.BeanContainerListener;
import io.quarkus.runtime.annotations.Recorder;
import io.quarkus.runtime.annotations.RelaxedValidation;

@Recorder
public class InfinispanRecorder {

    public BeanContainerListener configureInfinispan(@RelaxedValidation Map<String, Properties> properties) {
        return new BeanContainerListener() {
            @Override
            public void created(BeanContainer container) {
                InfinispanClientProducer instance = container.beanInstance(InfinispanClientProducer.class);
                instance.setProperties(properties);
            }
        };
    }

    /**
     * Initialize the {@link RemoteCacheManager} bean of a client.
     *
     * @param container the bean container
     * @param name the client name
     * @return the {@link RemoteCacheManager} bean
     */
    public static RemoteCacheManager initializeClient(BeanContainer container, String name) {
        RemoteCacheManager remoteCacheManager = container.beanInstance(RemoteCacheManager.class, literal(name));
        //noinspection ResultOfMethodCallIgnored
        // used to initialize the bean
        remoteCacheManager.getConfiguration();
        return remoteCacheManager;
    }

    @SuppressWarnings("rawtypes")
    private static AnnotationLiteral literal(String name) {
        if (name.startsWith(InfinispanClientUtil.DEFAULT_INFINISPAN_CLIENT_NAME)) {
            return Default.Literal.INSTANCE;
        }
        return NamedLiteral.of(name);
    }

    /**
     * Create all the {@link RemoteCache} beans.
     *
     * @param container the ArC container
     */
    public static void eagerInitAllCaches(ArcContainer container) {
        // match all RemoteCache
        InjectableInstance<RemoteCache> allCaches = container.select(
                RemoteCache.class, Any.Literal.INSTANCE);

        for (InstanceHandle<RemoteCache> handle : allCaches.handles()) {
            // handle.get() returns the ClientProxy for ApplicationScoped beans.
            // We must invoke a method on it to trigger arc$delegate() and force
            // the actual bean creation (including the blocking getCache() call)
            // here during startup, rather than lazily on the Vert.x event loop.
            handle.get().getName();
        }
    }
}
