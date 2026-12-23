package io.quarkus.narayana.jta.runtime;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Configures the behavior of the {@code Transactional} interceptors when Quarkus deliberately deviates
 * from the Jakarta Transactions specification.
 */
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
@ConfigMapping(prefix = "quarkus.transactional")
public interface TransactionalAnnotationConfiguration {

    /**
     * Configures whether a checked exception thrown by a {@code @Transactional} method marks a transaction
     * for rollback. Note that {@code rollbackOn} and {@code dontRollbackOn} on the {@code @Transactional}
     * annotation, and the {@link io.quarkus.transaction.annotations.Rollback} annotation on the exception
     * class take precedence over this config setting.
     * <p>
     * Unchecked exception behaviour still follows the Jakarta Transactions specification and always cause
     * a rollback unless {@code dontRollbackOn} or {@code @Rollback(false)} say otherwise.
     * <p>
     * The default, {@code no-rollback-warn}, follows spec behaviour and logs a warning the first time a
     * checked exception escapes a {@code @Transactional} method without a rollback, {@code no-rollback}
     * is similar but without the warning. Use {@code rollback} to have checked exceptions roll back the
     * transaction like unchecked exceptions do.
     */
    @WithDefault("no-rollback-warn")
    CheckedExceptionBehavior checkedExceptions();
}
