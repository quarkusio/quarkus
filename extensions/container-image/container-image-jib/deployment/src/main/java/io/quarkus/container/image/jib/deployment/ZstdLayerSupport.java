package io.quarkus.container.image.jib.deployment;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import org.apache.commons.compress.compressors.CompressorException;

/**
 * Jib decompresses base image layers with Commons Compress when it stores them in its cache. Commons Compress can only
 * decompress zstd layers if the JNI library {@code com.github.luben:zstd-jni} is on the classpath, and its error does not
 * tell the user how to fix the build.
 */
final class ZstdLayerSupport {

    private ZstdLayerSupport() {
    }

    static boolean isMissingZstdSupport(Throwable throwable) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable t = throwable; t != null && seen.add(t); t = t.getCause()) {
            if (t instanceof CompressorException && t.getMessage() != null && t.getMessage().contains("Zstandard")) {
                return true;
            }
        }
        return false;
    }

    static String errorMessage(String baseImage) {
        return "Unable to create container image: the layers of the base image '" + baseImage
                + "' are compressed with zstd. Jib can only decompress them when the Zstd JNI library"
                + " (com.github.luben:zstd-jni) is available to the build. To fix this, do one of the following:"
                + System.lineSeparator()
                + "  - add 'com.github.luben:zstd-jni' as a dependency of the quarkus-maven-plugin with Maven,"
                + " or to the buildscript classpath with Gradle,"
                + System.lineSeparator()
                + "  - use a base image with gzip compressed layers."
                + System.lineSeparator()
                + "See https://quarkus.io/guides/container-image#jib-zstd-layers for details.";
    }
}
