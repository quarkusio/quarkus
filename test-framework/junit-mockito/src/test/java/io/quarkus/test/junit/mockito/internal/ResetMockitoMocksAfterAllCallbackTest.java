package io.quarkus.test.junit.mockito.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.exceptions.misusing.DisabledMockException;

import io.quarkus.test.junit.callback.QuarkusTestContext;

class ResetMockitoMocksAfterAllCallbackTest {

    @Test
    void clearsMocksOfAllInstancesOfTheTestClass() {
        SomeTest first = new SomeTest();
        SomeTest last = new SomeTest();
        OtherTest other = new OtherTest();
        Service firstMock = track(first);
        Service lastMock = track(last);
        Service otherMock = track(other);

        afterAll(last);

        assertThat(MockitoMocksTracker.TEST_TO_USED_MOCKS).containsOnlyKeys(other);
        assertThatThrownBy(firstMock::call).isInstanceOf(DisabledMockException.class);
        assertThatThrownBy(lastMock::call).isInstanceOf(DisabledMockException.class);
        assertThatCode(otherMock::call).doesNotThrowAnyException();

        afterAll(other);

        assertThat(MockitoMocksTracker.TEST_TO_USED_MOCKS).isEmpty();
    }

    private static Service track(Object testInstance) {
        Service mock = Mockito.mock(Service.class);
        MockitoMocksTracker.track(testInstance, mock, new Service());
        return mock;
    }

    private static void afterAll(Object testInstance) {
        new ResetMockitoMocksAfterAllCallback().afterAll(new QuarkusTestContext(testInstance, List.of(), null));
    }

    static class SomeTest {
    }

    static class OtherTest {
    }

    static class Service {

        void call() {
        }
    }
}
