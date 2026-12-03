package io.quarkus.smallrye.context.deployment.test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import io.smallrye.context.SmallRyeContextManager;

/**
 * State shared between the application and {@link ContextManagerAvailableOnShutdownTest}, as the assertions
 * run after the application has been stopped.
 */
public class ShutdownState {

    public static final AtomicBoolean DESTROYED = new AtomicBoolean();
    public static final AtomicReference<SmallRyeContextManager> MANAGER_ON_DESTROY = new AtomicReference<>();

    private ShutdownState() {
    }
}
