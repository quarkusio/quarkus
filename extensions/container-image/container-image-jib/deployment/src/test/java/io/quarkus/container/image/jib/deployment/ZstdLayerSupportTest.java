package io.quarkus.container.image.jib.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

import org.apache.commons.compress.compressors.CompressorException;
import org.apache.commons.compress.compressors.CompressorStreamFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class ZstdLayerSupportTest {

    private static final String BASE_IMAGE = "localhost:5000/jre:zstd";

    @Test
    void zstdLayerWithoutZstdJniFailsWithActionableMessage() {
        Exception failure = wrappedLikeJib(decompressZstdLikeJib());

        RuntimeException result = JibProcessor.containerizationFailure(failure, BASE_IMAGE);

        assertThat(result).hasMessageContainingAll(
                "the layers of the base image 'localhost:5000/jre:zstd' are compressed with zstd",
                "'com.github.luben:zstd-jni' as a dependency of the quarkus-maven-plugin",
                "buildscript classpath with Gradle",
                "gzip compressed layers",
                "https://quarkus.io/guides/container-image#jib-zstd-layers");
        assertThat(result.getMessage())
                .as("Jib copies zstd layers of a docker:// base image without decompressing them, which breaks the image")
                .doesNotContain("docker://");
        assertThat(result.getCause()).isSameAs(failure);
    }

    static Stream<Exception> otherFailures() {
        return Stream.of(
                new IOException("Socket closed"),
                wrappedLikeJib(new CompressorException("Could not create CompressorInputStream.")),
                wrappedLikeJib(new CompressorException("XZ compression is not available.")));
    }

    @ParameterizedTest
    @MethodSource("otherFailures")
    void otherFailuresKeepGenericMessage(Exception failure) {
        RuntimeException result = JibProcessor.containerizationFailure(failure, BASE_IMAGE);

        assertThat(result).hasMessage("Unable to create container image");
        assertThat(result.getCause()).isSameAs(failure);
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void cyclicCauseChainKeepsGenericMessage() {
        IOException first = new IOException("first");
        first.initCause(new IOException("second", first));

        assertThat(JibProcessor.containerizationFailure(first, BASE_IMAGE))
                .hasMessage("Unable to create container image");
    }

    /**
     * Reads a zstd frame the way Jib reads a base image layer (CacheStorageWriter#getDiffIdByDecompressingFile), so the
     * test fails if Commons Compress changes the error it throws.
     */
    private static CompressorException decompressZstdLikeJib() {
        byte[] zstdFrame = { 0x28, (byte) 0xB5, 0x2F, (byte) 0xFD, 0x20, 0x00, 0x01, 0x00, 0x00 };
        Throwable failure = catchThrowable(() -> new CompressorStreamFactory(true)
                .createCompressorInputStream(new BufferedInputStream(new ByteArrayInputStream(zstdFrame))));
        assertThat(failure)
                .as("zstd-jni must not be on the test classpath")
                .isInstanceOf(CompressorException.class);
        return (CompressorException) failure;
    }

    private static Exception wrappedLikeJib(CompressorException cause) {
        return new ExecutionException(new IOException(cause));
    }
}
