package io.quarkus.funqy.test;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.util.ExceptionUtil;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Testing that an application without a function fails with a clear message.
 */
public class NoFunctionTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(Item.class))
            .assertException(t -> assertThat(ExceptionUtil.getRootCause(t))
                    .hasMessage("There are no functions to process lambda"));

    @Test
    public void test() {
        Assertions.fail();
    }
}
