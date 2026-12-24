package io.quarkus.spring.security.deployment;

import jakarta.enterprise.context.ApplicationScoped;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.security.access.prepost.PreAuthorize;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * The '!' operator is not supported: the build must fail instead of silently ignoring the negated expression.
 */
public class UnsupportedNotOperatorInPreAuthorizeTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(BeanWithNotOperator.class))
            .setExpectedException(IllegalArgumentException.class);

    @Test
    public void shouldNotBeCalled() {
        Assertions.fail();
    }

    @ApplicationScoped
    static class BeanWithNotOperator {

        @PreAuthorize("hasAnyRole('user', 'admin') and !hasRole('banned')")
        public String getData() {
            return "data";
        }
    }
}
