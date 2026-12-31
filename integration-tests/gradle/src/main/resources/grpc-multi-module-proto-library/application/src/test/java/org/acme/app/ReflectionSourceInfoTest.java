package org.acme.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;

import io.grpc.reflection.v1.MutinyServerReflectionGrpc;
import io.grpc.reflection.v1.ServerReflectionRequest;
import io.grpc.reflection.v1.ServerReflectionResponse;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.mutiny.Multi;

/**
 * The reflection service serves the comments of the protos of the model library, taken from the descriptor set the
 * library ships.
 */
@QuarkusTest
public class ReflectionSourceInfoTest {

    @GrpcClient("reflection")
    MutinyServerReflectionGrpc.MutinyServerReflectionStub reflection;

    @Test
    public void servesTheCommentsOfTheModelLibrary() throws Exception {
        ServerReflectionRequest request = ServerReflectionRequest.newBuilder().setHost("localhost")
                .setFileContainingSymbol("hello.Greeter").build();
        ServerReflectionResponse response = reflection.serverReflectionInfo(Multi.createFrom().item(request))
                .collect().first().await().atMost(Duration.ofSeconds(10));
        FileDescriptorProto file = FileDescriptorProto
                .parseFrom(response.getFileDescriptorResponse().getFileDescriptorProto(0));

        assertEquals("hello.proto", file.getName());
        List<String> comments = file.getSourceCodeInfo().getLocationList().stream()
                .map(location -> location.getLeadingComments()).toList();
        assertTrue(comments.containsAll(List.of(" Greets people by name.\n", " Returns a greeting for the given name.\n",
                " The name of the person to greet.\n")), () -> "Comments served: " + comments);
    }
}
