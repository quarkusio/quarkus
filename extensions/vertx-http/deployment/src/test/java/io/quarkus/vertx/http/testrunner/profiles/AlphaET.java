package io.quarkus.vertx.http.testrunner.profiles;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class AlphaET {

    @Inject
    AlphaService service;

    @Test
    public void testName() {
        assertThat(service.name()).startsWith("alpha");
    }
}
