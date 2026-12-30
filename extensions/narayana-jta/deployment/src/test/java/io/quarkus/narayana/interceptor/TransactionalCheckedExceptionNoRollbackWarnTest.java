package io.quarkus.narayana.interceptor;

import static io.quarkus.narayana.interceptor.TransactionalCheckedExceptionBean.CHECKED_EXCEPTION_WARN_TEXT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.logging.Level;

import jakarta.inject.Inject;
import jakarta.transaction.UserTransaction;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * {@code quarkus.transactional.checked-exceptions} defaults to {@code no-rollback-warn}: the Jakarta Transactions
 * specification behavior is kept (no roll back), but the first checked exception that escapes a
 * {@code @Transactional} method without a rollback is logged as a warning. Subsequent occurrences are not logged.
 *
 * @see TransactionalCheckedExceptionNoRollbackTest
 * @see TransactionalCheckedExceptionRollbackTest
 */
public class TransactionalCheckedExceptionNoRollbackWarnTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(TransactionalCheckedExceptionBean.class, TestXAResource.class, TxAssertionData.class,
                            TestException.class, AnnotatedTestException.class))
            // the default is "no-rollback-warn" so no override like in the other TransactionalCheckedException tests
            .setLogRecordPredicate(record -> record.getLevel().intValue() >= Level.WARNING.intValue())
            .assertLogRecords(records -> assertThat(records)
                    .filteredOn(record -> record.getMessage().contains(CHECKED_EXCEPTION_WARN_TEXT))
                    .hasSize(1));

    @Inject
    TransactionalCheckedExceptionBean bean;

    @Inject
    TxAssertionData txAssertionData;

    @Inject
    UserTransaction userTransaction;

    @AfterEach
    public void tearDown() {
        try {
            userTransaction.rollback();
        } catch (Exception e) {
            // do nothing
        } finally {
            txAssertionData.reset();
        }
    }

    @Test
    public void firstCheckedExceptionCommitsAndWarns() {
        assertThatThrownBy(() -> bean.throwCheckedException()).isInstanceOf(TestException.class);

        assertThat(txAssertionData.getCommit()).isOne();
        assertThat(txAssertionData.getRollback()).isZero();
    }

    @Test
    public void laterCheckedExceptionsCommitSilently() {
        assertThatThrownBy(() -> bean.throwCheckedException()).isInstanceOf(TestException.class);
        assertThatThrownBy(() -> bean.throwCheckedException()).isInstanceOf(TestException.class);

        assertThat(txAssertionData.getCommit()).isEqualTo(2);
        assertThat(txAssertionData.getRollback()).isZero();
    }

    @Test
    public void annotatedCheckedExceptionStillRollsBack() {
        assertThatThrownBy(() -> bean.throwAnnotatedCheckedException()).isInstanceOf(AnnotatedTestException.class);

        assertThat(txAssertionData.getCommit()).isZero();
        assertThat(txAssertionData.getRollback()).isOne();
    }

    @Test
    public void runtimeExceptionStillRollsBack() {
        assertThatThrownBy(() -> bean.throwRuntimeException()).isInstanceOf(IllegalStateException.class);

        assertThat(txAssertionData.getCommit()).isZero();
        assertThat(txAssertionData.getRollback()).isOne();
    }
}
