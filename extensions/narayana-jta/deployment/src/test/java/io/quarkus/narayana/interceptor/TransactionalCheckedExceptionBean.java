package io.quarkus.narayana.interceptor;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.RollbackException;
import jakarta.transaction.SystemException;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.Transactional;

/**
 * A bean enlisting a {@link TestXAResource} in the transaction it starts via {@code @Transactional}
 * annotations, so that tests can tell a commit from a rollback, and then failing in the various ways
 * by throwing different exception types that the {@code quarkus.transactional.checked-exceptions}
 * property is meant to discriminate between.
 */
@ApplicationScoped
public class TransactionalCheckedExceptionBean {
    static final String CHECKED_EXCEPTION_WARN_TEXT = "A checked exception was thrown and not rolled back";

    @Inject
    TransactionManager transactionManager;

    @Inject
    TxAssertionData txAssertionData;

    private void doEnlist() throws SystemException, RollbackException {
        transactionManager.getTransaction().enlistResource(new TestXAResource(txAssertionData));
    }

    /**
     * A method for validating that checked exceptions commit/rollback according to the
     * {@code quarkus.transactional.checked-exceptions} config values.
     */
    @Transactional
    public void throwCheckedException() throws Exception {
        doEnlist();
        throw new TestException();
    }

    /**
     * A method helper for verifying that an exception class annotated with {@code @Rollback} takes
     * precedence over the {@code quarkus.transactional.checked-exceptions} config setting.
     */
    @Transactional
    public void throwAnnotatedCheckedException() throws Exception {
        doEnlist();
        throw new AnnotatedTestException();
    }

    /**
     * A method helper for verifying that the {@code dontRollbackOn} annotation takes
     * precedence over the {@code quarkus.transactional.checked-exceptions} config setting.
     */
    @Transactional(dontRollbackOn = TestException.class)
    public void throwCheckedExceptionDontRollbackOn() throws Exception {
        doEnlist();
        throw new TestException();
    }

    /**
     * A method helper for verifying how unchecked exceptions are unaffected by the
     * {@code quarkus.transactional.checked-exceptions} config setting.
     */
    @Transactional
    public void throwRuntimeException() throws Exception {
        doEnlist();
        throw new IllegalStateException("Should rollback here");
    }

    /**
     * The baseline test which competes unexceptionally
     */
    @Transactional
    public void succeed() throws Exception {
        doEnlist();
    }
}
