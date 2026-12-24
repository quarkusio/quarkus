package io.quarkus.narayana.jta.runtime;

/**
 * An enum that controls how an {@code @Transactional} interceptor behaves when checked exceptions are
 * thrown provided:
 * - neither of {@code rollbackOn} nor {@code dontRollbackOn} match the exception
 * - the exception class is not annotated with {@link io.quarkus.transaction.annotations.Rollback}.
 */
public enum CheckedExceptionBehavior {
    /**
     * Mark the transaction for rollback (similar to how unchecked exceptions behave).
     */
    ROLLBACK,

    /**
     * Do not mark the transaction for rollback, as required by the Jakarta Transactions specification,
     * and do it silently.
     */
    NO_ROLLBACK,

    /**
     * Do not mark the transaction for rollback, as required by the Jakarta Transactions specification,
     * and log a warning the first time a checked exception escapes a {@code @Transactional} method without
     * causing a rollback.
     * <p>
     * {@link io.quarkus.narayana.jta.runtime.TransactionalAnnotationConfiguration} defines the default.
     */
    NO_ROLLBACK_WARN
}
