package io.quarkus.vertx.http.testrunner.intercepted;

import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;

@Guarded
@Interceptor
@Priority(Interceptor.Priority.APPLICATION)
public class GuardedInterceptor {

    @AroundInvoke
    Object reject(InvocationContext context) {
        throw new IllegalStateException("rejected");
    }
}
