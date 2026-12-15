package io.quarkus.grpc.reflection.service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;

/**
 * The file descriptors with their source info (the {@code .proto} comments), prepared at build time from the
 * descriptor sets found on the classpath. The generated classes embed their descriptors without source info, so
 * without these the reflection service cannot serve the comments.
 */
public final class SourceInfoDescriptors {

    /** The resource the build step generates: a {@link FileDescriptorSet} of the files with source info. */
    public static final String RESOURCE = "META-INF/quarkus-grpc-reflection/descriptor_set.dsc";

    private static final Logger LOGGER = Logger.getLogger(SourceInfoDescriptors.class.getName());

    private SourceInfoDescriptors() {
    }

    /** Reads {@link #RESOURCE}; returns an empty map when there is none. */
    public static Map<String, FileDescriptorProto> load() {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = SourceInfoDescriptors.class.getClassLoader();
        }
        try (InputStream in = classLoader.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return Collections.emptyMap();
            }
            Map<String, FileDescriptorProto> byName = new HashMap<>();
            for (FileDescriptorProto file : FileDescriptorSet.parseFrom(in).getFileList()) {
                byName.put(file.getName(), file);
            }
            return Collections.unmodifiableMap(byName);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Cannot read " + RESOURCE + ", serving the descriptors without comments", e);
            return Collections.emptyMap();
        }
    }
}
