package io.quarkus.jaxrs.client.reactive.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.ws.rs.client.InvocationCallback;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.jaxrs.client.reactive.runtime.JaxrsClientReactiveRecorder;
import io.quarkus.test.QuarkusExtensionTest;

public class InvocationCallbackGenericTypeTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(StringCallback.class));

    @Test
    public void testGenericTypeMapping() {
        assertThat(JaxrsClientReactiveRecorder.getGenericTypeMapping()).isNotNull();
        assertThat(JaxrsClientReactiveRecorder.getGenericTypeMapping().forInvocationCallback(StringCallback.class))
                .isEqualTo(String.class);
    }

    public static class StringCallback implements InvocationCallback<String> {

        @Override
        public void completed(String response) {
        }

        @Override
        public void failed(Throwable throwable) {
        }
    }
}
