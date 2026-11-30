package io.quarkus.resteasy.reactive.qute.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

public class RenderedTemplateTest {

    @Test
    public void testToStringSeesLaterWrites() {
        RenderedTemplate rendered = new RenderedTemplate();
        rendered.write("Čau");
        assertThat(rendered.toString()).isEqualTo("Čau");
        rendered.write(", Čolek".getBytes(StandardCharsets.UTF_8));
        assertThat(rendered.toString()).isEqualTo("Čau, Čolek");
        assertThat(rendered.length()).isEqualTo(10);
    }
}
