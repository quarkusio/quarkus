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
 * A descriptor set whose schema differs from the generated classes (a stale set) is ignored: the reflection service
 * serves the generated descriptor, without comments.
 */
public class GrpcReflectionStaleSourceInfoTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest().setArchiveProducer(
            () -> ShrinkWrap.create(JavaArchive.class)
                    .addPackage(MutinyReflectableServiceGrpc.class.getPackage())
                    .addClasses(GrpcReflectionTest.MyReflectionService.class, SourceInfoTestSupport.class)
                    .addAsResource(new ByteArrayAsset(SourceInfoTestSupport.descriptorSet(stale())),
                            "META-INF/grpc/descriptor_set.dsc"))
            .setFlatClassPath(true)
            .withConfigurationResource("reflection-config.properties");

    @GrpcClient("reflection-service")
    MutinyServerReflectionGrpc.MutinyServerReflectionStub reflection;

    @Test
    public void ignoresAStaleSet() throws Exception {
        FileDescriptorProto file = SourceInfoTestSupport.fileByName(reflection, SourceInfoTestSupport.FILE);

        assertThat(file).isEqualTo(ReflectionTestDepthThreeProto.getDescriptor().toProto());
    }

    /** The commented file, with a message renamed: the schema no longer matches the generated classes. */
    static FileDescriptorProto stale() {
        FileDescriptorProto.Builder file = SourceInfoTestSupport
                .withComment(ReflectionTestDepthThreeProto.getDescriptor().toProto()).toBuilder();
        file.getMessageTypeBuilder(0).setName("RenamedMessage");
        return file.build();
    }
}
