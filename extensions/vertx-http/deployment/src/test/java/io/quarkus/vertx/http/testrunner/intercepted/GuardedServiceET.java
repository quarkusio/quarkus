package io.quarkus.vertx.http.testrunner.intercepted;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class GuardedServiceET {

    @Inject
    GuardedService service;

    @Test
    public void testCallIsRejected() {
        assertThatThrownBy(() -> service.call()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    public void testCallThroughMethodReferenceIsRejected() {
        assertThatThrownBy(service::call).isInstanceOf(IllegalStateException.class);
    }
}
