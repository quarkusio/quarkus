package io.quarkus.vertx.http.deployment;

import static io.quarkus.arc.processor.DotNames.APPLICATION_SCOPED;
import static io.quarkus.arc.processor.DotNames.SINGLETON;
import static io.quarkus.security.spi.ClassSecurityAnnotationBuildItem.useClassLevelSecurity;
import static io.quarkus.vertx.http.deployment.EagerSecurityInterceptorBindingBuildItem.toTargetName;
import static io.quarkus.vertx.http.deployment.HttpAuthMechanismAnnotationBuildItem.isExcludedAnnotationTarget;
import static io.quarkus.vertx.http.runtime.security.HttpAuthenticator.BASIC_AUTH_ANNOTATION_DETECTED;
import static io.quarkus.vertx.http.runtime.security.HttpAuthenticator.TEST_IF_BASIC_AUTH_IMPLICITLY_REQUIRED;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_STATIC;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Singleton;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.ParameterizedType;
import org.jboss.jandex.Type;
import org.jboss.jandex.TypeVariable;
import org.objectweb.asm.Opcodes;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.BeanRegistrationPhaseBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanGizmoAdaptor;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeansRuntimeInitBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.processor.BeanInfo;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.builder.item.EmptyBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Consume;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.AdditionalIndexedClassesBuildItem;
import io.quarkus.deployment.builditem.ApplicationIndexBuildItem;
import io.quarkus.deployment.builditem.BytecodeTransformerBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.builditem.SystemPropertyBuildItem;
import io.quarkus.gizmo.ClassCreator;
import io.quarkus.gizmo.ClassTransformer;
import io.quarkus.gizmo.DescriptorUtils;
import io.quarkus.gizmo.MethodDescriptor;
import io.quarkus.gizmo.ResultHandle;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.security.Authenticated;
import io.quarkus.security.spi.AdditionalSecuredMethodsBuildItem;
import io.quarkus.security.spi.AdditionalSecurityAnnotationBuildItem;
import io.quarkus.security.spi.AdditionalSecurityConstrainerEventPropsBuildItem;
import io.quarkus.security.spi.ClassSecurityAnnotationBuildItem;
import io.quarkus.security.spi.CurrentIdentityAssociationClassBuildItem;
import io.quarkus.security.spi.RegisterClassSecurityCheckBuildItem;
import io.quarkus.security.spi.SecurityTransformer;
import io.quarkus.security.spi.SecurityTransformer.AuthorizationType;
import io.quarkus.security.spi.SecurityTransformerBuildItem;
import io.quarkus.security.spi.runtime.MethodDescription;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.quarkus.vertx.core.deployment.IgnoredContextLocalDataKeysBuildItem;
import io.quarkus.vertx.core.runtime.security.VertxBlockingSecurityExecutor;
import io.quarkus.vertx.http.runtime.RouteHandler;
import io.quarkus.vertx.http.runtime.VertxHttpBuildTimeConfig;
import io.quarkus.vertx.http.runtime.VertxHttpConfig;
import io.quarkus.vertx.http.runtime.management.ManagementInterfaceBuildTimeConfig;
import io.quarkus.vertx.http.runtime.security.AuthMechanismSelectionInterceptorCreator;
import io.quarkus.vertx.http.runtime.security.AuthorizationPolicyStorage;
import io.quarkus.vertx.http.runtime.security.BasicAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.DuplicatedContextSecurityIdentityAssociation;
import io.quarkus.vertx.http.runtime.security.EagerSecurityInterceptorCreator;
import io.quarkus.vertx.http.runtime.security.EagerSecurityInterceptorStorage;
import io.quarkus.vertx.http.runtime.security.FormAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticator;
import io.quarkus.vertx.http.runtime.security.HttpAuthorizer;
import io.quarkus.vertx.http.runtime.security.HttpSecurityConfiguration;
import io.quarkus.vertx.http.runtime.security.HttpSecurityEventPropertiesSupplier;
import io.quarkus.vertx.http.runtime.security.HttpSecurityRecorder;
import io.quarkus.vertx.http.runtime.security.HttpSecurityRecorder.AuthenticationHandler;
import io.quarkus.vertx.http.runtime.security.HttpSecurityRecorder.InterceptedMethod;
import io.quarkus.vertx.http.runtime.security.HttpSecurityRecorder.InterceptorBinding;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.quarkus.vertx.http.runtime.security.MtlsAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.PathMatchingHttpSecurityPolicy;
import io.quarkus.vertx.http.runtime.security.SecurityHandlerPriorities;
import io.quarkus.vertx.http.runtime.security.annotation.BasicAuthentication;
import io.quarkus.vertx.http.runtime.security.annotation.FormAuthentication;
import io.quarkus.vertx.http.runtime.security.annotation.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.annotation.MTLSAuthentication;
import io.quarkus.vertx.http.security.AuthorizationPolicy;
import io.quarkus.vertx.http.security.CSRF;
import io.vertx.core.http.ClientAuth;

public class HttpSecurityProcessor {

    private static final DotName AUTH_MECHANISM_NAME = DotName.createSimple(HttpAuthenticationMechanism.class);
    private static final DotName BASIC_AUTH_ANNOTATION_NAME = DotName.createSimple(BasicAuthentication.class);
    private static final String KOTLIN_SUSPEND_IMPL_SUFFIX = "$suspendImpl";
    static final DotName AUTHORIZATION_POLICY = DotName.createSimple(AuthorizationPolicy.class);

    // This step stays a bytecode recorder until the Vert.x routers are available as services: a service action
    // cannot capture the RuntimeValue<Router> recorder proxy. Consuming HttpSecurityConfigSetupCompleteBuildItem
    // orders this recorder after the HttpSecurityConfiguration service.
    @Consume(HttpSecurityConfigSetupCompleteBuildItem.class)
    @Produce(ServiceStartBuildItem.class)
    @BuildStep
    @Record(ExecutionTime.RUNTIME_INIT)
    void initFormAuth(VertxWebRouterBuildItem vertxWebRouterBuildItem, HttpSecurityRecorder recorder,
            VertxHttpBuildTimeConfig buildTimeConfig) {
        if (!buildTimeConfig.auth().proactive()) {
            var httpRouter = vertxWebRouterBuildItem.getHttpRouter();
            recorder.formAuthPostHandler(httpRouter);
        }
    }

    @BuildStep
    void makeRequiredBeansUnremovable(BuildProducer<UnremovableBeanBuildItem> unremovableBeanProducer,
            Capabilities capabilities) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            unremovableBeanProducer.produce(UnremovableBeanBuildItem
                    .beanTypes(io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism.class));
        }
    }

    // NOTE: registering the synthetic bean and defining its service action are deliberately kept in two
    // separate build steps (this one and defineFormAuthService below); they must not be merged.
    // The runtime-init synthetic beans are still initialized by a bytecode recorder, which is started after
    // every service defined by a build step that produces a SyntheticBeanBuildItem. The service defined by
    // defineFormAuthService requires the HttpSecurityConfiguration service, which in turn is started after
    // the runtime-init synthetic beans are initialized. A single step doing both would form a cycle in
    // the service graph. The basic-auth path (initBasicAuth / defineBasicAuthService) is split for the same
    // reason.
    @BuildStep
    void registerFormAuthMechanism(BuildProducer<SyntheticBeanBuildItem> syntheticBeanProducer,
            VertxHttpBuildTimeConfig buildTimeConfig) {
        if (buildTimeConfig.auth().form()) {
            syntheticBeanProducer.produce(SyntheticBeanBuildItem
                    .configure(FormAuthenticationMechanism.class)
                    .types(io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism.class)
                    .scope(Singleton.class)
                    .setRuntimeInit()
                    .unremovable()
                    .serviceValue(FormAuthenticationMechanism.class)
                    .done());
        }
    }

    // Kept separate from registerFormAuthMechanism to avoid a cycle in the service graph;
    // see the note on registerFormAuthMechanism above.
    @Produce(ServiceStartBuildItem.class)
    @BuildStep
    void defineFormAuthService(ServiceRegistrar reg, VertxHttpBuildTimeConfig buildTimeConfig) {
        if (buildTimeConfig.auth().form()) {
            reg
                    .forService(FormAuthenticationMechanism.class)
                    .require(HttpSecurityConfiguration.class)
                    .onStart((ctx, httpSecurityConfiguration) -> httpSecurityConfiguration.getFormAuthenticationMechanism());
        }
    }

    @BuildStep
    AdditionalBeanBuildItem initMtlsClientAuth(VertxHttpBuildTimeConfig buildTimeConfig) {
        if (isMtlsClientAuthenticationEnabled(buildTimeConfig)) {
            return AdditionalBeanBuildItem.builder().setUnremovable().addBeanClass(MtlsAuthenticationMechanism.class)
                    .setDefaultScope(SINGLETON).build();
        }
        return null;
    }

    @BuildStep
    void setMtlsCertificateRoleProperties(ServiceRegistrar reg, Capabilities capabilities) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            reg
                    .forService("io.quarkus.vertx.http.security.mtls-cert-roles")
                    .require(VertxHttpConfig.class)
                    .require(HttpSecurityConfiguration.class)
                    .onStart((ctx, httpConfig, httpSecurityConfiguration) -> HttpSecurityRecorder
                            .setMtlsCertificateRoleProperties(httpConfig, httpSecurityConfiguration));
        }
    }

    @BuildStep(onlyIf = IsApplicationBasicAuthRequired.class)
    void detectBasicAuthImplicitlyRequired(
            Capabilities capabilities,
            VertxHttpBuildTimeConfig httpBuildTimeConfig,
            BeanRegistrationPhaseBuildItem beanRegistrationPhaseBuildItem,
            ApplicationIndexBuildItem applicationIndexBuildItem,
            BuildProducer<SystemPropertyBuildItem> systemPropertyProducer,
            List<EagerSecurityInterceptorBindingBuildItem> eagerSecurityInterceptorBindings) {
        if (capabilities.isPresent(Capability.SECURITY) && makeBasicAuthMechDefaultBean(httpBuildTimeConfig)) {
            var appIndex = applicationIndexBuildItem.getIndex();
            boolean noCustomAuthMechanismsDetected = beanRegistrationPhaseBuildItem
                    .getContext()
                    .beans()
                    .filter(b -> b.hasType(AUTH_MECHANISM_NAME))
                    .filter(BeanInfo::isClassBean)
                    .filter(b -> appIndex.getClassByName(b.getBeanClass()) != null)
                    .isEmpty();
            // we can't decide whether custom mechanisms support basic auth or not
            if (noCustomAuthMechanismsDetected) {
                systemPropertyProducer
                        .produce(new SystemPropertyBuildItem(TEST_IF_BASIC_AUTH_IMPLICITLY_REQUIRED, Boolean.TRUE.toString()));
                if (!eagerSecurityInterceptorBindings.isEmpty()) {
                    boolean basicAuthAnnotationUsed = eagerSecurityInterceptorBindings
                            .stream()
                            .map(EagerSecurityInterceptorBindingBuildItem::getAnnotationBindings)
                            .flatMap(Arrays::stream)
                            .anyMatch(BASIC_AUTH_ANNOTATION_NAME::equals);
                    // @BasicAuthentication is used, hence the basic authentication is required
                    if (basicAuthAnnotationUsed) {
                        systemPropertyProducer
                                .produce(new SystemPropertyBuildItem(BASIC_AUTH_ANNOTATION_DETECTED, Boolean.TRUE.toString()));
                    }
                }
            }
        }
    }

    @BuildStep(onlyIf = IsApplicationBasicAuthRequired.class)
    SyntheticBeanBuildItem initBasicAuth(
            Capabilities capabilities,
            VertxHttpBuildTimeConfig httpBuildTimeConfig,
            BuildProducer<SecurityInformationBuildItem> securityInformationProducer) {

        if (capabilities.isMissing(Capability.SECURITY)) {
            return null;
        }

        if (httpBuildTimeConfig.auth().basic().isPresent() && httpBuildTimeConfig.auth().basic().get()) {
            securityInformationProducer.produce(SecurityInformationBuildItem.BASIC());
        }

        SyntheticBeanBuildItem.ExtendedBeanConfigurator configurator = SyntheticBeanBuildItem
                .configure(BasicAuthenticationMechanism.class)
                .types(io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism.class)
                .scope(Singleton.class)
                .serviceValue(BasicAuthenticationMechanism.class)
                .setRuntimeInit()
                .unremovable();
        if (makeBasicAuthMechDefaultBean(httpBuildTimeConfig)) {
            configurator.reserve(true).priority(0);
        }

        return configurator.done();
    }

    @Produce(ServiceStartBuildItem.class)
    @BuildStep
    void defineBasicAuthService(ServiceRegistrar reg, VertxHttpBuildTimeConfig httpBuildTimeConfig,
            ManagementInterfaceBuildTimeConfig managementBuildTimeConfig, Capabilities capabilities) {
        if (capabilities.isPresent(Capability.SECURITY)
                && applicationBasicAuthRequired(httpBuildTimeConfig, managementBuildTimeConfig)) {
            reg
                    .forService(BasicAuthenticationMechanism.class)
                    .require(HttpSecurityConfiguration.class)
                    .onStart((ctx, httpSecurityConfiguration) -> httpSecurityConfiguration.getBasicAuthenticationMechanism());
        }
    }

    private static boolean makeBasicAuthMechDefaultBean(VertxHttpBuildTimeConfig httpBuildTimeConfig) {
        return !httpBuildTimeConfig.auth().form() && !isMtlsClientAuthenticationEnabled(httpBuildTimeConfig)
                && !httpBuildTimeConfig.auth().basic().orElse(false);
    }

    private static boolean applicationBasicAuthRequired(VertxHttpBuildTimeConfig httpBuildTimeConfig,
            ManagementInterfaceBuildTimeConfig managementBuildTimeConfig) {
        //basic auth explicitly disabled
        if (httpBuildTimeConfig.auth().basic().isPresent() && !httpBuildTimeConfig.auth().basic().get()) {
            return false;
        }
        if (!httpBuildTimeConfig.auth().basic().orElse(false)) {
            if ((httpBuildTimeConfig.auth().form() || isMtlsClientAuthenticationEnabled(httpBuildTimeConfig))
                    || managementBuildTimeConfig.auth().basic().orElse(false)) {
                //if form auth is enabled and we are not then we don't install
                return false;
            }
        }

        return true;
    }

    @BuildStep
    void setupAuthenticationMechanisms(
            ServiceRegistrar reg,
            BuildProducer<FilterBuildItem> filterBuildItemBuildProducer,
            BuildProducer<AdditionalBeanBuildItem> beanProducer,
            Capabilities capabilities,
            VertxHttpBuildTimeConfig httpBuildTimeConfig,
            BuildProducer<SecurityInformationBuildItem> securityInformationProducer) {
        if (!httpBuildTimeConfig.auth().form() && httpBuildTimeConfig.auth().basic().orElse(false)) {
            securityInformationProducer.produce(SecurityInformationBuildItem.BASIC());
        }

        if (capabilities.isPresent(Capability.SECURITY)) {
            beanProducer
                    .produce(AdditionalBeanBuildItem.builder().setUnremovable()
                            .addBeanClass(VertxBlockingSecurityExecutor.class).setDefaultScope(APPLICATION_SCOPED).build());
            beanProducer
                    .produce(AdditionalBeanBuildItem.builder().setUnremovable().addBeanClass(HttpAuthenticator.class)
                            .addBeanClass(HttpAuthorizer.class).build());
            beanProducer.produce(AdditionalBeanBuildItem.unremovableOf(PathMatchingHttpSecurityPolicy.class));

            // authentication filter: the AuthenticationHandler IS a Handler<RoutingContext>
            reg
                    .forService(RouteHandler.class, "io.quarkus.vertx.http.security.authentication-filter")
                    .atPhase(Phase.STATIC_INIT)
                    .require(AuthenticationHandler.class)
                    .onStart((ctx, handler) -> handler::handle);
            RouteHandler authHandler = reg.getRecorderProxy(RouteHandler.class,
                    "io.quarkus.vertx.http.security.authentication-filter");
            filterBuildItemBuildProducer
                    .produce(new FilterBuildItem(authHandler, SecurityHandlerPriorities.AUTHENTICATION));

            // authorization filter
            reg
                    .forService(RouteHandler.class, "io.quarkus.vertx.http.security.permission-check-filter")
                    .atPhase(Phase.STATIC_INIT)
                    .onStart(ctx -> HttpSecurityRecorder.permissionCheckHandler()::handle);
            RouteHandler permHandler = reg.getRecorderProxy(RouteHandler.class,
                    "io.quarkus.vertx.http.security.permission-check-filter");
            filterBuildItemBuildProducer
                    .produce(new FilterBuildItem(permHandler, SecurityHandlerPriorities.AUTHORIZATION));
        }
    }

    @BuildStep
    void createHttpAuthenticationHandler(ServiceRegistrar reg, Capabilities capabilities,
            VertxHttpBuildTimeConfig httpBuildTimeConfig) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            boolean proactive = httpBuildTimeConfig.auth().proactive();
            boolean propagateSecurityIdentity = httpBuildTimeConfig.auth().propagateSecurityIdentity();
            reg
                    .forService(AuthenticationHandler.class)
                    .atPhase(Phase.STATIC_INIT)
                    .onStart(ctx -> new AuthenticationHandler(proactive, propagateSecurityIdentity));
        }
    }

    @BuildStep
    void prepareCsrfConfigBuilder(Capabilities capabilities, Optional<CsrfBuilderClassBuildItem> csrfBuilderClassBuildItem,
            BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformerProducer) {
        if (csrfBuilderClassBuildItem.isPresent()) {
            final Class<? extends CSRF.Builder> csrfBuilderClass = csrfBuilderClassBuildItem.get().csrfBuilderClass;
            bytecodeTransformerProducer
                    .produce(new BytecodeTransformerBuildItem(CSRF.class.getName(), (cls, classVisitor) -> {
                        var classTransformer = new ClassTransformer(cls);
                        classTransformer.removeMethod("builder", CSRF.Builder.class);
                        try (var mc = classTransformer.addMethod("builder", CSRF.Builder.class)) {
                            mc.setModifiers(ACC_PUBLIC | ACC_STATIC);
                            if (capabilities.isPresent(Capability.SECURITY)) {
                                // static Builder builder() {
                                //     return new io.quarkus.something.CsfrBuilder();
                                // }
                                var builderInstance = mc.newInstance(MethodDescriptor.ofConstructor(csrfBuilderClass));
                                mc.returnValue(mc.checkCast(builderInstance, CSRF.Builder.class));
                            } else {
                                // static Builder builder() {
                                //     throw new IllegalStateException("Please add the `quarkus-security` extension");
                                // }
                                mc.throwException(IllegalStateException.class, "Please add the `quarkus-security` extension");
                            }
                        }
                        return classTransformer.applyTo(classVisitor);
                    }));
        }
    }

    // The router is still finalized by a bytecode recorder, which is started after every service defined by
    // a build step it depends on. Producing PreRouterFinalizationBuildItem therefore guarantees that the
    // HttpSecurityConfiguration service is started before the router is finalized. When the router finalization
    // becomes a service, it needs to declare the dependency on the HttpSecurityConfiguration service instead.
    @Produce(PreRouterFinalizationBuildItem.class)
    @Produce(HttpSecurityConfigSetupCompleteBuildItem.class)
    @BuildStep
    void initializeHttpSecurity(ServiceRegistrar serviceRegistrar,
            Capabilities capabilities, VertxHttpBuildTimeConfig httpBuildTimeConfig) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            serviceRegistrar.forService(HttpSecurityConfiguration.class)
                    .require(AuthenticationHandler.class)
                    .require(BeanContainer.class)
                    .require(VertxHttpConfig.class)
                    .after(TlsConfigurationRegistry.class) // we may need to register a TLS configuration for the mTLS
                    // this service fires the HttpSecurity event; when an observer configures the mTLS with a TLS
                    // configuration, we register it in the TlsConfigurationRegistry, which we look up as a synthetic
                    // bean initialized during RUNTIME_INIT; the observers and custom HttpSecurityPolicy beans created
                    // by this service can inject other such beans as well (like the Vert.x instance),
                    // therefore ensure that init has run first
                    .afterBuildItem(SyntheticBeansRuntimeInitBuildItem.class)
                    .onStart((ctx, authHandler, beanContainer, httpConfig) -> {
                        HttpSecurityConfiguration httpSecurityConfiguration = HttpSecurityRecorder
                                .prepareHttpSecurityConfiguration(httpConfig, httpBuildTimeConfig, ctx::onStop);
                        authHandler.init(beanContainer.beanInstance(PathMatchingHttpSecurityPolicy.class),
                                httpSecurityConfiguration.rolesMapping());
                        return httpSecurityConfiguration;
                    });
        }
    }

    @BuildStep
    List<HttpAuthMechanismAnnotationBuildItem> registerHttpAuthMechanismAnnotations() {
        return List.of(
                new HttpAuthMechanismAnnotationBuildItem(DotName.createSimple(BasicAuthentication.class),
                        BasicAuthentication.AUTH_MECHANISM_SCHEME),
                new HttpAuthMechanismAnnotationBuildItem(DotName.createSimple(FormAuthentication.class),
                        FormAuthentication.AUTH_MECHANISM_SCHEME),
                new HttpAuthMechanismAnnotationBuildItem(DotName.createSimple(MTLSAuthentication.class),
                        MTLSAuthentication.AUTH_MECHANISM_SCHEME));
    }

    @BuildStep
    void registerAdditionalIndexedClassesBuildItem(Capabilities capabilities,
            List<HttpAuthMechanismAnnotationBuildItem> additionalHttpAuthMechAnnotations,
            BuildProducer<AdditionalIndexedClassesBuildItem> additionalIndexedClassesProducer) {
        // we need the combined index to contain authentication annotations in order to check for repeatable annotations
        // (we do not hardcode knowledge which annotation is repeatable and which one isn't, so we check all)
        if (capabilities.isPresent(Capability.SECURITY)) {
            additionalIndexedClassesProducer.produce(new AdditionalIndexedClassesBuildItem(AUTH_MECHANISM_NAME.toString()));
            additionalIndexedClassesProducer.produce(new AdditionalIndexedClassesBuildItem(
                    additionalHttpAuthMechAnnotations.stream().map(i -> i.annotationName.toString()).toArray(String[]::new)));
        }
    }

    @BuildStep
    void registerAuthMechanismSelectionInterceptor(Capabilities capabilities, VertxHttpBuildTimeConfig buildTimeConfig,
            BuildProducer<EagerSecurityInterceptorBindingBuildItem> bindingProducer, ServiceRegistrar serviceRegistrar,
            BuildProducer<AdditionalSecuredMethodsBuildItem> additionalSecuredMethodsProducer,
            BuildProducer<RegisterClassSecurityCheckBuildItem> registerClassSecurityCheckProducer,
            List<ClassSecurityAnnotationBuildItem> classSecurityAnnotations,
            List<HttpAuthMechanismAnnotationBuildItem> additionalHttpAuthMechAnnotations,
            CombinedIndexBuildItem combinedIndexBuildItem,
            Optional<SecurityTransformerBuildItem> securityTransformerBuildItem) {
        if (capabilities.isMissing(Capability.SECURITY)) {
            return;
        }
        var index = combinedIndexBuildItem.getIndex();
        SecurityTransformer securityTransformer = SecurityTransformerBuildItem.createSecurityTransformer(index,
                securityTransformerBuildItem);

        // methods annotated with @HttpAuthenticationMechanism that we should additionally secure;
        // when there is no other RBAC annotation applied
        // then by default @HttpAuthenticationMechanism("any-value") == @Authenticated
        Set<MethodInfo> methodsWithoutRbacAnnotations = new HashSet<>();
        Set<ClassInfo> classLevelSecurityClasses = new HashSet<>();

        AtomicBoolean hasAnnotatedTargets = new AtomicBoolean(false);
        Predicate<AnnotationTarget> isExcludedAnnotationTarget = isExcludedAnnotationTarget(additionalHttpAuthMechAnnotations);
        Predicate<ClassInfo> useClassLevelSecurity = useClassLevelSecurity(classSecurityAnnotations);
        DotName[] mechNames = Stream
                .concat(Stream.of(AUTH_MECHANISM_NAME), additionalHttpAuthMechAnnotations.stream().map(s -> s.annotationName))
                .flatMap(mechName -> {
                    var instances = index.getAnnotationsWithRepeatable(mechName, index);
                    if (!instances.isEmpty()) {
                        if (!hasAnnotatedTargets.get() && instances.stream().map(AnnotationInstance::target)
                                .filter(Objects::nonNull).anyMatch(Predicate.not(isExcludedAnnotationTarget))) {
                            hasAnnotatedTargets.set(true);
                        }
                        // e.g. collect @Basic without @RolesAllowed, @PermissionsAllowed, ..
                        methodsWithoutRbacAnnotations
                                .addAll(collectMethodsWithoutRbacAnnotation(collectAnnotatedMethods(instances),
                                        securityTransformer));
                        methodsWithoutRbacAnnotations
                                .addAll(collectClassMethodsWithoutRbacAnnotation(collectAnnotatedClasses(instances,
                                        useClassLevelSecurity.negate()), securityTransformer));
                        // class-level security; this registers @Authenticated if no RBAC is explicitly declared
                        collectAnnotatedClasses(instances, useClassLevelSecurity).stream()
                                .filter(Predicate.not(securityTransformer::hasSecurityAnnotation))
                                .filter(Predicate.not(isExcludedAnnotationTarget))
                                .forEach(classLevelSecurityClasses::add);

                        return Stream.of(mechName);
                    } else {
                        return Stream.empty();
                    }
                }).toArray(DotName[]::new);

        if (mechNames.length > 0) {
            classLevelSecurityClasses.forEach(c -> registerClassSecurityCheckProducer.produce(
                    new RegisterClassSecurityCheckBuildItem(c.name(), AnnotationInstance
                            .builder(Authenticated.class).buildWithTarget(c))));

            if (hasAnnotatedTargets.get()) {
                validateAuthMechanismAnnotationUsage(capabilities, buildTimeConfig, mechNames);
            }

            // register method interceptor that will be run before security checks
            Map<String, String> knownBindingValues = additionalHttpAuthMechAnnotations.stream()
                    .collect(Collectors.toUnmodifiableMap(item -> item.annotationName.toString(),
                            item -> item.authMechanismScheme));
            bindingProducer.produce(new EagerSecurityInterceptorBindingBuildItem(
                    knownBindingValues, mechNames));
            for (DotName mechName : mechNames) {
                serviceRegistrar.forService(EagerSecurityInterceptorCreator.class, mechName.toString())
                        .atPhase(Phase.STATIC_INIT)
                        .onStart(ctx -> new EagerSecurityInterceptorCreator(new AuthMechanismSelectionInterceptorCreator()));
            }
            serviceRegistrar.forService("io.quarkus.vertx.http.security.select-auth-mechanism-via-annotation")
                    .atPhase(Phase.STATIC_INIT)
                    .onStart(ctx -> HttpSecurityRecorder.selectAuthMechanismViaAnnotation());

            // make all @HttpAuthenticationMechanism annotation targets authenticated by default
            if (!methodsWithoutRbacAnnotations.isEmpty()) {
                methodsWithoutRbacAnnotations.removeIf(isExcludedAnnotationTarget);
                if (!methodsWithoutRbacAnnotations.isEmpty()) {
                    // @RolesAllowed("**") == @Authenticated
                    additionalSecuredMethodsProducer.produce(
                            new AdditionalSecuredMethodsBuildItem(methodsWithoutRbacAnnotations, Optional.of(List.of("**"))));
                }
            }
        }
    }

    @BuildStep
    void collectInterceptedMethods(CombinedIndexBuildItem indexBuildItem,
            List<EagerSecurityInterceptorBindingBuildItem> interceptorBindings,
            List<ClassSecurityAnnotationBuildItem> classSecurityAnnotations,
            BuildProducer<EagerSecurityInterceptorMethodsBuildItem> methodsProducer,
            BuildProducer<EagerSecurityInterceptorClassesBuildItem> classesProducer) {
        if (!interceptorBindings.isEmpty()) {
            Map<DotName, Boolean> bindingToRequiresSecCheckFlag = interceptorBindings.stream()
                    .flatMap(ib -> Arrays
                            .stream(ib.getAnnotationBindings())
                            .map(b -> Map.entry(b, ib.requiresSecurityCheck())))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            var index = indexBuildItem.getIndex();
            Map<AnnotationTarget, List<EagerSecurityInterceptorBindingBuildItem>> cache = new HashMap<>();
            Map<DotName, Map<String, List<MethodInfo>>> result = new HashMap<>();
            Predicate<ClassInfo> useClassLevelSecurity = useClassLevelSecurity(classSecurityAnnotations);
            // these are classes with class-level security, where interceptor runs once per class, not on every method
            Map<DotName, Map<String, Set<String>>> classResult = new HashMap<>();
            addInterceptedEndpoints(interceptorBindings, index, AnnotationTarget.Kind.METHOD, result, cache,
                    useClassLevelSecurity, classResult);
            addInterceptedEndpoints(interceptorBindings, index, AnnotationTarget.Kind.CLASS, result, cache,
                    useClassLevelSecurity, classResult);
            if (!result.isEmpty()) {
                result.forEach((annotationBinding, bindingValueToInterceptedMethods) -> methodsProducer.produce(
                        new EagerSecurityInterceptorMethodsBuildItem(bindingValueToInterceptedMethods, annotationBinding,
                                bindingToRequiresSecCheckFlag.get(annotationBinding))));
            }
            if (!classResult.isEmpty()) {
                classResult.forEach((annotationBinding, bindingValueToInterceptedClasses) -> classesProducer
                        .produce(new EagerSecurityInterceptorClassesBuildItem(bindingValueToInterceptedClasses,
                                annotationBinding)));
            }
        }
    }

    @BuildStep
    void produceEagerSecurityInterceptorStorage(ServiceRegistrar serviceRegistrar,
            BuildProducer<SyntheticBeanBuildItem> producer,
            List<EagerSecurityInterceptorClassesBuildItem> interceptorClasses,
            List<EagerSecurityInterceptorMethodsBuildItem> interceptorMethods) {
        if (!interceptorMethods.isEmpty() || !interceptorClasses.isEmpty()) {
            final var methodToInterceptorBindings = new LinkedHashMap<MethodInfo, List<InterceptorBinding>>();
            for (EagerSecurityInterceptorMethodsBuildItem interceptorMethod : interceptorMethods) {
                var annotationName = interceptorMethod.interceptorBinding.toString();
                // binding values are sorted, because the iteration order of the map differs between builds
                var bindingValueToInterceptedMethods = new TreeMap<>(interceptorMethod.bindingValueToInterceptedMethods);
                for (Map.Entry<String, List<MethodInfo>> e : bindingValueToInterceptedMethods.entrySet()) {
                    var annotationValue = e.getKey();
                    var annotatedMethods = e.getValue();
                    var interceptorBinding = new InterceptorBinding(annotationName, annotationValue);
                    for (MethodInfo method : annotatedMethods) {
                        // add (method -> interceptor binding) to the storage
                        methodToInterceptorBindings.computeIfAbsent(method, mi -> new ArrayList<>()).add(interceptorBinding);
                    }
                }
            }
            final var sharedInterceptorBindings = new HashMap<List<InterceptorBinding>, List<InterceptorBinding>>();
            final List<InterceptedMethod> interceptedMethods = methodToInterceptorBindings.entrySet().stream()
                    .map(e -> {
                        // transform method info to description
                        MethodInfo mi = e.getKey();
                        List<String> paramTypes = mi.parameterTypes().stream().map(t -> t.name().toString()).toList();
                        String className = mi.declaringClass().name().toString();
                        String methodName = mi.name();
                        return new InterceptedMethod(className, methodName, paramTypes,
                                sharedInterceptorBindings.computeIfAbsent(e.getValue(), List::copyOf));
                    })
                    .toList();

            final var classNameToInterceptorBindings = new HashMap<String, List<InterceptorBinding>>();
            for (EagerSecurityInterceptorClassesBuildItem interceptorClass : interceptorClasses) {
                var annotationName = interceptorClass.interceptorBinding.toString();
                // binding values are sorted, because the iteration order of the map differs between builds
                var bindingValueToInterceptedClasses = new TreeMap<>(interceptorClass.bindingValueToInterceptedClasses);
                bindingValueToInterceptedClasses.forEach((annotationValue, annotatedClasses) -> {
                    var interceptorBinding = new InterceptorBinding(annotationName, annotationValue);
                    for (String annotatedClass : annotatedClasses) {
                        // add (class name -> interceptor binding) to the storage
                        classNameToInterceptorBindings.computeIfAbsent(annotatedClass, c -> new ArrayList<>())
                                .add(interceptorBinding);
                    }
                });
            }
            final Map<String, List<InterceptorBinding>> capturedClassNameToInterceptorBindings = classNameToInterceptorBindings
                    .entrySet().stream()
                    .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> List.copyOf(e.getValue())));

            serviceRegistrar.forService(EagerSecurityInterceptorStorage.class)
                    .atPhase(Phase.STATIC_INIT)
                    .consumeAll(EagerSecurityInterceptorCreator.class)
                    .onStart((ctx, interceptorCreators) -> HttpSecurityRecorder.createSecurityInterceptorStorage(
                            interceptorCreators, interceptedMethods, capturedClassNameToInterceptorBindings));

            producer.produce(SyntheticBeanBuildItem
                    .configure(EagerSecurityInterceptorStorage.class)
                    .scope(ApplicationScoped.class)
                    .serviceValue(EagerSecurityInterceptorStorage.class)
                    .unremovable()
                    .done());
        }
    }

    @BuildStep
    void addRoutingCtxToSecurityEventsForCdiBeans(Capabilities capabilities,
            BuildProducer<AdditionalSecurityConstrainerEventPropsBuildItem> producer) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            producer.produce(
                    new AdditionalSecurityConstrainerEventPropsBuildItem(new HttpSecurityEventPropertiesSupplier()));
        }
    }

    private static Map<MethodInfo, String> gatherAuthorizationPolicyInstances(CombinedIndexBuildItem combinedIndex,
            Optional<SecurityTransformerBuildItem> securityTransformerBuildItem) {
        SecurityTransformer securityTransformer = SecurityTransformerBuildItem.createSecurityTransformer(
                combinedIndex.getIndex(), securityTransformerBuildItem);
        var methodToPolicy = securityTransformer
                // the @AuthorizationPolicy annotation and its meta-annotations
                .getSecurityAnnotationNames(AuthorizationType.AUTHORIZATION_POLICY)
                .stream()
                .map(securityTransformer::getAnnotations)
                .flatMap(Collection::stream)
                // an annotation placed on another annotation is a meta-annotation declaration
                .filter(ai -> ai.target().kind() == AnnotationTarget.Kind.METHOD
                        || (ai.target().kind() == AnnotationTarget.Kind.CLASS && !ai.target().asClass().isAnnotation()))
                .flatMap(ai -> {
                    // resolve @AuthorizationPolicy(name = "policy-name") for meta annotations
                    var authorizationPolicy = securityTransformer
                            .findFirstSecurityAnnotation(ai.target(), AuthorizationType.AUTHORIZATION_POLICY).get();
                    var policyName = authorizationPolicy.value("name").asString();
                    if (policyName.isBlank()) {
                        var targetName = authorizationPolicy.target().kind() == AnnotationTarget.Kind.CLASS
                                ? authorizationPolicy.target().asClass().name().toString()
                                : authorizationPolicy.target().asMethod().name();
                        throw new RuntimeException("""
                                The @AuthorizationPolicy annotation placed on '%s' must not have blank policy name.
                                """.formatted(targetName));
                    }
                    return getPolicyTargetEndpointCandidates(ai.target(), securityTransformer)
                            .map(mi -> Map.entry(mi, policyName));
                })
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return Collections.unmodifiableMap(methodToPolicy);
    }

    @BuildStep
    AdditionalSecurityAnnotationBuildItem registerAuthorizationPolicyAnnotation() {
        return new AdditionalSecurityAnnotationBuildItem(AUTHORIZATION_POLICY, AuthorizationType.AUTHORIZATION_POLICY, true);
    }

    /**
     * Implements {@link io.quarkus.vertx.http.runtime.security.AuthorizationPolicyStorage} as a bean.
     * If no {@link AuthorizationPolicy} are detected, generated bean will look like this:
     *
     * <pre>
     * {@code
     * public class AuthorizationPolicyStorage_Imp extends AuthorizationPolicyStorage {
     *     AuthorizationPolicyStorage_Imp() {
     *         super();
     *     }
     *
     *     @Override
     *     protected Map<MethodDescription, String> getMethodToPolicyName() {
     *         return Map.of();
     *     }
     * }
     * }
     * </pre>
     *
     * On the other hand, if {@link AuthorizationPolicy} is detected, <code>getMethodToPolicyName</code> returns
     * method descriptions of detected annotation instances.
     */
    @BuildStep
    void generateAuthorizationPolicyStorage(BuildProducer<GeneratedBeanBuildItem> generatedBeanProducer,
            Optional<SecurityTransformerBuildItem> securityTransformerBuildItem,
            Capabilities capabilities, CombinedIndexBuildItem combinedIndexBuildItem) {
        if (!capabilities.isPresent(Capability.SECURITY)) {
            return;
        }

        // provide support for JAX-RS HTTP Security Policies to extensions that supports them
        if (capabilities.isPresent(Capability.REST) || capabilities.isPresent(Capability.RESTEASY)) {
            // generates:
            // public class AuthorizationPolicyStorage_Impl extends AuthorizationPolicyStorage
            GeneratedBeanGizmoAdaptor beanAdaptor = new GeneratedBeanGizmoAdaptor(generatedBeanProducer);
            var generatedClassName = AuthorizationPolicyStorage.class.getName() + "_Impl";
            try (ClassCreator cc = ClassCreator.builder().className(generatedClassName)
                    .superClass(AuthorizationPolicyStorage.class).classOutput(beanAdaptor).build()) {
                cc.addAnnotation(Singleton.class);

                // generate matching constructor that calls the super
                var constructor = cc.getConstructorCreator(new String[] {});
                constructor.invokeSpecialMethod(MethodDescriptor.ofConstructor(AuthorizationPolicyStorage.class),
                        constructor.getThis());

                var mapDescriptorType = DescriptorUtils.typeToString(
                        ParameterizedType.create(Map.class, Type.create(MethodDescription.class), Type.create(String.class)));
                var methodToPolicyName = gatherAuthorizationPolicyInstances(combinedIndexBuildItem,
                        securityTransformerBuildItem);
                if (methodToPolicyName.isEmpty()) {
                    // generate:
                    // protected Map<MethodDescription, String> getMethodToPolicyName() { Map.of(); }
                    try (var mc = cc.getMethodCreator(MethodDescriptor.ofMethod(AuthorizationPolicyStorage.class,
                            "getMethodToPolicyName", mapDescriptorType))) {
                        var map = mc.invokeStaticInterfaceMethod(MethodDescriptor.ofMethod(Map.class, "of", Map.class));
                        mc.returnValue(map);
                    }
                } else {
                    // detected @AuthorizationPolicy annotation instances
                    // generates:
                    // private final Map<MethodDescription, String> methodToPolicyName;
                    var methodToPolicyNameField = cc.getFieldCreator("methodToPolicyName", mapDescriptorType)
                            .setModifiers(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL);

                    // generates:
                    // protected Map<MethodDescription, String> getMethodToPolicyName() { this.methodToPolicyName; }
                    try (var mc = cc.getMethodCreator(MethodDescriptor.ofMethod(AuthorizationPolicyStorage.class,
                            "getMethodToPolicyName", mapDescriptorType))) {
                        var map = mc.readInstanceField(methodToPolicyNameField.getFieldDescriptor(), mc.getThis());
                        mc.returnValue(map);
                    }

                    // === constructor
                    // initializes 'methodToPolicyName' private field in the constructor
                    // this.methodToPolicyName = new MethodsToPolicyBuilder()
                    //      .addMethodToPolicyName(policyName, className, methodName, parameterTypes)
                    //      .build();

                    // create builder
                    var builder = constructor.newInstance(
                            MethodDescriptor.ofConstructor(AuthorizationPolicyStorage.MethodsToPolicyBuilder.class));

                    var addMethodToPolicyNameType = MethodDescriptor.ofMethod(
                            AuthorizationPolicyStorage.MethodsToPolicyBuilder.class, "addMethodToPolicyName",
                            AuthorizationPolicyStorage.MethodsToPolicyBuilder.class, String.class, String.class, String.class,
                            String[].class);
                    for (var e : methodToPolicyName.entrySet()) {
                        MethodInfo securedMethod = e.getKey();
                        String policyNameStr = e.getValue();

                        // String policyName
                        var policyName = constructor.load(policyNameStr);
                        // String methodName
                        var methodName = constructor.load(securedMethod.name());
                        // String declaringClassName
                        var declaringClassName = constructor.load(securedMethod.declaringClass().name().toString());
                        // String[] paramTypes
                        var paramTypes = constructor.marshalAsArray(String[].class, securedMethod.parameterTypes().stream()
                                .map(pt -> pt.name().toString()).map(constructor::load).toArray(ResultHandle[]::new));

                        // builder.addMethodToPolicyName(policyName, className, methodName, paramTypes)
                        builder = constructor.invokeVirtualMethod(addMethodToPolicyNameType, builder, policyName,
                                declaringClassName, methodName, paramTypes);
                    }

                    // builder.build()
                    var resultMapType = DescriptorUtils
                            .typeToString(ParameterizedType.create(Map.class, TypeVariable.create(MethodDescription.class),
                                    TypeVariable.create(String.class)));
                    var buildMethodType = MethodDescriptor.ofMethod(AuthorizationPolicyStorage.MethodsToPolicyBuilder.class,
                            "build", resultMapType);
                    var resultMap = constructor.invokeVirtualMethod(buildMethodType, builder);
                    // assign builder to the private field
                    constructor.writeInstanceField(methodToPolicyNameField.getFieldDescriptor(), constructor.getThis(),
                            resultMap);
                }

                // late return from constructor in case we need to write value to the field
                constructor.returnVoid();
            }
        }
    }

    @BuildStep(onlyIf = AlwaysPropagateSecurityIdentity.class)
    CurrentIdentityAssociationClassBuildItem createCurrentIdentityAssociation() {
        return new CurrentIdentityAssociationClassBuildItem(DuplicatedContextSecurityIdentityAssociation.class);
    }

    @BuildStep(onlyIf = AlwaysPropagateSecurityIdentity.class)
    IgnoredContextLocalDataKeysBuildItem dontPropagateSecurityIdentityToDuplicateContext() {
        return new IgnoredContextLocalDataKeysBuildItem(List.of(HttpSecurityUtils.ROUTING_CONTEXT_ATTRIBUTE));
    }

    private static Stream<MethodInfo> getPolicyTargetEndpointCandidates(AnnotationTarget target,
            SecurityTransformer securityTransformer) {
        if (target.kind() == AnnotationTarget.Kind.METHOD) {
            var method = target.asMethod();
            if (!hasProperEndpointModifiers(method)) {
                if (method.isSynthetic() && method.name().endsWith(KOTLIN_SUSPEND_IMPL_SUFFIX)) {
                    // ATM there are 2 methods for Kotlin endpoint like this:
                    // @AuthorizationPolicy(name = "suspended")
                    // suspend fun sayHi() = "Hi"
                    // the synthetic method doesn't need to be secured, but it keeps security annotations
                    return Stream.empty();
                }
                throw new RuntimeException("""
                        Found method annotated with the @AuthorizationPolicy annotation that is not an endpoint: %s#%s
                        """.formatted(method.declaringClass().name().toString(), method.name()));
            }
            return Stream.of(method);
        }
        return target.asClass().methods().stream()
                .filter(HttpSecurityProcessor::hasProperEndpointModifiers)
                .filter(mi -> !securityTransformer.hasSecurityAnnotation(mi));
    }

    private static void validateAuthMechanismAnnotationUsage(Capabilities capabilities,
            VertxHttpBuildTimeConfig buildTimeConfig,
            DotName[] annotationNames) {
        if (buildTimeConfig.auth().proactive()
                || (capabilities.isMissing(Capability.RESTEASY_REACTIVE) && capabilities.isMissing(Capability.RESTEASY)
                        && capabilities.isMissing(Capability.WEBSOCKETS_NEXT))) {
            throw new ConfigurationException("Annotations '" + Arrays.toString(annotationNames) + "' can only be used when"
                    + " proactive authentication is disabled and either Quarkus REST, RESTEasy Classic or WebSockets Next"
                    + " extension is present");
        }
    }

    private static boolean isMtlsClientAuthenticationEnabled(VertxHttpBuildTimeConfig httpBuildTimeConfig) {
        return !ClientAuth.NONE.equals(httpBuildTimeConfig.tlsClientAuth());
    }

    public static Set<MethodInfo> collectClassMethodsWithoutRbacAnnotation(Collection<ClassInfo> classes,
            SecurityTransformer securityTransformer) {
        return classes
                .stream()
                .filter(c -> !securityTransformer.hasSecurityAnnotation(c))
                .map(ClassInfo::methods)
                .flatMap(Collection::stream)
                .filter(HttpSecurityProcessor::hasProperEndpointModifiers)
                .filter(m -> !securityTransformer.hasSecurityAnnotation(m))
                .collect(Collectors.toSet());
    }

    public static Set<MethodInfo> collectMethodsWithoutRbacAnnotation(Collection<MethodInfo> methods,
            SecurityTransformer securityTransformer) {
        return methods
                .stream()
                .filter(m -> !securityTransformer.hasSecurityAnnotation(m))
                .collect(Collectors.toSet());
    }

    public static Set<ClassInfo> collectAnnotatedClasses(Collection<AnnotationInstance> instances,
            Predicate<ClassInfo> filter) {
        return instances
                .stream()
                .map(AnnotationInstance::target)
                .filter(target -> target.kind() == AnnotationTarget.Kind.CLASS)
                .map(AnnotationTarget::asClass)
                .filter(filter)
                .collect(Collectors.toSet());
    }

    private static Set<MethodInfo> collectAnnotatedMethods(Collection<AnnotationInstance> instances) {
        return instances
                .stream()
                .map(AnnotationInstance::target)
                .filter(target -> target.kind() == AnnotationTarget.Kind.METHOD)
                .map(AnnotationTarget::asMethod)
                .collect(Collectors.toSet());
    }

    private static boolean hasProperEndpointModifiers(MethodInfo info) {
        // synthetic methods are not endpoints
        if (info.isSynthetic()) {
            return false;
        }
        if (!Modifier.isPublic(info.flags())) {
            return false;
        }
        if (info.isConstructor()) {
            return false;
        }
        // instance methods only
        return !Modifier.isStatic(info.flags());
    }

    /**
     * Detects a bridge method that the compiler adds when a method overrides a method with a more specific return type.
     * Both methods have the same {@link MethodDescription}.
     * Other bridge methods are kept, because RESTEasy Classic invokes some of them.
     */
    private static boolean isBridgeWithSameParameterTypes(MethodInfo method) {
        if (method.isSynthetic()) {
            for (MethodInfo declaredMethod : method.declaringClass().methods()) {
                if (!declaredMethod.isSynthetic() && declaredMethod.name().equals(method.name())
                        && declaredMethod.descriptorParameterTypes().equals(method.descriptorParameterTypes())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addInterceptedEndpoints(List<EagerSecurityInterceptorBindingBuildItem> interceptorBindings,
            IndexView index, AnnotationTarget.Kind appliesTo, Map<DotName, Map<String, List<MethodInfo>>> result,
            Map<AnnotationTarget, List<EagerSecurityInterceptorBindingBuildItem>> cache,
            Predicate<ClassInfo> hasClassLevelSecurity,
            Map<DotName, Map<String, Set<String>>> classResult) {
        for (EagerSecurityInterceptorBindingBuildItem interceptorBinding : interceptorBindings) {
            for (DotName annotationBinding : interceptorBinding.getAnnotationBindings()) {
                Map<String, List<MethodInfo>> bindingValueToInterceptedMethods = new HashMap<>();
                Map<String, Set<String>> bindingValueToInterceptedClasses = new HashMap<>();
                final Collection<AnnotationInstance> annotationInstances;
                if (interceptorBinding.allowToRepeatThisInterceptorBinding()) {
                    annotationInstances = index.getAnnotationsWithRepeatable(annotationBinding, index);
                } else {
                    annotationInstances = index.getAnnotations(annotationBinding);
                }
                for (AnnotationInstance annotation : annotationInstances) {
                    if (annotation.target().kind() != appliesTo) {
                        continue;
                    }
                    if (annotation.target().kind() == AnnotationTarget.Kind.CLASS) {
                        ClassInfo interceptedClass = annotation.target().asClass();
                        if (interceptedClass.isAnnotation()) {
                            // currently we don't support meta-annotations
                            // this is the easiest way to avoid detecting @HttpAuthenticationMechanism on @BasicAuthentication
                            continue;
                        }

                        if (hasClassLevelSecurity.test(interceptedClass)) {
                            // endpoint can only be annotated with one of @Basic, @Form, ...
                            // however combining @CodeFlow and @Tenant is supported
                            var appliedBindings = cache.computeIfAbsent(interceptedClass, a -> new ArrayList<>());
                            if (appliedBindings.contains(interceptorBinding)) {
                                if (!interceptorBinding.allowToRepeatThisInterceptorBinding()) {
                                    throw new RuntimeException(
                                            "Only one of the '%s' annotations can be applied on the '%s' class".formatted(
                                                    Arrays.toString(interceptorBinding.getAnnotationBindings()),
                                                    interceptedClass));
                                }
                            } else {
                                appliedBindings.add(interceptorBinding);
                            }

                            // don't apply security interceptor on individual methods, but on the class-level instead
                            bindingValueToInterceptedClasses
                                    .computeIfAbsent(interceptorBinding.getBindingValue(annotation, annotationBinding,
                                            interceptedClass), s -> new HashSet<>())
                                    .add(interceptedClass.name().toString());
                            continue;
                        }

                        for (MethodInfo method : interceptedClass.methods()) {
                            if (hasProperEndpointModifiers(method)) {
                                // avoid situation when resource method is annotated with @Basic, class is annotated
                                // with @Bearer, and we apply the @Bearer annotation
                                boolean interceptorBindingNotAppliedOnMethodLevel = !cache.containsKey(method)
                                        || !cache.get(method).contains(interceptorBinding);

                                if (interceptorBindingNotAppliedOnMethodLevel) {
                                    addInterceptedEndpoint(method, annotation, annotationBinding,
                                            bindingValueToInterceptedMethods, interceptorBinding);
                                }
                            }
                        }
                    } else {
                        MethodInfo mi = annotation.target().asMethod();
                        if (isBridgeWithSameParameterTypes(mi)) {
                            // the bridge lacks class-level interceptor bindings and would replace the endpoint interceptor
                            continue;
                        }

                        if (hasClassLevelSecurity.test(mi.declaringClass())) {
                            throw new RuntimeException(
                                    ("Security annotations '%s' cannot be applied on the '%s' method, "
                                            + "please move the annotations to the class-level instead").formatted(
                                                    Arrays.toString(Arrays.stream(interceptorBinding.getAnnotationBindings())
                                                            .toArray()),
                                                    toTargetName(mi)));
                        } else {
                            // only allow to combine interceptor bindings on endpoints if we explicitly support it
                            var appliedBindings = cache.computeIfAbsent(mi, a -> new ArrayList<>());
                            if (appliedBindings.contains(interceptorBinding)) {
                                if (!interceptorBinding.allowToRepeatThisInterceptorBinding()) {
                                    throw new RuntimeException(
                                            "Only one of the '%s' annotations can be applied on the '%s' method".formatted(
                                                    Arrays.toString(interceptorBinding.getAnnotationBindings()),
                                                    toTargetName(mi)));
                                }
                            } else {
                                appliedBindings.add(interceptorBinding);
                            }
                        }

                        addInterceptedEndpoint(mi, annotation, annotationBinding, bindingValueToInterceptedMethods,
                                interceptorBinding);
                    }
                }
                if (!bindingValueToInterceptedMethods.isEmpty()) {
                    result.compute(annotationBinding, (key, existingMap) -> {
                        if (existingMap == null) {
                            return bindingValueToInterceptedMethods;
                        } else {
                            bindingValueToInterceptedMethods.forEach((annotationValue, methods) -> existingMap
                                    .computeIfAbsent(annotationValue, a -> new ArrayList<>()).addAll(methods));
                            return existingMap;
                        }
                    });
                }
                if (!bindingValueToInterceptedClasses.isEmpty()) {
                    classResult.compute(annotationBinding, (key, existingMap) -> {
                        if (existingMap == null) {
                            return bindingValueToInterceptedClasses;
                        } else {
                            bindingValueToInterceptedClasses.forEach((annotationValue, classes) -> existingMap
                                    .computeIfAbsent(annotationValue, a -> new HashSet<>()).addAll(classes));
                            return existingMap;
                        }
                    });
                }
            }
        }
    }

    private static void addInterceptedEndpoint(MethodInfo classEndpoint, AnnotationInstance annotationInstance,
            DotName annotation, Map<String, List<MethodInfo>> bindingValueToInterceptedMethods,
            EagerSecurityInterceptorBindingBuildItem interceptorBinding) {
        bindingValueToInterceptedMethods
                .computeIfAbsent(interceptorBinding.getBindingValue(annotationInstance, annotation, classEndpoint),
                        s -> new ArrayList<>())
                .add(classEndpoint);
    }

    static class IsApplicationBasicAuthRequired implements BooleanSupplier {
        private final boolean required;

        public IsApplicationBasicAuthRequired(VertxHttpBuildTimeConfig httpBuildTimeConfig,
                ManagementInterfaceBuildTimeConfig managementBuildTimeConfig) {
            required = applicationBasicAuthRequired(httpBuildTimeConfig, managementBuildTimeConfig);
        }

        @Override
        public boolean getAsBoolean() {
            return required;
        }
    }

    static final class AlwaysPropagateSecurityIdentity implements BooleanSupplier {

        private final boolean alwaysPropagateSecurityIdentity;

        AlwaysPropagateSecurityIdentity(VertxHttpBuildTimeConfig buildTimeConfig) {
            this.alwaysPropagateSecurityIdentity = buildTimeConfig.auth().propagateSecurityIdentity();
        }

        @Override
        public boolean getAsBoolean() {
            return alwaysPropagateSecurityIdentity;
        }
    }

    /**
     * Ordering-only build item produced by {@link #initializeHttpSecurity}. Bytecode recorders that consume it
     * run after the {@link HttpSecurityConfiguration} service.
     */
    static final class HttpSecurityConfigSetupCompleteBuildItem extends EmptyBuildItem {
    }

}
