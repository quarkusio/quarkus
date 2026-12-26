package io.quarkus.deployment.dev.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import io.quarkus.dev.spi.DevModeType;
import io.quarkus.dev.testing.ContinuousTestingSharedStateManager;

class ContinuousTestingSharedStateListenerTest {

    @AfterEach
    void reset() {
        ContinuousTestingSharedStateManager.reset();
    }

    @Test
    void newSessionStartsWithoutPreviousRunEvenIfAugmentClassLoaderIsStillOpen() {
        var first = startSession();
        first.testRunStarted(run -> run.runComplete(results(1)));
        first.testRunStarted(run -> run.runComplete(results(2)));
        first.testsDisabled();
        assertThat(ContinuousTestingSharedStateManager.getLastState().lastRun).isEqualTo(2);

        var second = startSession();
        second.testRunStarted(run -> {
            var state = ContinuousTestingSharedStateManager.getLastState();
            assertThat(state.inProgress).isTrue();
            assertThat(state.lastRun).isEqualTo(ContinuousTestingSharedStateManager.INITIAL_STATE.lastRun);
            run.runComplete(results(1));
        });
        assertThat(ContinuousTestingSharedStateManager.getLastState().lastRun).isEqualTo(1);
    }

    @Test
    void resumingSameSessionKeepsLastRun() {
        var listener = startSession();
        listener.testRunStarted(run -> run.runComplete(results(1)));
        listener.testsDisabled();
        listener.testsEnabled();
        assertThat(ContinuousTestingSharedStateManager.getLastState().lastRun).isEqualTo(1);
    }

    private static ContinuousTestingSharedStateListener startSession() {
        var support = new TestSupport(null, List.of(), null, DevModeType.LOCAL);
        var listener = new ContinuousTestingSharedStateListener();
        support.addListener(listener);
        listener.testsEnabled();
        return listener;
    }

    private static TestRunResults results(long runId) {
        return new TestRunResults(runId, null, true, 0, 0, Map.of());
    }
}
