package io.quarkus.grpc.deployment;

import static io.quarkus.deployment.Feature.GRPC_CLIENT;
import static io.quarkus.grpc.deployment.GrpcDotNames.ADD_BLOCKING_CLIENT_INTERCEPTOR;
import static io.quarkus.grpc.deployment.GrpcDotNames.CONFIGURE_STUB;
import static io.quarkus.grpc.deployment.GrpcDotNames.CREATE_CHANNEL_METHOD;
import static io.quarkus.grpc.deployment.GrpcDotNames.GET_INJECTED_REFERENCE;
import static io.quarkus.grpc.deployment.GrpcDotNames.GRPC_CLIENT_LITERAL_OF;
import static io.quarkus.grpc.deployment.GrpcDotNames.REGISTER_CLIENT_INTERCEPTOR_LITERAL_OF;
import static io.quarkus.grpc.deployment.GrpcInterceptors.MICROMETER_INTERCEPTORS;
import static io.quarkus.grpc.deployment.ResourceRegistrationUtils.registerResourcesForProperties;
import static org.jboss.jandex.gizmo2.Jandex2Gizmo.classDescOf;

import java.lang.annotation.Annotation;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.inject.Singleton;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationTarget.Kind;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.FieldInfo;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.MethodParameterInfo;
import org.jboss.jandex.Type;
import org.jboss.logging.Logger;

import io.grpc.Channel;
import io.grpc.LoadBalancerRegistry;
import io.grpc.NameResolverRegistry;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.BeanArchiveIndexBuildItem;
import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.deployment.InjectionPointTransformerBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem.ExtendedBeanConfigurator;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.processor.Annotations;
import io.quarkus.arc.processor.DotNames;
import io.quarkus.arc.processor.InjectionPointInfo;
import io.quarkus.arc.processor.InjectionPointsTransformer;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.LocalVar;
import io.quarkus.gizmo2.Reflection2Gizmo;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.desc.ClassMethodDesc;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.grpc.MutinyClient;
import io.quarkus.grpc.RegisterClientInterceptor;
import io.quarkus.grpc.deployment.GrpcClientBuildItem.ClientInfo;
import io.quarkus.grpc.deployment.GrpcClientBuildItem.ClientType;
import io.quarkus.grpc.runtime.ClientInterceptorStorage;
import io.quarkus.grpc.runtime.GrpcClientInterceptorContainer;
import io.quarkus.grpc.runtime.config.GrpcClientBuildTimeConfig;
import io.quarkus.grpc.runtime.stork.GrpcLoadBalancerProvider;
import io.quarkus.grpc.runtime.stork.GrpcStorkServiceDiscovery;
import io.quarkus.grpc.runtime.stork.VertxStorkMeasuringGrpcInterceptor;
import io.quarkus.grpc.runtime.supports.Channels;
import io.quarkus.grpc.runtime.supports.GrpcClientConfigProvider;
import io.quarkus.grpc.runtime.supports.IOThreadClientInterceptor;
import io.smallrye.config.Config;

public class GrpcClientProcessor {

    private static final Logger LOGGER = Logger.getLogger(GrpcClientProcessor.class.getName());

    private static final String SSL_PREFIX = "quarkus\\.grpc\\.clients\\..*.ssl\\.";
    private static final Pattern KEY_PATTERN = Pattern.compile(SSL_PREFIX + "key");
    private static final Pattern CERTIFICATE_PATTERN = Pattern.compile(SSL_PREFIX + "certificate");
    private static final Pattern TRUST_STORE_PATTERN = Pattern.compile(SSL_PREFIX + "trust-store");

    @BuildStep
    void registerBeans(BuildProducer<AdditionalBeanBuildItem> beans) {
        // @GrpcClient is a CDI qualifier
        beans.produce(new AdditionalBeanBuildItem(GrpcClient.class, RegisterClientInterceptor.class));
        beans.produce(AdditionalBeanBuildItem.builder().setUnremovable().addBeanClasses(GrpcClientConfigProvider.class,
                GrpcClientInterceptorContainer.class, IOThreadClientInterceptor.class).build());
        beans.produce(new AdditionalBeanBuildItem(Channels.class));
    }

    @BuildStep
    void registerStorkInterceptor(BuildProducer<AdditionalBeanBuildItem> beans) {
        beans.produce(new AdditionalBeanBuildItem(VertxStorkMeasuringGrpcInterceptor.class));
    }

    @BuildStep
    void setUpStork(ServiceRegistrar serviceRegistrar, GrpcClientBuildTimeConfig config) {
        boolean proactiveConnections = config.storkProactiveConnections();
        serviceRegistrar.forService("io.quarkus.grpc.stork-providers")
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> {
                    NameResolverRegistry.getDefaultRegistry().register(new GrpcStorkServiceDiscovery());
                    LoadBalancerRegistry.getDefaultRegistry().register(new GrpcLoadBalancerProvider(proactiveConnections));
                });
    }

    @BuildStep
    FeatureBuildItem grpcClientFeature() {
        return new FeatureBuildItem(GRPC_CLIENT);
    }

    @BuildStep
    void discoverInjectedClients(BeanDiscoveryFinishedBuildItem beanDiscovery,
            BuildProducer<GrpcClientBuildItem> clients,
            CombinedIndexBuildItem index) {

        Map<String, GrpcClientBuildItem> items = new HashMap<>();

        // Collect a map of service interface name to the generated client class
        Map<DotName, DotName> generatedClients = new HashMap<>();
        for (ClassInfo generatedClient : index.getIndex().getKnownDirectImplementors(GrpcDotNames.MUTINY_CLIENT)) {
            // Mutiny client implements MutinyClient and the service interface
            DotName serviceInterface = null;
            for (DotName name : generatedClient.interfaceNames()) {
                if (!name.equals(GrpcDotNames.MUTINY_CLIENT)) {
                    serviceInterface = name;
                    break;
                }
            }
            if (serviceInterface == null) {
                throw new IllegalStateException(
                        "Unable to derive the service interface for the generated Mutiny client: " + generatedClient);
            }
            generatedClients.put(serviceInterface, generatedClient.name());
        }

        for (InjectionPointInfo injectionPoint : beanDiscovery.getInjectionPoints()) {
            AnnotationInstance clientAnnotation = injectionPoint.getRequiredQualifier(GrpcDotNames.GRPC_CLIENT);
            if (clientAnnotation == null) {
                continue;
            }
            Set<String> registeredInterceptors = getRegisteredInterceptors(injectionPoint);

            String clientName;
            AnnotationValue clientNameValue = clientAnnotation.value();
            if (clientNameValue == null || clientNameValue.asString().equals(GrpcClient.ELEMENT_NAME)) {
                // Determine the service name from the annotated element
                if (clientAnnotation.target().kind() == Kind.FIELD) {
                    clientName = clientAnnotation.target().asField().name();
                } else if (clientAnnotation.target().kind() == Kind.METHOD_PARAMETER) {
                    MethodParameterInfo param = clientAnnotation.target().asMethodParameter();
                    clientName = param.method().parameterName(param.position());
                    if (clientName == null) {
                        throw new DeploymentException("Unable to determine the client name from the parameter at position "
                                + param.position()
                                + " in method "
                                + param.method().declaringClass().name() + "#" + param.method().name()
                                + "() - compile the class with debug info enabled (-g) or parameter names recorded (-parameters), or use GrpcClient#value() to specify the service name");
                    }
                } else {
                    // This should never happen because @GrpcClient has @Target({ FIELD, PARAMETER })
                    throw new IllegalStateException(clientAnnotation + " may not be declared at " + clientAnnotation.target());
                }
            } else {
                clientName = clientNameValue.asString();
            }

            if (clientName.trim().isEmpty()) {
                throw new DeploymentException(
                        "Invalid @GrpcClient `" + injectionPoint.getTargetInfo() + "` - client name cannot be empty");
            }

            GrpcClientBuildItem item;
            if (items.containsKey(clientName)) {
                item = items.get(clientName);
            } else {
                item = new GrpcClientBuildItem(clientName);
                items.put(clientName, item);
            }

            Type injectionType = injectionPoint.getRequiredType();
            if (injectionType.name().equals(GrpcDotNames.CHANNEL)) {
                item.addClient(new ClientInfo(GrpcDotNames.CHANNEL, ClientType.CHANNEL, registeredInterceptors));
                continue;
            }

            // Clients supported: blocking stubs, Mutiny stubs, Mutiny client implementing the service interface
            // The required type must have AbstractBlockingStub, MutinyStub or MutinyService in the hierarchy
            // Note that we must use the computing index because the generated stubs don't need to be part of the app index
            Set<DotName> rawTypes = getRawTypeClosure(index.getComputingIndex().getClassByName(injectionType.name()),
                    index.getComputingIndex());

            if (rawTypes.contains(GrpcDotNames.ABSTRACT_BLOCKING_STUB)) {
                item.addClient(new ClientInfo(injectionType.name(), ClientType.BLOCKING_STUB, registeredInterceptors), true);
            } else if (rawTypes.contains(GrpcDotNames.MUTINY_STUB)) {
                item.addClient(new ClientInfo(injectionType.name(), ClientType.MUTINY_STUB, registeredInterceptors), true);
            } else if (rawTypes.contains(GrpcDotNames.MUTINY_SERVICE)) {
                DotName generatedClient = generatedClients.get(injectionType.name());
                if (generatedClient == null) {
                    throw invalidInjectionPoint(injectionPoint);
                }
                item.addClient(new ClientInfo(injectionType.name(), ClientType.MUTINY_CLIENT,
                        generatedClient, registeredInterceptors), true);
            } else {
                throw invalidInjectionPoint(injectionPoint);
            }
        }

        if (!items.isEmpty()) {
            for (GrpcClientBuildItem item : items.values()) {
                clients.produce(item);
                LOGGER.debugf("Detected client associated with the '%s' configuration prefix", item.getClientName());
            }

        }
    }

    @BuildStep
    public void generateGrpcClientProducers(List<GrpcClientBuildItem> clients,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeans) {

        // squash all GrpcClientBuildItem's ClientInfo(s) per clientName
        // so any extension could add own GrpcClientBuildItem(s) as well
        Map<String, Set<ClientInfo>> clientsMap = new HashMap<>();
        for (GrpcClientBuildItem client : clients) {
            Set<ClientInfo> infos = clientsMap.computeIfAbsent(client.getClientName(), cn -> new HashSet<>());
            infos.addAll(client.getClients());
        }

        for (Map.Entry<String, Set<ClientInfo>> entry : clientsMap.entrySet()) {
            String clientName = entry.getKey();
            for (ClientInfo clientInfo : entry.getValue()) {
                if (clientInfo.type == ClientType.CHANNEL) {
                    // channel

                    ExtendedBeanConfigurator configurator = SyntheticBeanBuildItem.configure(GrpcDotNames.CHANNEL)
                            .addQualifier().annotation(GrpcDotNames.GRPC_CLIENT).addValue("value", clientName)
                            .done()
                            .scope(Singleton.class)
                            .unremovable()
                            .forceApplicationClass()
                            .addInjectionPoint(ClassType.create(Channels.class))
                            .creator(cg -> GrpcClientProcessor.this.generateChannelProducer(cg.createMethod(),
                                    cg.syntheticCreationalContext(), clientName, clientInfo))
                            .destroyer(Channels.ChannelDestroyer.class);
                    if (!clientInfo.interceptors.isEmpty()) {
                        for (String interceptorClass : clientInfo.interceptors) {
                            configurator.addQualifier(AnnotationInstance.builder(GrpcDotNames.REGISTER_CLIENT_INTERCEPTOR)
                                    .value(ClassType.create(interceptorClass))
                                    .build());
                        }
                    }
                    syntheticBeans.produce(configurator.done());
                } else {
                    // blocking stub, mutiny stub, mutiny client
                    ExtendedBeanConfigurator configurator = SyntheticBeanBuildItem.configure(clientInfo.className)
                            .addQualifier().annotation(GrpcDotNames.GRPC_CLIENT).addValue("value", clientName).done()
                            // Only the mutiny client can use the Application scope, the others are "final" and so need Singleton.
                            // Using @ApplicationScoped allows the usage of @InjectMock
                            .scope(clientInfo.type == ClientType.MUTINY_CLIENT ? ApplicationScoped.class : Singleton.class)
                            .unremovable()
                            .forceApplicationClass()
                            .addType(MutinyClient.class)
                            .addInjectionPoint(ClassType.create(GrpcDotNames.CHANNEL),
                                    channelQualifiers(clientName, clientInfo))
                            .addInjectionPoint(ClassType.create(GrpcClientConfigProvider.class))
                            .creator(cg -> GrpcClientProcessor.this.generateClientProducer(cg.createMethod(),
                                    cg.syntheticCreationalContext(), clientName, clientInfo));
                    if (!clientInfo.interceptors.isEmpty()) {
                        for (String interceptorClass : clientInfo.interceptors) {
                            configurator.addQualifier(AnnotationInstance.builder(GrpcDotNames.REGISTER_CLIENT_INTERCEPTOR)
                                    .value(ClassType.create(interceptorClass))
                                    .build());
                        }
                    }
                    syntheticBeans.produce(configurator.done());
                }
            }
        }
    }

    @BuildStep
    void registerSslResources(BuildProducer<NativeImageResourceBuildItem> resourceBuildItem) {
        registerResourcesForProperties(Config.get(), resourceBuildItem, TRUST_STORE_PATTERN, CERTIFICATE_PATTERN, KEY_PATTERN);
    }

    @BuildStep
    void runtimeInitialize(BuildProducer<RuntimeInitializedClassBuildItem> producer) {
        // io.grpc.internal.RetriableStream uses j.u.Random, so needs to be runtime-initialized
        producer.produce(new RuntimeInitializedClassBuildItem("io.grpc.internal.RetriableStream"));
    }

    @BuildStep
    public void validateInjectedServiceInterfaces(CombinedIndexBuildItem index,
            // Dummy producer - this build step needs to be executed before the CDI container is initialized
            BuildProducer<UnremovableBeanBuildItem> dummy) {
        // Attempt to detect wrong service interface injection points
        // Note that we cannot use injection points metadata because the build can fail with unsatisfied dependency before
        Set<DotName> serviceInterfaces = new HashSet<>();
        for (ClassInfo serviceInterface : index.getIndex().getKnownDirectImplementors(GrpcDotNames.MUTINY_SERVICE)) {
            serviceInterfaces.add(serviceInterface.name());
        }

        for (AnnotationInstance injectAnnotation : index.getIndex().getAnnotations(DotNames.INJECT)) {
            if (injectAnnotation.target().kind() == Kind.FIELD) {
                FieldInfo field = injectAnnotation.target().asField();
                if (serviceInterfaces.contains(field.type().name()) && field.annotations().size() == 1) {
                    // e.g. @Inject Greeter
                    throw new IllegalStateException("A gRPC service injection is missing the @GrpcClient qualifier: "
                            + field.declaringClass().name() + "#" + field.name());
                }
            } else if (injectAnnotation.target().kind() == Kind.METHOD) {
                // CDI initializer
                MethodInfo method = injectAnnotation.target().asMethod();
                short position = 0;
                for (Type param : method.parameterTypes()) {
                    position++;
                    if (serviceInterfaces.contains(param.name())) {
                        // e.g. @Inject void setGreeter(Greeter greeter)
                        Set<AnnotationInstance> annotations = new HashSet<>();
                        for (AnnotationInstance annotation : method.annotations()) {
                            if (annotation.target().kind() == Kind.METHOD_PARAMETER
                                    && annotation.target().asMethodParameter().position() == position) {
                                annotations.add(annotation);
                            }
                        }
                        if (annotations.size() > 1) {
                            throw new IllegalStateException("A gRPC service injection is missing the @GrpcClient qualifier: "
                                    + method.declaringClass().name() + "#" + method.name() + "()");
                        }
                    }
                }
            }
        }
    }

    @BuildStep
    InjectionPointTransformerBuildItem transformInjectionPoints() {
        return new InjectionPointTransformerBuildItem(new InjectionPointsTransformer() {

            @Override
            public void transform(TransformationContext ctx) {
                // If annotated with @GrpcClient and no explicit value is used, i.e. @GrpcClient(),
                // then we need to determine the service name from the annotated element and transform the injection point
                AnnotationInstance clientAnnotation = Annotations.find(ctx.getQualifiers(), GrpcDotNames.GRPC_CLIENT);
                if (clientAnnotation != null && clientAnnotation.value() == null) {
                    String clientName = null;
                    AnnotationTarget annotationTarget = ctx.getAnnotationTarget();
                    if (ctx.getAnnotationTarget().kind() == Kind.FIELD) {
                        clientName = clientAnnotation.target().asField().name();
                    } else if (annotationTarget.kind() == Kind.METHOD_PARAMETER) {
                        MethodParameterInfo param = clientAnnotation.target().asMethodParameter();
                        // We don't need to check if parameter names are recorded - that's validated elsewhere
                        clientName = param.method().parameterName(param.position());
                    }
                    if (clientName != null) {
                        ctx.transform().remove(GrpcDotNames::isGrpcClient)
                                .add(AnnotationInstance.builder(GrpcDotNames.GRPC_CLIENT).value(clientName).build())
                                .done();
                    }
                }
            }

            @Override
            public boolean appliesTo(Type requiredType) {
                return true;
            }

        });
    }

    @BuildStep
    SyntheticBeanBuildItem clientInterceptorStorage(ServiceRegistrar serviceRegistrar,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClassBuildItemBuildProducer,
            BeanArchiveIndexBuildItem beanArchiveIndex) {

        IndexView index = beanArchiveIndex.getIndex();
        GrpcInterceptors interceptors = GrpcInterceptors.gatherInterceptors(index,
                GrpcDotNames.CLIENT_INTERCEPTOR);

        // Let's gather all the non-abstract, non-global interceptors, from these we'll filter out ones used per-service ones
        // The rest, if anything stays, should be logged as problematic
        Set<String> superfluousInterceptors = new HashSet<>(interceptors.nonGlobalInterceptors);

        // Remove the metrics interceptors
        for (String MICROMETER_INTERCEPTOR : MICROMETER_INTERCEPTORS) {
            superfluousInterceptors.remove(MICROMETER_INTERCEPTOR);
        }

        List<AnnotationInstance> found = new ArrayList<>(index.getAnnotations(GrpcDotNames.REGISTER_CLIENT_INTERCEPTOR));
        for (AnnotationInstance annotation : index.getAnnotations(GrpcDotNames.REGISTER_CLIENT_INTERCEPTOR_LIST)) {
            for (AnnotationInstance nested : annotation.value().asNestedArray()) {
                found.add(AnnotationInstance.create(nested.name(), annotation.target(), nested.values()));
            }
        }
        for (AnnotationInstance annotation : found) {
            String interceptorClassName = annotation.value().asString();
            superfluousInterceptors.remove(interceptorClassName);
        }

        Set<Class<?>> perClientInterceptors = new LinkedHashSet<>();
        var sortedNonGlobalInterceptors = interceptors.nonGlobalInterceptors.stream().sorted().toList();
        for (String perClientInterceptor : sortedNonGlobalInterceptors) {
            reflectiveClassBuildItemBuildProducer
                    .produce(ReflectiveClassBuildItem.builder(perClientInterceptor).constructors(false).build());
            perClientInterceptors.add(GrpcInterceptors.loadInterceptorClass(perClientInterceptor));
        }
        Set<Class<?>> globalInterceptors = new LinkedHashSet<>();
        var sortedGlobalInterceptors = interceptors.globalInterceptors.stream().sorted().toList();
        for (String globalInterceptor : sortedGlobalInterceptors) {
            reflectiveClassBuildItemBuildProducer
                    .produce(ReflectiveClassBuildItem.builder(globalInterceptor).constructors(false).build());
            globalInterceptors.add(GrpcInterceptors.loadInterceptorClass(globalInterceptor));
        }

        // it's okay if this one is not used:
        superfluousInterceptors.remove(VertxStorkMeasuringGrpcInterceptor.class.getName());
        if (!superfluousInterceptors.isEmpty()) {
            LOGGER.warnf("At least one unused gRPC client interceptor found: %s. If they are meant to be used globally, " +
                    "annotate them with @GlobalInterceptor.", String.join(", ", superfluousInterceptors));
        }

        Set<Class<?>> capturedPerClientInterceptors = Set.copyOf(perClientInterceptors);
        Set<Class<?>> capturedGlobalInterceptors = Set.copyOf(globalInterceptors);
        serviceRegistrar.forService(ClientInterceptorStorage.class)
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> new ClientInterceptorStorage(capturedPerClientInterceptors, capturedGlobalInterceptors));

        return SyntheticBeanBuildItem.configure(ClientInterceptorStorage.class)
                .scope(Singleton.class)
                .unremovable()
                .serviceValue(ClientInterceptorStorage.class)
                .setRuntimeInit()
                .done();
    }

    @BuildStep
    UnremovableBeanBuildItem unremovableClientInterceptors() {
        return UnremovableBeanBuildItem.beanTypes(GrpcDotNames.CLIENT_INTERCEPTOR);
    }

    @BuildStep
    UnremovableBeanBuildItem unremovableChannelBuilderCustomizers() {
        return UnremovableBeanBuildItem.beanTypes(GrpcDotNames.CHANNEL_BUILDER_CUSTOMIZER);
    }

    @BuildStep
    UnremovableBeanBuildItem unremovableServerBuilderCustomizers() {
        return UnremovableBeanBuildItem.beanTypes(GrpcDotNames.SERVER_BUILDER_CUSTOMIZER);
    }

    Set<String> getRegisteredInterceptors(InjectionPointInfo injectionPoint) {
        Set<AnnotationInstance> qualifiers = injectionPoint.getRequiredQualifiers();
        if (qualifiers.size() <= 1) {
            return Collections.emptySet();
        }
        Set<String> interceptors = new HashSet<>();
        for (AnnotationInstance qualifier : qualifiers) {
            if (qualifier.name().equals(GrpcDotNames.REGISTER_CLIENT_INTERCEPTOR)) {
                interceptors.add(qualifier.value().asClass().name().toString());
            }
        }
        return interceptors;
    }

    private DeploymentException invalidInjectionPoint(InjectionPointInfo injectionPoint) {
        return new DeploymentException(
                injectionPoint.getRequiredType() + " cannot be injected into " + injectionPoint.getTargetInfo()
                        + " - only Mutiny service interfaces, blocking stubs, reactive stubs based on Mutiny and io.grpc.Channel can be injected via @GrpcClient");
    }

    /**
     * The qualifiers of the {@link Channel} bean that backs the given client.
     */
    private static AnnotationInstance[] channelQualifiers(String clientName, ClientInfo clientInfo) {
        List<AnnotationInstance> qualifiers = new ArrayList<>();
        qualifiers.add(AnnotationInstance.builder(GrpcDotNames.GRPC_CLIENT).value(clientName).build());
        for (String interceptorClass : clientInfo.interceptors) {
            qualifiers.add(AnnotationInstance.builder(GrpcDotNames.REGISTER_CLIENT_INTERCEPTOR)
                    .value(ClassType.create(interceptorClass))
                    .build());
        }
        return qualifiers.toArray(new AnnotationInstance[0]);
    }

    /**
     * Generates the equivalent of:
     *
     * <pre>
     * return ctx.getInjectedReference(Channels.class).createChannel("hello", Set.of("org.acme.MyInterceptor"));
     * </pre>
     */
    private void generateChannelProducer(BlockCreator bc, Expr syntheticCreationalContext, String clientName,
            ClientInfo client) {
        Expr channels = bc.cast(bc.invokeInterface(GET_INJECTED_REFERENCE, syntheticCreationalContext,
                Const.of(Channels.class), bc.newArray(Annotation.class)), Channels.class);
        bc.return_(bc.invokeVirtual(CREATE_CHANNEL_METHOD, channels, Const.of(clientName),
                bc.setOf(client.interceptors.stream().toList(), Const::of)));
    }

    private static Set<DotName> getRawTypeClosure(ClassInfo classInfo, IndexView index) {
        Set<DotName> types = new HashSet<>();
        types.add(classInfo.name());
        // Interfaces
        for (DotName name : classInfo.interfaceNames()) {
            ClassInfo interfaceClassInfo = index.getClassByName(name);
            if (interfaceClassInfo != null) {
                types.addAll(getRawTypeClosure(interfaceClassInfo, index));
            } else {
                // Interface not found in the index
                types.add(name);
            }
        }
        // Superclass
        DotName superName = classInfo.superName();
        if (superName != null && !DotNames.OBJECT.equals(superName)) {
            ClassInfo superClassInfo = index.getClassByName(superName);
            if (superClassInfo != null) {
                types.addAll(getRawTypeClosure(superClassInfo, index));
            } else {
                // Superclass not found in the index
                types.add(superName);
            }
        }
        return types;
    }

    /**
     * Generates the equivalent of the following for a Mutiny client:
     *
     * <pre>
     * Channel channel = ctx.getInjectedReference(Channel.class, GrpcClient.Literal.of("hello"),
     *         RegisterClientInterceptor.Literal.of(MyInterceptor.class));
     * GrpcClientConfigProvider configProvider = ctx.getInjectedReference(GrpcClientConfigProvider.class);
     * return new HelloClient("hello", channel, configProvider.getStubConfigurator());
     * </pre>
     *
     * and of the following for a stub:
     *
     * <pre>
     * return GrpcClientConfigProvider.addBlockingClientInterceptor(
     *         configProvider.configureStub("hello", HelloGrpc.newBlockingStub(channel)));
     * </pre>
     */
    private void generateClientProducer(BlockCreator bc, Expr syntheticCreationalContext, String clientName,
            ClientInfo clientInfo) {
        Const name = Const.of(clientName);

        // First obtain the channel instance for the given service name
        List<Expr> channelQualifiers = new ArrayList<>();
        channelQualifiers.add(bc.invokeStatic(GRPC_CLIENT_LITERAL_OF, name));
        for (String interceptorClass : clientInfo.interceptors) {
            channelQualifiers.add(bc.invokeStatic(REGISTER_CLIENT_INTERCEPTOR_LITERAL_OF,
                    Const.of(ClassDesc.of(interceptorClass))));
        }
        LocalVar channel = bc.localVar("channel", bc.cast(bc.invokeInterface(GET_INJECTED_REFERENCE,
                syntheticCreationalContext, Const.of(Channel.class), bc.newArray(Annotation.class, channelQualifiers)),
                Channel.class));
        LocalVar configProvider = bc.localVar("configProvider", bc.cast(bc.invokeInterface(GET_INJECTED_REFERENCE,
                syntheticCreationalContext, Const.of(GrpcClientConfigProvider.class), bc.newArray(Annotation.class)),
                GrpcClientConfigProvider.class));

        Expr client;
        if (clientInfo.type == ClientType.MUTINY_CLIENT) {
            // Instantiate the client, e.g. new HealthClient(serviceName,channel,configProvider.getStubConfigurator())
            client = bc.new_(
                    ConstructorDesc.of(classDescOf(clientInfo.implName), String.class, Channel.class, BiFunction.class),
                    name, channel, bc.invokeVirtual(GrpcDotNames.GET_STUB_CONFIGURATOR, configProvider));
        } else {
            // Create the stub, e.g. newBlockingStub(channel)
            MethodDesc factoryMethod = ClassMethodDesc.of(convertToServiceName(clientInfo.className),
                    clientInfo.type.getFactoryMethodName(),
                    MethodTypeDesc.of(classDescOf(clientInfo.className), Reflection2Gizmo.classDescOf(Channel.class)));
            client = bc.invokeStatic(factoryMethod, channel);

            // If needed, modify the call options, e.g. stub = stub.withCompression("gzip")
            client = bc.invokeVirtual(CONFIGURE_STUB, configProvider, name, client);
            if (clientInfo.type.isBlocking()) {
                client = bc.invokeStatic(ADD_BLOCKING_CLIENT_INTERCEPTOR, client);
            }
        }
        bc.return_(client);
    }

    private static ClassDesc convertToServiceName(DotName stubName) {
        if (stubName.isInner()) {
            return classDescOf(stubName.prefix());
        } else {
            return classDescOf(stubName);
        }
    }
}
