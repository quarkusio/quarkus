package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.test.QuarkusProdModeTest;

public class ZstdNativeModeTest {

    @RegisterExtension
    static final QuarkusProdModeTest config = new QuarkusProdModeTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.native.enabled", "true")
            .overrideConfigKey("quarkus.native.sources-only", "true")
            .overrideConfigKey("quarkus.http.enable-compression", "true")
            .overrideConfigKey("quarkus.http.compressors", "zstd,gzip")
            .assertBuildException(t -> assertThat(t).rootCause()
                    .hasMessageContaining("quarkus.http.compressors")
                    .hasMessageContaining("Zstandard compression is not supported in native mode")
                    // The production build loads ConfigurationException in a separate class loader.
                    .extracting(cause -> cause.getClass().getName())
                    .isEqualTo(ConfigurationException.class.getName()));

    @Test
    public void rejectsZstdCompressionInNativeMode() {
        fail("The build should have failed");
    }
}
