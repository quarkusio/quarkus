package io.quarkus.grpc.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;

import io.grpc.reflection.testing.options.ReflectionTestCustomOptionsProto;

class GrpcReflectionSourceInfoProcessorTest {

    @Test
    void customOptionsCompareAsTheSameSchema() throws Exception {
        FileDescriptorProto generated = ReflectionTestCustomOptionsProto.getDescriptor().toProto();
        // what a descriptor set read from a jar looks like: parsed without an extension registry, with source info
        FileDescriptorProto fromSet = FileDescriptorProto.parseFrom(generated.toByteString()).toBuilder()
                .setSourceCodeInfo(SourceCodeInfo.newBuilder().addLocation(SourceCodeInfo.Location.newBuilder()
                        .addPath(FileDescriptorProto.SERVICE_FIELD_NUMBER).addPath(0)
                        .addSpan(1).addSpan(0).addSpan(10)
                        .setLeadingComments(" A service.\n")))
                .build();

        // the generated descriptor has the option resolved, the set has it as an unknown field
        assertThat(generated.getService(0).getMethod(0).getOptions().getUnknownFields().asMap()).isEmpty();
        assertThat(fromSet.getService(0).getMethod(0).getOptions().getUnknownFields().asMap()).containsKey(50001);

        assertThat(GrpcReflectionSourceInfoProcessor.sameSchema(fromSet, generated)).isTrue();
    }

    @Test
    void aDifferentSchemaDoesNotMatch() throws Exception {
        FileDescriptorProto generated = ReflectionTestCustomOptionsProto.getDescriptor().toProto();
        FileDescriptorProto renamed = generated.toBuilder()
                .setMessageType(0, generated.getMessageType(0).toBuilder().setName("Renamed")).build();

        assertThat(GrpcReflectionSourceInfoProcessor.sameSchema(renamed, generated)).isFalse();
    }
}
