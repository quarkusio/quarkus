package io.quarkus.grpc.examples.hello;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;

import io.grpc.reflection.v1.MutinyServerReflectionGrpc;
import io.grpc.reflection.v1.ServerReflectionRequest;
import io.grpc.reflection.v1.ServerReflectionResponse;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.mutiny.Multi;

/**
 * The reflection service serves the comments of the application's own protos, taken from the descriptor set written by
 * the code generation.
 */
@QuarkusTest
public class ReflectionSourceInfoTest {

    @GrpcClient("reflection")
    MutinyServerReflectionGrpc.MutinyServerReflectionStub reflection;

    @Test
    public void servesTheComments() throws Exception {
        ServerReflectionRequest request = ServerReflectionRequest.newBuilder().setHost("localhost")
                .setFileContainingSymbol("helloworld.Greeter").build();
        ServerReflectionResponse response = reflection.serverReflectionInfo(Multi.createFrom().item(request))
                .collect().first().await().atMost(Duration.ofSeconds(10));
        FileDescriptorProto file = FileDescriptorProto
                .parseFrom(response.getFileDescriptorResponse().getFileDescriptorProto(0));

        assertThat(file.getName()).isEqualTo("helloworld.proto");
        assertThat(file.getSourceCodeInfo().getLocationList())
                .extracting(location -> location.getLeadingComments())
                .contains(" Greets people by name.\n", " Returns a greeting for the given name.\n",
                        " The name of the person to greet.\n");
    }
}
