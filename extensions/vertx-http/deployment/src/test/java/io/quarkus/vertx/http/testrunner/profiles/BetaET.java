package io.quarkus.vertx.http.testrunner.profiles;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(BetaProfile.class)
public class BetaET {

    @Inject
    BetaService service;

    @Test
    public void testName() {
        assertThat(service.name()).isEqualTo("beta");
    }

    @RepeatedTest(2)
    public void testNameRepeatedly() {
        assertThat(service.name()).isEqualTo("beta");
    }
}
