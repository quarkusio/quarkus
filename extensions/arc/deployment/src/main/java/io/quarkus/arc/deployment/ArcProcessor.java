package io.quarkus.arc.deployment;

import static io.quarkus.deployment.annotations.ExecutionTime.STATIC_INIT;

import java.lang.constant.ClassDesc;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.AmbiguousResolutionException;
import jakarta.enterprise.inject.UnsatisfiedResolutionException;

import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.ClassInfo.NestingType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.FieldInfo;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;
import org.jboss.logging.Logger;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.ArcInitConfig;
import io.quarkus.arc.AsyncObserverExceptionHandler;
import io.quarkus.arc.CurrentContextFactory;
import io.quarkus.arc.deployment.BeanRegistrationPhaseBuildItem.BeanConfiguratorBuildItem;
import io.quarkus.arc.deployment.ContextRegistrationPhaseBuildItem.ContextConfiguratorBuildItem;
import io.quarkus.arc.deployment.ObserverRegistrationPhaseBuildItem.ObserverConfiguratorBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem.BeanClassAnnotationExclusion;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem.BeanClassNameExclusion;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem.BeanTypeExclusion;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem.ValidationErrorBuildItem;
import io.quarkus.arc.processor.AlternativePriorities;
import io.quarkus.arc.processor.AnnotationsTransformer;
import io.quarkus.arc.processor.BeanConfigurator;
import io.quarkus.arc.processor.BeanDefiningAnnotation;
import io.quarkus.arc.processor.BeanDeployment;
import io.quarkus.arc.processor.BeanDeploymentValidator;
import io.quarkus.arc.processor.BeanInfo;
import io.quarkus.arc.processor.BeanProcessor;
import io.quarkus.arc.processor.BeanRegistrar;
import io.quarkus.arc.processor.BeanResolver;
import io.quarkus.arc.processor.BytecodeTransformer;
import io.quarkus.arc.processor.ContextConfigurator;
import io.quarkus.arc.processor.ContextRegistrar;
import io.quarkus.arc.processor.DotNames;
import io.quarkus.arc.processor.ObserverConfigurator;
import io.quarkus.arc.processor.ObserverRegistrar;
import io.quarkus.arc.processor.ReflectionRegistration;
import io.quarkus.arc.processor.ResourceOutput;
import io.quarkus.arc.processor.StereotypeInfo;
import io.quarkus.arc.runtime.AdditionalBean;
import io.quarkus.arc.runtime.ArcRecorder;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.arc.runtime.LaunchModeProducer;
import io.quarkus.arc.runtime.LoggerProducer;
import io.quarkus.arc.runtime.appcds.JvmStartupOptimizerArchiveRecorder;
import io.quarkus.arc.runtime.context.ArcContextProvider;
import io.quarkus.arc.shutdown.ArcShutdownListener;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.DebugConfig;
import io.quarkus.deployment.Feature;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Consume;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.AdditionalApplicationArchiveMarkerBuildItem;
import io.quarkus.deployment.builditem.ApplicationClassPredicateBuildItem;
import io.quarkus.deployment.builditem.ApplicationIndexBuildItem;
import io.quarkus.deployment.builditem.BytecodeTransformerBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.ExecutorBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.GeneratedClassBuildItem;
import io.quarkus.deployment.builditem.GeneratedServiceProviderBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.LiveReloadBuildItem;
import io.quarkus.deployment.builditem.ShutdownListenerBuildItem;
import io.quarkus.deployment.builditem.TestClassPredicateBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ConstantBootstrapBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveFieldBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveMethodBuildItem;
import io.quarkus.deployment.pkg.builditem.JvmStartupOptimizerArchiveRequestedBuildItem;
import io.quarkus.deployment.shutdown.ShutdownBuildTimeConfig;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import io.quarkus.runtime.test.TestApplicationClassPredicate;
import io.quarkus.smallrye.context.deployment.spi.ThreadContextProviderBuildItem;

/**
 * This class contains build steps that trigger various phases of the bean processing.
 * <p>
 * Other build steps can either register "configuring" build items, such as {@link AdditionalBeanBuildItem} or inject build
 * items representing particular phases:
 * <ol>
 * <li>{@link ContextRegistrationPhaseBuildItem}</li>
 * <li>{@link BeanRegistrationPhaseBuildItem}</li>
 * <li>{@link ObserverRegistrationPhaseBuildItem}</li>
 * <li>{@link ValidationPhaseBuildItem}</li>
 * </ol>
 * These build items are especially useful if an extension needs to produce other build items within the given phase.
 *
 * @see BeanProcessor
 */
public class ArcProcessor {

    private static final Logger LOGGER = Logger.getLogger(ArcProcessor.class);

    static final DotName ADDITIONAL_BEAN = DotName.createSimple(AdditionalBean.class.getName());
    static final DotName ASYNC_OBSERVER_EXCEPTION_HANDLER = DotName.createSimple(AsyncObserverExceptionHandler.class.getName());

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(Feature.CDI);
    }

    @BuildStep
    BuildCompatibleExtensionsBuildItem buildCompatibleExtensions() {
        return new BuildCompatibleExtensionsBuildItem();
    }

    @BuildStep
    AdditionalBeanBuildItem quarkusApplication(CombinedIndexBuildItem combinedIndex) {
        List<String> quarkusApplications = new ArrayList<>();
        for (ClassInfo quarkusApplication : combinedIndex.getIndex()
                .getAllKnownImplementors(DotName.createSimple(QuarkusApplication.class.getName()))) {
            if (quarkusApplication.declaredAnnotation(DotNames.DECORATOR) == null) {
                quarkusApplications.add(quarkusApplication.name().toString());
            }
        }

        return AdditionalBeanBuildItem.builder().setUnremovable()
                .setDefaultScope(DotName.createSimple(ApplicationScoped.class.getName()))
                .addBeanClasses(quarkusApplications)
                .build();
    }

    // PHASE 1 - build BeanProcessor
    @BuildStep
    public ContextRegistrationPhaseBuildItem initialize(
            ArcConfig arcConfig,
            DebugConfig debugConfig,
            BeanArchiveIndexBuildItem beanArchiveIndex,
            CombinedIndexBuildItem combinedIndex,
            ApplicationIndexBuildItem applicationIndex,
            BuildCompatibleExtensionsBuildItem buildCompatibleExtensions,
            List<ExcludedTypeBuildItem> excludedTypes,
            List<AnnotationsTransformerBuildItem> annotationTransformers,
            List<InjectionPointTransformerBuildItem> injectionPointTransformers,
            List<ObserverTransformerBuildItem> observerTransformers,
            List<InterceptorBindingRegistrarBuildItem> interceptorBindingRegistrars,
            List<QualifierRegistrarBuildItem> qualifierRegistrars,
            List<StereotypeRegistrarBuildItem> stereotypeRegistrars,
            List<ApplicationClassPredicateBuildItem> applicationClassPredicates,
            List<AdditionalBeanBuildItem> additionalBeans,
            List<ResourceAnnotationBuildItem> resourceAnnotations,
            List<BeanDefiningAnnotationBuildItem> additionalBeanDefiningAnnotations,
            List<SuppressConditionGeneratorBuildItem> suppressConditionGenerators,
            Optional<TestClassPredicateBuildItem> testClassPredicate,
            Capabilities capabilities,
            CustomScopeAnnotationsBuildItem customScopes,
            LaunchModeBuildItem launchModeBuildItem,
            BuildProducer<CompletedApplicationClassPredicateBuildItem> applicationClassPredicateProducer) {

        if (!arcConfig.isRemoveUnusedBeansFieldValid()) {
            throw new IllegalArgumentException("Invalid configuration value set for 'quarkus.arc.remove-unused-beans'." +
                    " Please use one of " + ArcConfig.ALLOWED_REMOVE_UNUSED_BEANS_VALUES);
        }

        // bean type -> default scope (may be null)
        Map<String, DotName> additionalBeanTypes = new HashMap<>();
        for (AdditionalBeanBuildItem additionalBean : additionalBeans) {
            DotName defaultScope = additionalBean.getDefaultScope();
            for (String beanClass : additionalBean.getBeanClasses()) {
                DotName existingDefaultScope = additionalBeanTypes.get(beanClass);
                if (existingDefaultScope != null && defaultScope != null && !existingDefaultScope.equals(defaultScope)) {
                    throw new IllegalStateException("Different default scopes defined for additional bean class: " + beanClass
                            + "\n\t - scopes: " + defaultScope + " and "
                            + existingDefaultScope);
                }
                additionalBeanTypes.put(beanClass, defaultScope);
            }
        }

        Set<DotName> generatedClassNames = beanArchiveIndex.getGeneratedClassNames();
        IndexView index = beanArchiveIndex.getIndex();
        BeanProcessor.Builder builder = BeanProcessor.builder();
        IndexView applicationClassesIndex = applicationIndex.getIndex();
        Predicate<DotName> applicationClassPredicate = new AbstractCompositeApplicationClassesPredicate<DotName>(
                applicationClassesIndex, generatedClassNames, applicationClassPredicates, testClassPredicate) {
            @Override
            protected DotName getDotName(DotName dotName) {
                return dotName;
            }
        };
        applicationClassPredicateProducer.produce(new CompletedApplicationClassPredicateBuildItem(applicationClassPredicate));
        builder.setApplicationClassPredicate(applicationClassPredicate);

        builder.addAnnotationTransformation(new AnnotationsTransformer() {

            @Override
            public boolean appliesTo(AnnotationTarget.Kind kind) {
                return AnnotationTarget.Kind.CLASS == kind;
            }

            @Override
            public void transform(TransformationContext transformationContext) {
                ClassInfo beanClass = transformationContext.getTarget().asClass();
                String beanClassName = beanClass.name().toString();
                if (!additionalBeanTypes.containsKey(beanClassName)) {
                    // Not an additional bean type
                    return;
                }
                if (customScopes.isScopeDeclaredOn(beanClass)) {
                    // If it declares a scope no action is needed
                    return;
                }
                if (customScopes.isScopeIn(transformationContext.getAnnotations())) {
                    // if one of annotations (even if added via transformer) is a scope, no action is needed
                    return;
                }
                DotName defaultScope = additionalBeanTypes.get(beanClassName);
                if (defaultScope != null) {
                    transformationContext.transform().add(defaultScope).done();
                } else {
                    if (!beanClass.annotationsMap().containsKey(ADDITIONAL_BEAN)) {
                        // Add special stereotype is added so that @Dependent is automatically used even if no scope is declared
                        // Otherwise the bean class would be ignored during bean discovery
                        transformationContext.transform().add(ADDITIONAL_BEAN).done();
                    }
                }
            }
        });

        builder.setComputingBeanArchiveIndex(index);
        builder.setImmutableBeanArchiveIndex(beanArchiveIndex.getImmutableIndex());
        builder.setApplicationIndex(combinedIndex.getIndex());
        List<BeanDefiningAnnotation> beanDefiningAnnotations = additionalBeanDefiningAnnotations.stream()
                .map((s) -> new BeanDefiningAnnotation(s.getName(), s.getDefaultScope())).collect(Collectors.toList());
        beanDefiningAnnotations.add(new BeanDefiningAnnotation(ADDITIONAL_BEAN, null));
        builder.setAdditionalBeanDefiningAnnotations(beanDefiningAnnotations);
        builder.addResourceAnnotations(
                resourceAnnotations.stream().map(ResourceAnnotationBuildItem::getName).collect(Collectors.toList()));
        // register all annotation transformers
        for (AnnotationsTransformerBuildItem transformer : annotationTransformers) {
            builder.addAnnotationTransformation(transformer.getAnnotationTransformation());
        }
        // register all injection point transformers
        for (InjectionPointTransformerBuildItem transformer : injectionPointTransformers) {
            builder.addInjectionPointTransformer(transformer.getInjectionPointsTransformer());
        }
        // register all observer transformers
        for (ObserverTransformerBuildItem transformer : observerTransformers) {
            builder.addObserverTransformer(transformer.getInstance());
        }
        // register additional interceptor bindings
        for (InterceptorBindingRegistrarBuildItem registrar : interceptorBindingRegistrars) {
            builder.addInterceptorBindingRegistrar(registrar.getInterceptorBindingRegistrar());
        }
        // register additional qualifiers
        for (QualifierRegistrarBuildItem registrar : qualifierRegistrars) {
            builder.addQualifierRegistrar(registrar.getQualifierRegistrar());
        }
        // register additional stereotypes
        for (StereotypeRegistrarBuildItem registrar : stereotypeRegistrars) {
            builder.addStereotypeRegistrar(registrar.getStereotypeRegistrar());
        }
        builder.setRemoveUnusedBeans(arcConfig.shouldEnableBeanRemoval());
        if (arcConfig.shouldOnlyKeepAppBeans()) {
            builder.addRemovalExclusion(new AbstractCompositeApplicationClassesPredicate<BeanInfo>(
                    applicationClassesIndex, generatedClassNames, applicationClassPredicates, testClassPredicate) {
                @Override
                protected DotName getDotName(BeanInfo bean) {
                    return bean.getBeanClass();
                }
            });
        }
        builder.addRemovalExclusion(new BeanTypeExclusion(DotName.createSimple(TestApplicationClassPredicate.class.getName())));
        for (AdditionalBeanBuildItem additionalBean : additionalBeans) {
            if (!additionalBean.isRemovable()) {
                for (String beanClass : additionalBean.getBeanClasses()) {
                    builder.addRemovalExclusion(new BeanClassNameExclusion(beanClass));
                }
            }
        }
        for (BeanDefiningAnnotationBuildItem annotation : additionalBeanDefiningAnnotations) {
            if (!annotation.isRemovable()) {
                builder.addRemovalExclusion(new BeanClassAnnotationExclusion(annotation.getName()));
            }
        }
        // unremovable beans specified in application.properties
        if (arcConfig.unremovableTypes().isPresent()) {
            List<Predicate<ClassInfo>> classPredicates = initClassPredicates(arcConfig.unremovableTypes().get());
            builder.addRemovalExclusion(new Predicate<BeanInfo>() {
                @Override
                public boolean test(BeanInfo beanInfo) {
                    ClassInfo beanClass = beanInfo.getImplClazz();
                    if (beanClass != null) {
                        // if any of the predicates match, we make the given bean unremovable
                        for (Predicate<ClassInfo> predicate : classPredicates) {
                            if (predicate.test(beanClass)) {
                                return true;
                            }
                        }
                    }
                    return false;
                }
            });
        }
        if (testClassPredicate.isPresent()) {
            builder.addRemovalExclusion(new Predicate<BeanInfo>() {
                @Override
                public boolean test(BeanInfo bean) {
                    return testClassPredicate.get().getPredicate().test(bean.getBeanClass().toString());
                }
            });
        }
        builder.setTransformUnproxyableClasses(arcConfig.transformUnproxyableClasses());
        builder.setTransformPrivateInjectedFields(arcConfig.transformPrivateInjectedFields());
        builder.setFailOnInterceptedPrivateMethod(arcConfig.failOnInterceptedPrivateMethod());
        builder.setJtaCapabilities(capabilities.isPresent(Capability.TRANSACTIONS));
        builder.setGenerateSources(debugConfig.generatedSourcesDir().isPresent());
        builder.setAllowMocking(launchModeBuildItem.getLaunchMode() == LaunchMode.TEST);
        builder.setStrictCompatibility(arcConfig.strictCompatibility());

        if (arcConfig.selectedAlternatives().isPresent()) {
            final List<Predicate<ClassInfo>> selectedAlternatives = initClassPredicates(
                    arcConfig.selectedAlternatives().get());
            builder.setAlternativePriorities(new AlternativePriorities() {

                @Override
                public Integer compute(AnnotationTarget target, Collection<StereotypeInfo> stereotypes) {
                    ClassInfo clazz;
                    switch (target.kind()) {
                        case CLASS:
                            clazz = target.asClass();
                            break;
                        case FIELD:
                            clazz = target.asField().declaringClass();
                            break;
                        case METHOD:
                            clazz = target.asMethod().declaringClass();
                            break;
                        default:
                            return null;
                    }
                    if (selectedAlternatives.stream().anyMatch(p -> p.test(clazz))) {
                        return Integer.MAX_VALUE;
                    }
                    if (!stereotypes.isEmpty()) {
                        for (StereotypeInfo stereotype : stereotypes) {
                            if (selectedAlternatives.stream().anyMatch(p -> p.test(stereotype.getTarget()))) {
                                return Integer.MAX_VALUE;
                            }
                        }
                    }
                    return null;
                }
            });
        }

        if (arcConfig.excludeTypes().isPresent()) {
            for (Predicate<ClassInfo> predicate : initClassPredicates(
                    arcConfig.excludeTypes().get())) {
                builder.addExcludeType(predicate);
            }
        }
        if (!excludedTypes.isEmpty()) {
            for (Predicate<ClassInfo> predicate : initClassPredicates(
                    excludedTypes.stream().map(ExcludedTypeBuildItem::getMatch).collect(Collectors.toList()))) {
                builder.addExcludeType(predicate);
            }
        }
        if (launchModeBuildItem.getLaunchMode() == LaunchMode.TEST) {
            builder.addExcludeType(createQuarkusComponentTestExcludePredicate(index));
        }

        for (SuppressConditionGeneratorBuildItem generator : suppressConditionGenerators) {
            builder.addSuppressConditionGenerator(generator.getGenerator());
        }

        builder.setBuildCompatibleExtensions(buildCompatibleExtensions.entrypoint);
        builder.setOptimizeContexts(new Predicate<BeanDeployment>() {
            @Override
            public boolean test(BeanDeployment deployment) {
                switch (arcConfig.optimizeContexts()) {
                    case TRUE:
                        return true;
                    case FALSE:
                        return false;
                    case AUTO:
                        // Optimize the context if there is less than 1000 beans in the app
                        // Note that removed beans are excluded
                        return deployment.getBeans().size() < 1000;
                    default:
                        throw new IllegalArgumentException("Unexpected value: " + arcConfig.optimizeContexts());
                }
            }
        });

        // async handlers
        arcConfig.asyncHandler().forEach((asyncType, asyncHandler) -> {
            DotName asyncTypeName = DotName.createSimple(asyncType);
            ClassInfo asyncHandlerClass = index.getClassByName(asyncHandler);

            if (asyncHandlerClass == null) {
                throw new IllegalArgumentException("Async handler class '" + asyncHandler + "' not found in the index");
            }

            boolean ok = false;
            for (Type iface : asyncHandlerClass.interfaceTypes()) {
                if (iface.name().equals(DotNames.ASYNC_HANDLER_RETURN_TYPE)
                        && iface.kind() == Type.Kind.PARAMETERIZED_TYPE
                        && iface.asParameterizedType().arguments().get(0).name().equals(asyncTypeName)) {
                    ok = true;
                } else if (iface.name().equals(DotNames.ASYNC_HANDLER_PARAMETER_TYPE)
                        && iface.kind() == Type.Kind.PARAMETERIZED_TYPE
                        && iface.asParameterizedType().arguments().get(0).name().equals(asyncTypeName)) {
                    ok = true;
                }
            }
            if (!ok) {
                throw new IllegalArgumentException("Async handler '" + asyncHandler + "' configured for '" + asyncType
                        + "' but implements neither AsyncHandler.ReturnType<" + asyncType
                        + "> nor AsyncHandler.ParameterType<" + asyncType + ">");
            }

            try {
                builder.addAsyncHandler(Thread.currentThread().getContextClassLoader().loadClass(asyncHandler));
            } catch (ClassNotFoundException e) {
                throw new RuntimeException(e);
            }
        });

        BeanProcessor beanProcessor = builder.build();
        ContextRegistrar.RegistrationContext context = beanProcessor.registerCustomContexts();
        return new ContextRegistrationPhaseBuildItem(context, beanProcessor);
    }

    // PHASE 2 - register all beans
    @BuildStep
    public BeanRegistrationPhaseBuildItem registerBeans(ContextRegistrationPhaseBuildItem contextRegistrationPhase,
            List<ContextConfiguratorBuildItem> contextConfigurationRegistry,
            BuildProducer<InterceptorResolverBuildItem> interceptorResolver,
            BuildProducer<BeanDiscoveryFinishedBuildItem> beanDiscoveryFinished,
            BuildProducer<TransformedAnnotationsBuildItem> transformedAnnotations,
            BuildProducer<InvokerFactoryBuildItem> invokerFactory) {

        for (ContextConfiguratorBuildItem contextConfigurator : contextConfigurationRegistry) {
            for (ContextConfigurator value : contextConfigurator.getValues()) {
                // Just make sure the configurator is processed
                value.done();
            }
        }
        BeanProcessor beanProcessor = contextRegistrationPhase.getBeanProcessor();
        beanProcessor.registerScopes();
        BeanRegistrar.RegistrationContext registrationContext = beanProcessor.registerBeans();
        BeanDeployment beanDeployment = beanProcessor.getBeanDeployment();
        interceptorResolver.produce(new InterceptorResolverBuildItem(beanDeployment));
        beanDiscoveryFinished.produce(new BeanDiscoveryFinishedBuildItem(beanDeployment));
        transformedAnnotations.produce(new TransformedAnnotationsBuildItem(beanDeployment));
        invokerFactory.produce(new InvokerFactoryBuildItem(beanDeployment));

        return new BeanRegistrationPhaseBuildItem(registrationContext, beanProcessor);
    }

    // PHASE 3 - register synthetic observers
    @BuildStep
    public ObserverRegistrationPhaseBuildItem registerSyntheticObservers(BeanRegistrationPhaseBuildItem beanRegistrationPhase,
            List<BeanConfiguratorBuildItem> beanConfigurators,
            BuildProducer<ReflectiveMethodBuildItem> reflectiveMethods,
            BuildProducer<ReflectiveFieldBuildItem> reflectiveFields,
            BuildProducer<UnremovableBeanBuildItem> unremovableBeans,
            BuildProducer<ValidationPhaseBuildItem.ValidationErrorBuildItem> validationErrors) {

        for (BeanConfiguratorBuildItem configurator : beanConfigurators) {
            // Just make sure the configurator is processed
            configurator.getValues().forEach(BeanConfigurator::done);
        }

        BeanProcessor beanProcessor = beanRegistrationPhase.getBeanProcessor();
        beanProcessor.registerSyntheticInjectionPoints(beanRegistrationPhase.getContext());

        ObserverRegistrar.RegistrationContext registrationContext = beanProcessor.registerSyntheticObservers();
        return new ObserverRegistrationPhaseBuildItem(registrationContext, beanProcessor);
    }

    // PHASE 4 - initialize and validate the bean deployment
    @BuildStep
    public ValidationPhaseBuildItem validate(ObserverRegistrationPhaseBuildItem observerRegistrationPhase,
            List<ObserverConfiguratorBuildItem> observerConfigurationRegistry,
            List<UnremovableBeanBuildItem> unremovableBeans,
            BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformer,
            BuildProducer<SynthesisFinishedBuildItem> synthesisFinished) {

        for (ObserverConfiguratorBuildItem configurator : observerConfigurationRegistry) {
            // Just make sure the configurator is processed
            configurator.getValues().forEach(ObserverConfigurator::done);
        }

        BeanProcessor beanProcessor = observerRegistrationPhase.getBeanProcessor();
        beanProcessor.synthesisFinished();
        synthesisFinished.produce(new SynthesisFinishedBuildItem(beanProcessor.getBeanDeployment()));

        Consumer<BytecodeTransformer> bytecodeTransformerConsumer = new BytecodeTransformerConsumer(bytecodeTransformer);

        beanProcessor.initialize(bytecodeTransformerConsumer,
                unremovableBeans.stream().map(UnremovableBeanBuildItem::getPredicate).collect(Collectors.toList()));
        BeanDeploymentValidator.ValidationContext validationContext = beanProcessor.validate(bytecodeTransformerConsumer);

        return new ValidationPhaseBuildItem(validationContext, beanProcessor);
    }

    // PHASE 5 - generate resources
    @BuildStep
    @Produce(ResourcesGeneratedPhaseBuildItem.class)
    public void generateResources(ArcConfig config,
            ValidationPhaseBuildItem validationPhase,
            List<ValidationPhaseBuildItem.ValidationErrorBuildItem> validationErrors,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClasses,
            BuildProducer<ReflectiveMethodBuildItem> reflectiveMethods,
            BuildProducer<ReflectiveFieldBuildItem> reflectiveFields,
            BuildProducer<GeneratedClassBuildItem> generatedClass,
            BuildProducer<ConstantBootstrapBuildItem> constantBootstraps,
            LiveReloadBuildItem liveReloadBuildItem,
            BuildProducer<GeneratedServiceProviderBuildItem> generatedServiceProviders,
            BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformer,
            List<ReflectiveBeanClassBuildItem> reflectiveBeanClasses,
            ExecutorService buildExecutor) throws Exception {

        for (ValidationErrorBuildItem validationError : validationErrors) {
            for (Throwable error : validationError.getValues()) {
                validationPhase.getContext().addDeploymentProblem(error);
            }
        }

        BeanProcessor beanProcessor = validationPhase.getBeanProcessor();
        beanProcessor.processValidationErrors(validationPhase.getContext());
        ExistingClasses existingClasses = liveReloadBuildItem.getContextObject(ExistingClasses.class);
        if (existingClasses == null || !liveReloadBuildItem.isLiveReload()) {
            // Reset the data if there is no context object or if the first start was unsuccessful
            existingClasses = new ExistingClasses();
            liveReloadBuildItem.setContextObject(ExistingClasses.class, existingClasses);
        }

        Consumer<BytecodeTransformer> bytecodeTransformerConsumer = new BytecodeTransformerConsumer(bytecodeTransformer);
        Set<DotName> reflectiveBeanClassesNames = reflectiveBeanClasses.stream().map(ReflectiveBeanClassBuildItem::getClassName)
                .collect(Collectors.toSet());

        boolean parallelResourceGeneration = Boolean
                .parseBoolean(System.getProperty("quarkus.arc.parallel-resource-generation", "true"));
        long start = System.nanoTime();
        ExecutorService executor = parallelResourceGeneration ? buildExecutor : null;
        List<ResourceOutput.Resource> resources;
        resources = beanProcessor.generateResources(new ReflectionRegistration() {

            @Override
            public void registerMethod(String declaringClass, String name, String... params) {
                reflectiveMethods.produce(new ReflectiveMethodBuildItem(getClass().getName(), declaringClass, name, params));
            }

            @Override
            public void registerMethod(MethodInfo methodInfo) {
                reflectiveMethods.produce(new ReflectiveMethodBuildItem(getClass().getName(), methodInfo));
            }

            @Override
            public void registerField(FieldInfo fieldInfo) {
                reflectiveFields.produce(new ReflectiveFieldBuildItem(getClass().getName(), fieldInfo));
            }

            @Override
            public void registerClientProxy(DotName beanClassName, String clientProxyName) {
                if (reflectiveBeanClassesNames.contains(beanClassName)) {
                    // Fields should never be registered for client proxies
                    reflectiveClasses
                            .produce(ReflectiveClassBuildItem.builder(clientProxyName)
                                    .reason(getClass().getName())
                                    .methods().build());
                }
            }

            @Override
            public void registerSubclass(DotName beanClassName, String subclassName) {
                if (reflectiveBeanClassesNames.contains(beanClassName)) {
                    // Fields should never be registered for subclasses
                    reflectiveClasses
                            .produce(ReflectiveClassBuildItem.builder(subclassName)
                                    .reason(getClass().getName())
                                    .methods().build());
                }
            }

        }, existingClasses.existingClasses, bytecodeTransformerConsumer,
                config.shouldEnableBeanRemoval() && config.detectUnusedFalsePositives(), executor);

        for (ResourceOutput.Resource resource : resources) {
            switch (resource.getType()) {
                case JAVA_CLASS:
                    LOGGER.debugf("Add %s class: %s", (resource.isApplicationClass() ? "APP" : "FWK"),
                            resource.getFullyQualifiedName());
                    generatedClass.produce(new GeneratedClassBuildItem(resource.isApplicationClass(), resource.getName(),
                            resource.getData(), resource.getSource()));
                    for (ResourceOutput.Resource.BootstrapMethod bootstrap : resource.getBootstrapMethods()) {
                        constantBootstraps.produce(new ConstantBootstrapBuildItem(null,
                                ClassDesc.of(resource.getFullyQualifiedName()), bootstrap.name(), bootstrap.type()));
                    }
                    if (!resource.isApplicationClass()) {
                        existingClasses.existingClasses.add(resource.getName());
                    }
                    break;
                case SERVICE_PROVIDER:
                    generatedServiceProviders.produce(new GeneratedServiceProviderBuildItem(
                            resource.getName(),
                            new String(resource.getData(), StandardCharsets.UTF_8).trim()));
                    break;
                default:
                    break;
            }
        }
        LOGGER.debugf("Generated %s resources in %s ms", resources.size(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));

        // Register all qualifiers for reflection to support type-safe resolution at runtime in native image
        final var qualifiers = beanProcessor.getBeanDeployment().getQualifiers();
        final var bindings = beanProcessor.getBeanDeployment().getInterceptorBindings();
        Collection<String> forReflection = new ArrayList<>(qualifiers.size() + bindings.size());
        for (ClassInfo qualifier : qualifiers) {
            forReflection.add(qualifier.name().toString());
        }

        // Register all interceptor bindings for reflection so that AnnotationLiteral.equals() works in a native image
        for (ClassInfo binding : bindings) {
            forReflection.add(binding.name().toString());
        }

        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(forReflection)
                .reason(getClass().getName())
                .methods().build());
    }

    // PHASE 6 - initialize the container
    @BuildStep
    @Consume(ResourcesGeneratedPhaseBuildItem.class)
    public void initializeContainer(ArcConfig config, ServiceRegistrar reg,
            Optional<CurrentContextFactoryBuildItem> currentContextFactory,
            LaunchModeBuildItem launchMode) {
        boolean strictCompat = config.strictCompatibility();
        boolean testMode = launchMode.isTest();
        reg
                .forService(ArcContainer.class)
                .atPhase(Phase.STATIC_INIT)
                .afterBuildItem(ResourcesGeneratedPhaseBuildItem.class)
                .request(CurrentContextFactory.class)
                .onStart((ctx, factoryOpt) -> {
                    ArcInitConfig.Builder b = ArcInitConfig.builder()
                            .setCurrentContextFactory(factoryOpt.orElse(null))
                            .setStrictCompatibility(strictCompat)
                            .setTestMode(testMode);
                    ArcContainer container = Arc.initialize(b.build());
                    // This service initialized the container, so it must also guarantee that it is destroyed.
                    // Normally the runtime-init "io.quarkus.arc.beans" service has already done so and this
                    // call does nothing. It matters when the runtime-init graph never ran, as after a
                    // static-init failure.
                    ctx.onStop(ArcRecorder::destroyContainer);
                    return container;
                });
    }

    /**
     * Register the service that owns the lifetime of the CDI bean instances. That is distinct from the
     * lifetime of the container object, which belongs to the {@link ArcContainer} static-init service above.
     * <p>
     * Beans must be destroyed early in the shutdown sequence, because their destroyers and
     * {@code @PreDestroy} callbacks may use Vert.x, the main thread pool or the context manager, all of which
     * must still be running. Stop order is the reverse of start order, so stopping early means starting late.
     * That is why this is a runtime-init service rather than part of the static-init container service.
     * <p>
     * Anything that beans may use while dying must therefore stop after this service. Each such edge is
     * declared by whichever of the two modules depends on the other. A module that depends on ArC declares
     * {@code before(BeanContainer#BEANS_SERVICE)} itself; edges to modules that ArC depends on, such as the
     * main thread pool in core, are declared here instead.
     *
     * @param reg the service registrar
     */
    @BuildStep
    @Produce(BeanLifetimeBuildItem.class)
    void beanLifetime(ServiceRegistrar reg) {
        reg
                .forService(BeanContainer.BEANS_SERVICE)
                .atPhase(Phase.INFRASTRUCTURE)
                .require(BeanContainer.class)
                // Beans log, and may read configuration, while being destroyed, so everything up to and
                // including the LOGGING phase must stop after this service. The phase marker services are
                // chained, so this single edge covers CONFIG and STATIC_INIT as well.
                .after(Phase.LOGGING)
                // The main thread pool shares this service's phase, so the marker above does not cover it.
                // Beans may submit blocking work to it while being destroyed, and work already running on it
                // must not be interrupted while the resources it uses are still open.
                .after(ScheduledExecutorService.class)
                .onStart((ctx, beanContainer) -> ctx.onStop(ArcRecorder::destroyContainer));
    }

    @BuildStep
    // Ordered after the bean deployment is fully processed (as the ArcContainer service is), so that
    // BeanContainerBuildItem and everything else derived from PreBeanContainerBuildItem are only available
    // once bean registration has completed, which downstream consumers of BeanContainerBuildItem rely upon.
    @Consume(ResourcesGeneratedPhaseBuildItem.class)
    public PreBeanContainerBuildItem createBeanContainer(ServiceRegistrar reg) {
        // BeanContainer is a static-init service wrapping the ArcContainer service. This replaces the
        // former recorder-created-and-aliased value, so consumers can require(BeanContainer.class) and
        // its value flows through the service graph.
        reg
                .forService(BeanContainer.class)
                .atPhase(Phase.STATIC_INIT)
                .require(ArcContainer.class)
                .onStart((ctx, container) -> ArcRecorder.createBeanContainer(container));
        // Hand out a bare recorder proxy for legacy consumers: the listener-firing step below,
        // PreBeanContainerBuildItem consumers, and the downstream BeanContainerBuildItem recorders.
        // For a static-init service, getRecorderProxy also retains the value across the phase boundary.
        return new PreBeanContainerBuildItem(reg.getRecorderProxy(BeanContainer.class));
    }

    @BuildStep
    @Record(STATIC_INIT)
    public void notifyBeanContainerListeners(PreBeanContainerBuildItem preBeanContainer,
            List<BeanContainerListenerBuildItem> beanContainerListenerBuildItems, ArcRecorder recorder) {
        // Fire any BeanContainerListeners contributed by extensions that still use the legacy build item.
        // Consuming PreBeanContainerBuildItem orders this recorder step after the BeanContainer service
        // (which produces that item), so the recorder proxy resolves to the initialized container at runtime.
        recorder.fireBeanContainerListeners(preBeanContainer.getValue(),
                beanContainerListenerBuildItems.stream().map(BeanContainerListenerBuildItem::getBeanContainerListener)
                        .collect(Collectors.toList()));
    }

    @Record(STATIC_INIT)
    @BuildStep
    public void signalBeanContainerReady(JvmStartupOptimizerArchiveRecorder recorder, PreBeanContainerBuildItem bi,
            Optional<JvmStartupOptimizerArchiveRequestedBuildItem> jvmStartupOptimizerArchiveRequested,
            BuildProducer<BeanContainerBuildItem> beanContainerProducer) {
        if (jvmStartupOptimizerArchiveRequested.isPresent()) {
            recorder.controlGenerationAndExit();
        }
        beanContainerProducer.produce(new BeanContainerBuildItem(bi.getValue()));
    }

    @BuildStep
    List<AdditionalApplicationArchiveMarkerBuildItem> marker() {
        return Arrays.asList(new AdditionalApplicationArchiveMarkerBuildItem("META-INF/beans.xml"),
                new AdditionalApplicationArchiveMarkerBuildItem("META-INF/services/jakarta.enterprise.inject.spi.Extension"),
                new AdditionalApplicationArchiveMarkerBuildItem(
                        "META-INF/services/jakarta.enterprise.inject.build.compatible.spi.BuildCompatibleExtension"));
    }

    @BuildStep
    void setupExecutor(ExecutorBuildItem executor, ServiceRegistrar reg) {
        reg
                .forService("io.quarkus.arc.executor")
                .atPhase(Phase.INFRASTRUCTURE)
                .require(ScheduledExecutorService.class)
                .onStart((ctx, exec) -> Arc.setExecutor(exec));
    }

    @BuildStep
    AdditionalBeanBuildItem launchMode() {
        return new AdditionalBeanBuildItem(LaunchModeProducer.class);
    }

    @BuildStep
    AdditionalBeanBuildItem loggerProducer() {
        return new AdditionalBeanBuildItem(LoggerProducer.class);
    }

    @BuildStep
    CustomScopeAnnotationsBuildItem exposeCustomScopeNames(List<CustomScopeBuildItem> customScopes) {
        Set<DotName> names = new HashSet<>();
        for (CustomScopeBuildItem customScope : customScopes) {
            names.add(customScope.getAnnotationName());
        }
        return new CustomScopeAnnotationsBuildItem(names);
    }

    private List<Predicate<ClassInfo>> initClassPredicates(List<String> types) {
        final String packMatch = ".*";
        final String packStarts = ".**";
        List<Predicate<ClassInfo>> predicates = new ArrayList<>();
        for (String val : types) {
            if (val.endsWith(packMatch)) {
                // Package matches
                final String pack = val.substring(0, val.length() - packMatch.length());
                predicates.add(new Predicate<ClassInfo>() {
                    @Override
                    public boolean test(ClassInfo c) {
                        return DotNames.packageName(c.name()).equals(pack);
                    }
                });
            } else if (val.endsWith(packStarts)) {
                // Package starts with
                final String prefix = val.substring(0, val.length() - packStarts.length());
                predicates.add(new Predicate<ClassInfo>() {
                    @Override
                    public boolean test(ClassInfo c) {
                        return DotNames.packageName(c.name()).startsWith(prefix);
                    }
                });
            } else if (val.contains(".")) {
                // Fully qualified name matches
                predicates.add(new Predicate<ClassInfo>() {
                    @Override
                    public boolean test(ClassInfo c) {
                        return c.name().toString().equals(val);
                    }
                });
            } else {
                // Simple name matches
                predicates.add(new Predicate<ClassInfo>() {
                    @Override
                    public boolean test(ClassInfo c) {
                        return DotNames.simpleName(c).equals(val);
                    }
                });
            }
        }
        return predicates;
    }

    @BuildStep
    BeanDefiningAnnotationBuildItem quarkusMain() {
        return new BeanDefiningAnnotationBuildItem(DotName.createSimple(QuarkusMain.class.getName()), DotNames.SINGLETON);
    }

    @BuildStep
    UnremovableBeanBuildItem unremovableAsyncObserverExceptionHandlers() {
        // Make all classes implementing AsyncObserverExceptionHandler unremovable
        return UnremovableBeanBuildItem.beanTypes(Set.of(ASYNC_OBSERVER_EXCEPTION_HANDLER));
    }

    @BuildStep
    void validateAsyncObserverExceptionHandlers(ValidationPhaseBuildItem validationPhase,
            BuildProducer<ValidationErrorBuildItem> errors) {
        BeanResolver resolver = validationPhase.getBeanProcessor().getBeanDeployment().getBeanResolver();
        try {
            BeanInfo bean = resolver.resolveAmbiguity(
                    resolver.resolveBeans(Type.create(ASYNC_OBSERVER_EXCEPTION_HANDLER, org.jboss.jandex.Type.Kind.CLASS)));
            if (bean == null) {
                // This should never happen because of the default impl
                errors.produce(new ValidationErrorBuildItem(
                        new UnsatisfiedResolutionException("AsyncObserverExceptionHandler bean not found")));
            }
        } catch (AmbiguousResolutionException e) {
            errors.produce(new ValidationErrorBuildItem(e));
        }
    }

    @BuildStep
    void registerContextPropagation(ArcConfig config, BuildProducer<ThreadContextProviderBuildItem> threadContextProvider) {
        if (config.contextPropagation().enabled()) {
            threadContextProvider.produce(new ThreadContextProviderBuildItem(ArcContextProvider.class));
        }
    }

    @BuildStep
    void registerPreShutdownListener(ShutdownBuildTimeConfig shutdownBuildTimeConfig,
            BuildProducer<ShutdownListenerBuildItem> shutdownListenerBuildItemBuildProducer) {
        if (shutdownBuildTimeConfig.delayEnabled()) {
            shutdownListenerBuildItemBuildProducer.produce(new ShutdownListenerBuildItem(new ArcShutdownListener()));
        }
    }

    Predicate<ClassInfo> createQuarkusComponentTestExcludePredicate(IndexView index) {
        // Exlude static nested classed declared on a QuarkusComponentTest:
        // 1. Test class annotated with @QuarkusComponentTest
        // 2. Test class with a static field of a type QuarkusComponentTestExtension
        DotName quarkusComponentTest = DotName.createSimple("io.quarkus.test.component.QuarkusComponentTest");
        DotName quarkusComponentTestExtension = DotName.createSimple("io.quarkus.test.component.QuarkusComponentTestExtension");
        return new Predicate<ClassInfo>() {

            @Override
            public boolean test(ClassInfo clazz) {
                if (clazz.nestingType() == NestingType.INNER
                        && Modifier.isStatic(clazz.flags())) {
                    DotName enclosingClassName = clazz.enclosingClass();
                    ClassInfo enclosingClass = index.getClassByName(enclosingClassName);
                    if (enclosingClass != null) {
                        if (enclosingClass.hasDeclaredAnnotation(quarkusComponentTest)) {
                            return true;
                        } else {
                            for (FieldInfo field : enclosingClass.fields()) {
                                if (!field.isSynthetic()
                                        && Modifier.isStatic(field.flags())
                                        && field.type().name().equals(quarkusComponentTestExtension)) {
                                    return true;
                                }
                            }
                        }
                    }
                }
                return false;
            }
        };
    }

    private abstract static class AbstractCompositeApplicationClassesPredicate<T> implements Predicate<T> {

        private final IndexView applicationClassesIndex;
        private final Set<DotName> generatedClassNames;
        private final List<ApplicationClassPredicateBuildItem> applicationClassPredicateBuildItems;
        private final Optional<TestClassPredicateBuildItem> testClassPredicate;

        protected abstract DotName getDotName(T t);

        private AbstractCompositeApplicationClassesPredicate(IndexView applicationClassesIndex,
                Set<DotName> generatedClassNames,
                List<ApplicationClassPredicateBuildItem> applicationClassPredicateBuildItems,
                Optional<TestClassPredicateBuildItem> testClassPredicate) {
            this.applicationClassesIndex = applicationClassesIndex;
            this.generatedClassNames = generatedClassNames;
            this.applicationClassPredicateBuildItems = applicationClassPredicateBuildItems;
            this.testClassPredicate = testClassPredicate;
        }

        @Override
        public boolean test(T t) {
            final DotName dotName = getDotName(t);
            if (applicationClassesIndex.getClassByName(dotName) != null) {
                return true;
            }
            if (generatedClassNames.contains(dotName)) {
                return true;
            }
            String className = dotName.toString();
            if (!applicationClassPredicateBuildItems.isEmpty()) {
                for (ApplicationClassPredicateBuildItem predicate : applicationClassPredicateBuildItems) {
                    if (predicate.test(className)) {
                        return true;
                    }
                }
            }
            if (testClassPredicate.isPresent()) {
                if (testClassPredicate.get().getPredicate().test(className)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * This tracks beans etc from the platform that have already been generated. There is no need to spend time
     * generating them again on a hot reload
     */
    static class ExistingClasses {
        Set<String> existingClasses = new HashSet<>();
    }

    private static class BytecodeTransformerConsumer implements Consumer<BytecodeTransformer> {

        private final BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformer;

        public BytecodeTransformerConsumer(BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformer) {
            this.bytecodeTransformer = bytecodeTransformer;
        }

        @Override
        public void accept(BytecodeTransformer transformer) {
            if (transformer.getVisitorFunction() != null) {
                bytecodeTransformer.produce(
                        new BytecodeTransformerBuildItem(transformer.getClassToTransform(), transformer.getVisitorFunction()));
            } else if (transformer.getInputTransformer() != null) {
                bytecodeTransformer.produce(new BytecodeTransformerBuildItem.Builder()
                        .setClassToTransform(transformer.getClassToTransform())
                        .setInputTransformer(transformer.getInputTransformer()).build());
            }
        }
    }
}
