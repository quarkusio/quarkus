package io.quarkus.grpc.runtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import io.grpc.ClientInterceptor;

@ApplicationScoped
public class GrpcClientInterceptorContainer {

    @Inject
    ClientInterceptorStorage interceptorStorage;

    // Note that additional qualifiers are ignored - @Any is required
    @Inject
    @Any
    Instance<ClientInterceptor> interceptorInstances;

    public List<ClientInterceptor> getSortedPerServiceInterceptors(Set<String> interceptorClasses) {
        return getSortedInterceptors(interceptorStorage.getPerClientInterceptors(interceptorClasses));
    }

    public List<ClientInterceptor> getSortedGlobalInterceptors() {
        return getSortedInterceptors(interceptorStorage.getGlobalInterceptors());
    }

    private List<ClientInterceptor> getSortedInterceptors(Set<Class<?>> interceptorClasses) {
        if (interceptorClasses.isEmpty()) {
            return Collections.emptyList();
        }
        List<ClientInterceptor> interceptors = new ArrayList<>();
        for (Class<?> interceptorClass : interceptorClasses) {
            Instance<? extends ClientInterceptor> interceptorInstance = interceptorInstances
                    .select(interceptorClass.asSubclass(ClientInterceptor.class));
            if (interceptorInstance.isUnsatisfied()) {
                throw new IllegalArgumentException("Interceptor class " + interceptorClass + " is not a CDI bean. " +
                        "Only CDI beans can be used as gRPC server/client interceptors. Add one of the scope-defining annotations"
                        +
                        " (@Singleton, @ApplicationScoped, @RequestScoped) on the interceptor class.");
            }
            interceptors.add(interceptorInstance.get());
        }
        interceptors.sort(Interceptors.INTERCEPTOR_COMPARATOR);
        return interceptors;
    }

}
