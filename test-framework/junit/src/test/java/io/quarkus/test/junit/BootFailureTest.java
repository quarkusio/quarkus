package io.quarkus.test.junit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;

import io.quarkus.test.junit.AbstractQuarkusTestWithContextExtension.BootFailure;

public class BootFailureTest {

    @Test
    public void firstTestFailsWithTheCauseAndLaterTestsAreAborted() {
        BootFailure bootFailure = new BootFailure();
        RuntimeException cause = new RuntimeException("boom");
        bootFailure.record(cause);

        assertThat(bootFailure.isFailed()).isTrue();
        assertThat(bootFailure.exception()).isNotInstanceOf(TestAbortedException.class).hasCause(cause);
        assertThat(bootFailure.exception()).isInstanceOf(TestAbortedException.class);
        assertThat(bootFailure.isFailed()).isTrue();
    }

    @Test
    public void clearResetsTheFailure() {
        BootFailure bootFailure = new BootFailure();
        bootFailure.record(new RuntimeException("boom"));

        bootFailure.clear();

        assertThat(bootFailure.isFailed()).isFalse();
        assertThat(bootFailure.firstException()).isNull();
    }
}
