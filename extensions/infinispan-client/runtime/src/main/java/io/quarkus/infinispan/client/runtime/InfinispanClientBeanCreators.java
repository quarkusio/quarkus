package io.quarkus.infinispan.client.runtime;

import org.infinispan.client.hotrod.RemoteCache;
import org.infinispan.client.hotrod.RemoteCacheManager;
import org.infinispan.counter.api.CounterManager;

import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.SyntheticCreationalContext;

/**
 * Creators of the Infinispan client beans. Each bean gets its client name, and for a cache its cache name, as bean
 * parameters, and the {@link InfinispanClientProducer} as an injection point.
 */
public final class InfinispanClientBeanCreators {

    /**
     * The bean parameter that holds the Infinispan client name.
     */
    public static final String CLIENT_NAME_PARAM = "clientName";

    /**
     * The bean parameter that holds the remote cache name.
     */
    public static final String CACHE_NAME_PARAM = "cacheName";

    private InfinispanClientBeanCreators() {
    }

    private static InfinispanClientProducer producer(SyntheticCreationalContext<?> context) {
        return context.getInjectedReference(InfinispanClientProducer.class);
    }

    private static String param(SyntheticCreationalContext<?> context, String param) {
        Object value = context.getParams().get(param);
        if (!(value instanceof String)) {
            throw new IllegalStateException("Missing bean parameter: " + param);
        }
        return (String) value;
    }

    /**
     * Creates the {@link RemoteCacheManager} bean of a client.
     */
    public static class RemoteCacheManagerCreator implements BeanCreator<RemoteCacheManager> {
        @Override
        public RemoteCacheManager create(SyntheticCreationalContext<RemoteCacheManager> context) {
            String clientName = param(context, CLIENT_NAME_PARAM);
            RemoteCacheManager result = producer(context).getNamedRemoteCacheManager(clientName);
            if (result == null) {
                if (clientName.startsWith(InfinispanClientUtil.DEFAULT_INFINISPAN_CLIENT_NAME)) {
                    throw new IllegalStateException("No configuration found for the default Infinispan client");
                } else {
                    throw new IllegalStateException("No configuration found for Infinispan client '" + clientName + "'");
                }
            }
            return result;
        }
    }

    /**
     * Creates the {@link CounterManager} bean of a client.
     */
    public static class CounterManagerCreator implements BeanCreator<CounterManager> {
        @Override
        public CounterManager create(SyntheticCreationalContext<CounterManager> context) {
            return producer(context).getNamedCounterManager(param(context, CLIENT_NAME_PARAM));
        }
    }

    /**
     * Creates the {@link RemoteCache} bean of a cache of a client.
     */
    public static class RemoteCacheCreator implements BeanCreator<RemoteCache<Object, Object>> {
        @Override
        public RemoteCache<Object, Object> create(SyntheticCreationalContext<RemoteCache<Object, Object>> context) {
            return producer(context).getRemoteCache(param(context, CLIENT_NAME_PARAM), param(context, CACHE_NAME_PARAM));
        }
    }
}
