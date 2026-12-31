package io.quarkus.grpc.server;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.ByteArrayAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;

import io.grpc.reflection.testing.MutinyReflectableServiceGrpc;
import io.grpc.reflection.testing.ReflectionTestDepthThreeProto;
import io.grpc.reflection.v1.MutinyServerReflectionGrpc;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * The reflection service serves the {@code .proto} comments of a descriptor set found at
 * {@code META-INF/grpc/descriptor_set.dsc}.
 */
public class GrpcReflectionSourceInfoTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest().setArchiveProducer(
            () -> ShrinkWrap.create(JavaArchive.class)
                    .addPackage(MutinyReflectableServiceGrpc.class.getPackage())
                    .addClasses(GrpcReflectionTest.MyReflectionService.class, SourceInfoTestSupport.class)
                    .addAsResource(new ByteArrayAsset(
                            SourceInfoTestSupport.descriptorSet(SourceInfoTestSupport.withComment(ReflectionTestDepthThreeProto
                                    .getDescriptor().toProto()))),
                            "META-INF/grpc/descriptor_set.dsc"))
            .setFlatClassPath(true)
            .withConfigurationResource("reflection-config.properties");

    @GrpcClient("reflection-service")
    MutinyServerReflectionGrpc.MutinyServerReflectionStub reflection;

    @Test
    public void servesTheComments() throws Exception {
        FileDescriptorProto file = SourceInfoTestSupport.fileByName(reflection, SourceInfoTestSupport.FILE);

        assertThat(file.getSourceCodeInfo().getLocationList())
                .anySatisfy(location -> assertThat(location.getLeadingComments()).isEqualTo(SourceInfoTestSupport.COMMENT));
        assertThat(file.toBuilder().clearSourceCodeInfo().build())
                .isEqualTo(ReflectionTestDepthThreeProto.getDescriptor().toProto());
    }
}
