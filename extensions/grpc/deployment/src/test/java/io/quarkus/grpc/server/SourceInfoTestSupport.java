package io.quarkus.grpc.server;

import java.time.Duration;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;

import io.grpc.reflection.v1.MutinyServerReflectionGrpc;
import io.grpc.reflection.v1.ServerReflectionRequest;
import io.grpc.reflection.v1.ServerReflectionResponse;
import io.smallrye.mutiny.Multi;

/** Builds commented descriptor sets and reads files through the reflection service. */
final class SourceInfoTestSupport {

    static final String FILE = "reflection/reflection_test_depth_three.proto";
    static final String COMMENT = " A message without any field.\n";

    private SourceInfoTestSupport() {
    }

    /** Adds a leading comment to the first message of the file, {@code EmptyMessage}. */
    static FileDescriptorProto withComment(FileDescriptorProto file) {
        return file.toBuilder().setSourceCodeInfo(SourceCodeInfo.newBuilder()
                .addLocation(SourceCodeInfo.Location.newBuilder()
                        .addPath(FileDescriptorProto.MESSAGE_TYPE_FIELD_NUMBER).addPath(0)
                        .addSpan(8).addSpan(0).addSpan(25)
                        .setLeadingComments(COMMENT)))
                .build();
    }

    static byte[] descriptorSet(FileDescriptorProto file) {
        return FileDescriptorSet.newBuilder().addFile(file).build().toByteArray();
    }

    static FileDescriptorProto fileByName(MutinyServerReflectionGrpc.MutinyServerReflectionStub reflection, String name)
            throws Exception {
        ServerReflectionRequest request = ServerReflectionRequest.newBuilder().setHost("localhost")
                .setFileByFilename(name).build();
        ServerReflectionResponse response = reflection.serverReflectionInfo(Multi.createFrom().item(request))
                .collect().first().await().atMost(Duration.ofSeconds(10));
        return FileDescriptorProto.parseFrom(response.getFileDescriptorResponse().getFileDescriptorProto(0));
    }
}
