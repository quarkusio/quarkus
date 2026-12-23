package io.quarkus.grpc.deployment;

import java.lang.annotation.Annotation;
import java.util.Set;
import java.util.function.BiFunction;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.DotName;

import io.grpc.BindableService;
import io.grpc.Channel;
import io.grpc.ClientInterceptor;
import io.grpc.ServerInterceptor;
import io.grpc.stub.AbstractBlockingStub;
import io.grpc.stub.AbstractStub;
import io.quarkus.arc.SyntheticCreationalContext;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.quarkus.grpc.GlobalInterceptor;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.grpc.GrpcService;
import io.quarkus.grpc.MutinyBean;
import io.quarkus.grpc.MutinyClient;
import io.quarkus.grpc.MutinyGrpc;
import io.quarkus.grpc.MutinyService;
import io.quarkus.grpc.MutinyStub;
import io.quarkus.grpc.RegisterClientInterceptor;
import io.quarkus.grpc.RegisterInterceptor;
import io.quarkus.grpc.RegisterInterceptors;
import io.quarkus.grpc.api.ChannelBuilderCustomizer;
import io.quarkus.grpc.api.ServerBuilderCustomizer;
import io.quarkus.grpc.runtime.supports.Channels;
import io.quarkus.grpc.runtime.supports.GrpcClientConfigProvider;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.common.annotation.NonBlocking;
import io.smallrye.common.annotation.RunOnVirtualThread;

public class GrpcDotNames {

    public static final DotName BINDABLE_SERVICE = DotName.createSimple(BindableService.class.getName());
    public static final DotName CHANNEL = DotName.createSimple(Channel.class.getName());
    public static final DotName GRPC_CLIENT = DotName.createSimple(GrpcClient.class.getName());
    public static final DotName GRPC_SERVICE = DotName.createSimple(GrpcService.class.getName());

    public static final DotName BLOCKING = DotName.createSimple(Blocking.class.getName());
    public static final DotName NON_BLOCKING = DotName.createSimple(NonBlocking.class.getName());
    public static final DotName RUN_ON_VIRTUAL_THREAD = DotName.createSimple(RunOnVirtualThread.class.getName());
    public static final DotName TRANSACTIONAL = DotName.createSimple("jakarta.transaction.Transactional");

    public static final DotName ABSTRACT_BLOCKING_STUB = DotName.createSimple(AbstractBlockingStub.class.getName());
    public static final DotName MUTINY_STUB = DotName.createSimple(MutinyStub.class.getName());
    public static final DotName MUTINY_GRPC = DotName.createSimple(MutinyGrpc.class.getName());
    public static final DotName MUTINY_CLIENT = DotName.createSimple(MutinyClient.class.getName());
    public static final DotName MUTINY_BEAN = DotName.createSimple(MutinyBean.class.getName());
    public static final DotName MUTINY_SERVICE = DotName.createSimple(MutinyService.class.getName());

    public static final DotName GLOBAL_INTERCEPTOR = DotName.createSimple(GlobalInterceptor.class.getName());
    public static final DotName REGISTER_INTERCEPTOR = DotName.createSimple(RegisterInterceptor.class.getName());
    public static final DotName REGISTER_INTERCEPTORS = DotName.createSimple(RegisterInterceptors.class.getName());
    public static final DotName SERVER_INTERCEPTOR = DotName.createSimple(ServerInterceptor.class.getName());
    public static final DotName REGISTER_CLIENT_INTERCEPTOR = DotName.createSimple(RegisterClientInterceptor.class.getName());
    public static final DotName REGISTER_CLIENT_INTERCEPTOR_LIST = DotName
            .createSimple(RegisterClientInterceptor.List.class.getName());
    public static final DotName CLIENT_INTERCEPTOR = DotName.createSimple(ClientInterceptor.class.getName());

    public static final DotName CHANNEL_BUILDER_CUSTOMIZER = DotName.createSimple(ChannelBuilderCustomizer.class.getName());
    public static final DotName SERVER_BUILDER_CUSTOMIZER = DotName.createSimple(ServerBuilderCustomizer.class.getName());

    static final MethodDesc CREATE_CHANNEL_METHOD = MethodDesc.of(Channels.class, "createChannel",
            Channel.class, String.class, Set.class);
    static final MethodDesc GET_INJECTED_REFERENCE = MethodDesc.of(SyntheticCreationalContext.class,
            "getInjectedReference", Object.class, Class.class, Annotation[].class);
    static final MethodDesc GRPC_CLIENT_LITERAL_OF = MethodDesc.of(GrpcClient.Literal.class, "of",
            GrpcClient.Literal.class, String.class);
    static final MethodDesc REGISTER_CLIENT_INTERCEPTOR_LITERAL_OF = MethodDesc.of(
            RegisterClientInterceptor.Literal.class, "of", RegisterClientInterceptor.Literal.class, Class.class);

    static final MethodDesc CONFIGURE_STUB = MethodDesc.of(GrpcClientConfigProvider.class, "configureStub",
            AbstractStub.class, String.class, AbstractStub.class);
    static final MethodDesc ADD_BLOCKING_CLIENT_INTERCEPTOR = MethodDesc.of(GrpcClientConfigProvider.class,
            "addBlockingClientInterceptor", AbstractStub.class, AbstractStub.class);
    static final MethodDesc GET_STUB_CONFIGURATOR = MethodDesc.of(GrpcClientConfigProvider.class, "getStubConfigurator",
            BiFunction.class);

    static boolean isGrpcClient(AnnotationInstance instance) {
        return instance.name().equals(GRPC_CLIENT);
    }

    static final DotName TRANSCODING_SERVICE_METHOD = DotName
            .createSimple("io.vertx.grpc.transcoding.TranscodingServiceMethod");

}
