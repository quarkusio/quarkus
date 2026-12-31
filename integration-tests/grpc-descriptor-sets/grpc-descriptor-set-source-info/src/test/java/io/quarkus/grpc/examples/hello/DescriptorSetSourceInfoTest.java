package io.quarkus.grpc.examples.hello;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;

/**
 * With {@code quarkus.generate-code.grpc.descriptor-set.include-source-info}, the generated descriptor set keeps the
 * comments of the {@code .proto} files.
 */
public class DescriptorSetSourceInfoTest {

    @Test
    public void descriptorSetHasSourceInfo() throws Exception {
        Path set = Path.of(System.getProperty("build.dir")).resolve("generated-sources/grpc/descriptor_set.dsc");

        FileDescriptorProto file;
        try (InputStream in = Files.newInputStream(set)) {
            file = FileDescriptorSet.parseFrom(in).getFile(0);
        }
        assertThat(file.getName()).isEqualTo("helloworld.proto");
        assertThat(file.getSourceCodeInfo().getLocationList())
                .anySatisfy(location -> assertThat(location.getLeadingComments()).isEqualTo(" Greets people by name.\n"));
    }
}
