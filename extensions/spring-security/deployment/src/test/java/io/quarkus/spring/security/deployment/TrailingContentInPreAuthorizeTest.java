package io.quarkus.spring.security.deployment;

import jakarta.enterprise.context.ApplicationScoped;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.security.access.prepost.PreAuthorize;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Nothing may follow the closing parenthesis of a function call: the build must fail instead of silently ignoring it.
 */
public class TrailingContentInPreAuthorizeTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(BeanWithTrailingContent.class))
            .setExpectedException(IllegalArgumentException.class);

    @Test
    public void shouldNotBeCalled() {
        Assertions.fail();
    }

    @ApplicationScoped
    static class BeanWithTrailingContent {

        @PreAuthorize("hasRole('user') & hasRole('admin')")
        public String getData() {
            return "data";
        }
    }
}
