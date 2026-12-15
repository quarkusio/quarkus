package io.quarkus.deployment.steps;

import static io.quarkus.deployment.annotations.ExecutionTime.RUNTIME_INIT;
import static io.quarkus.deployment.configuration.RunTimeConfigurationGenerator.CONFIG_RUNTIME_NAME;
import static io.quarkus.deployment.configuration.RunTimeConfigurationGenerator.CONFIG_STATIC_NAME;
import static io.quarkus.deployment.util.ServiceUtil.classNamesNamedIn;
import static io.quarkus.runtime.configuration.QuarkusConfigBuilderCustomizer.QUARKUS_CONFIG_LOCATIONS;
import static java.util.stream.Collectors.toSet;
import static org.jboss.jandex.AnnotationTarget.Kind.CLASS;
import static org.objectweb.asm.Opcodes.ACC_STATIC;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

import jakarta.annotation.Priority;

import org.eclipse.microprofile.config.spi.ConfigProviderResolver;
import org.eclipse.microprofile.config.spi.ConfigSource;
import org.eclipse.microprofile.config.spi.ConfigSourceProvider;
import org.eclipse.microprofile.config.spi.Converter;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.ParameterizedType;
import org.jboss.jandex.Type;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.quarkus.bootstrap.classloading.ClassPathElement;
import io.quarkus.bootstrap.classloading.ClassPathResource;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.ConfigBuildTimeConfig;
import io.quarkus.deployment.GeneratedClassGizmoAdaptor;
import io.quarkus.deployment.IsProduction;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.ConfigMappingBuildItem;
import io.quarkus.deployment.builditem.ConfigMappingsRegistrarBuildItem;
import io.quarkus.deployment.builditem.ConfigurationBuildItem;
import io.quarkus.deployment.builditem.CuratedApplicationShutdownBuildItem;
import io.quarkus.deployment.builditem.GeneratedClassBuildItem;
import io.quarkus.deployment.builditem.GeneratedConfigClassBuildItem;
import io.quarkus.deployment.builditem.GeneratedConfigClassBuildItem.ConfigClassImplementation;
import io.quarkus.deployment.builditem.HotDeploymentWatchedFileBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.LiveReloadBuildItem;
import io.quarkus.deployment.builditem.QuarkusBuildCloseablesBuildItem;
import io.quarkus.deployment.builditem.ReproducibilityCheckBuildItem;
import io.quarkus.deployment.builditem.RunTimeConfigBuilderBuildItem;
import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.builditem.StaticInitConfigBuilderBuildItem;
import io.quarkus.deployment.builditem.SuppressNonRuntimeConfigChangedWarningBuildItem;
import io.quarkus.deployment.builditem.nativeimage.LambdaReflectionBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveMethodBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.deployment.configuration.DotNames;
import io.quarkus.deployment.configuration.RunTimeConfigurationGenerator;
import io.quarkus.deployment.configuration.tracker.ConfigTrackingConfig;
import io.quarkus.deployment.configuration.tracker.ConfigTrackingWriter;
import io.quarkus.deployment.pkg.builditem.ArtifactResultBuildItem;
import io.quarkus.deployment.pkg.builditem.BuildSystemTargetBuildItem;
import io.quarkus.deployment.pkg.steps.NativeOrNativeSourcesBuild;
import io.quarkus.deployment.recording.RecorderContext;
import io.quarkus.deployment.util.ServiceUtil;
import io.quarkus.gizmo.ClassCreator;
import io.quarkus.gizmo.FieldDescriptor;
import io.quarkus.gizmo.Gizmo;
import io.quarkus.gizmo.MethodCreator;
import io.quarkus.gizmo.MethodDescriptor;
import io.quarkus.gizmo.ResultHandle;
import io.quarkus.paths.PathCollection;
import io.quarkus.runtime.BuildAnalyticsConfig;
import io.quarkus.runtime.BuilderConfig;
import io.quarkus.runtime.CommandLineRuntimeConfig;
import io.quarkus.runtime.DebugRuntimeConfig;
import io.quarkus.runtime.annotations.StaticInitSafe;
import io.quarkus.runtime.configuration.AbstractConfigBuilder;
import io.quarkus.runtime.configuration.ConfigBuilder;
import io.quarkus.runtime.configuration.ConfigDiagnostic;
import io.quarkus.runtime.configuration.ConfigRecorder;
import io.quarkus.runtime.configuration.ConfigUtils;
import io.quarkus.runtime.configuration.DisableableConfigSource;
import io.quarkus.runtime.configuration.FixedAtBuildTimeConfigBuilder;
import io.quarkus.runtime.configuration.QuarkusConfigFactory;
import io.quarkus.runtime.configuration.QuarkusConfigValue;
import io.quarkus.runtime.configuration.RuntimeConfigBuilder;
import io.quarkus.runtime.configuration.StaticInitConfigBuilder;
import io.quarkus.runtime.configuration.SystemOnlySourcesConfigBuilder;
import io.quarkus.runtime.graal.InetRunTime;
import io.smallrye.config.Config;
import io.smallrye.config.ConfigMappingHandler;
import io.smallrye.config.ConfigMappingInterface;
import io.smallrye.config.ConfigMappingInterface.LeafProperty;
import io.smallrye.config.ConfigMappingInterface.MapProperty;
import io.smallrye.config.ConfigMappingInterface.Property;
import io.smallrye.config.ConfigMappings;
import io.smallrye.config.ConfigMappings.ConfigClass;
import io.smallrye.config.ConfigSourceFactory;
import io.smallrye.config.ConfigSourceInterceptor;
import io.smallrye.config.ConfigSourceInterceptorFactory;
import io.smallrye.config.ConfigValidator;
import io.smallrye.config.ConfigValue;
import io.smallrye.config.DefaultValuesConfigSource;
import io.smallrye.config.SecretKeysHandler;
import io.smallrye.config.SecretKeysHandlerFactory;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.smallrye.config.SmallRyeConfigBuilderCustomizer;
import io.smallrye.config.SmallRyeConfigProviderResolver;

public class ConfigGenerationBuildStep {
    private static final String SERVICES_PREFIX = "META-INF/services/";

    // Types with a SmallRye Config built-in converter (Converters.ALL_CONVERTERS) that Quarkus core does
    // NOT also register a converter for via the Converter SPI - these need no reflection at all.
    //
    // Types Quarkus DOES register an SPI converter for (e.g. Duration, Locale, InetAddress, Pattern) are
    // deliberately excluded here, even where SmallRye also has a built-in: the generated config builder
    // resolves the SPI converter's target type via Class.forName(String) at runtime (see
    // AbstractConfigBuilder#withConverter), and on Mandrel that resolution is only reliable when the
    // class has at least its public methods registered - constructors-only is not enough (see
    // registerConverterReflection below, which registers public methods for every type not in this set).
    // (Copied as a constant to avoid the processing overhead of computing the list, as it rarely changes -
    // kept in sync via ConfigGenerationBuildStepTest)
    private static final Set<String> SMALLRYE_BUILT_IN_CONVERTER_TYPES = Set.of(
            "java.lang.String",
            "java.lang.Boolean",
            "java.lang.Double",
            "java.lang.Float",
            "java.lang.Long",
            "java.lang.Integer",
            "java.lang.Short",
            "java.lang.Byte",
            "java.lang.Character",
            "java.lang.Class",
            "java.util.UUID",
            "java.util.Currency",
            "java.util.BitSet",
            "java.io.File",
            "java.net.URI",
            "java.time.format.DateTimeFormatter",
            "java.lang.CharSequence",
            "java.util.OptionalInt",
            "java.util.OptionalLong",
            "java.util.OptionalDouble");

    @BuildStep
    void nativeSupport(BuildProducer<RuntimeInitializedClassBuildItem> runtimeInitializedClassProducer) {
        runtimeInitializedClassProducer.produce(new RuntimeInitializedClassBuildItem(InetRunTime.class.getName()));
        runtimeInitializedClassProducer.produce(new RuntimeInitializedClassBuildItem(
                "io.quarkus.runtime.configuration.RuntimeConfigBuilder$UuidConfigSource$Holder"));
    }

    /**
     * Registers all config components descriptors for native image.
     * <p>
     * The initialized Config used by Quarkus does not require them, but users may be instantiating their own Config.
     */
    @BuildStep
    void nativeServiceProviders(BuildProducer<ServiceProviderBuildItem> providerProducer) throws IOException {
        providerProducer.produce(new ServiceProviderBuildItem(ConfigProviderResolver.class.getName(),
                SmallRyeConfigProviderResolver.class.getName()));
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        for (Class<?> serviceClass : Arrays.asList(
                Converter.class,
                ConfigSource.class,
                ConfigSourceProvider.class,
                ConfigSourceFactory.class,
                ConfigSourceInterceptor.class,
                ConfigSourceInterceptorFactory.class,
                SecretKeysHandler.class,
                SecretKeysHandlerFactory.class,
                ConfigValidator.class,
                SmallRyeConfigBuilderCustomizer.class,
                ConfigMappingHandler.class)) {
            String serviceName = serviceClass.getName();
            Set<String> names = ServiceUtil.classNamesNamedIn(classLoader, SERVICES_PREFIX + serviceName);
            if (!names.isEmpty()) {
                providerProducer.produce(new ServiceProviderBuildItem(serviceName, names));
            }
        }
    }

    private static final MethodDescriptor CONFIG_BUILDER = MethodDescriptor.ofMethod(ConfigBuilder.class,
            "configBuilder", SmallRyeConfigBuilder.class, SmallRyeConfigBuilder.class);
    private static final MethodDescriptor WITH_SOURCES = MethodDescriptor.ofMethod(SmallRyeConfigBuilder.class,
            "withSources", SmallRyeConfigBuilder.class, ConfigSource[].class);

    @BuildStep
    void buildTimeRunTimeConfig(
            ConfigBuildTimeConfig configBuildTimeConfig,
            ConfigurationBuildItem configItem,
            BuildProducer<GeneratedClassBuildItem> generatedClass,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClass,
            BuildProducer<StaticInitConfigBuilderBuildItem> staticInitConfigBuilder,
            BuildProducer<RunTimeConfigBuilderBuildItem> runTimeConfigBuilder) {

        String builderClassName = "io.quarkus.runtime.generated.BuildTimeRunTimeFixedConfigSourceBuilder";
        try (ClassCreator classCreator = ClassCreator.builder()
                .classOutput(new GeneratedClassGizmoAdaptor(generatedClass, true))
                .className(builderClassName)
                .interfaces(ConfigBuilder.class)
                .setFinal(true)
                .build()) {

            FieldDescriptor source = FieldDescriptor.of(classCreator.getClassName(), "source", ConfigSource.class);
            classCreator.getFieldCreator(source).setModifiers(ACC_STATIC | Opcodes.ACC_FINAL);

            MethodCreator clinit = classCreator.getMethodCreator("<clinit>", void.class);
            clinit.setModifiers(ACC_STATIC);

            ResultHandle map = clinit.newInstance(MethodDescriptor.ofConstructor(HashMap.class));
            MethodDescriptor put = MethodDescriptor.ofMethod(Map.class, "put", Object.class, Object.class, Object.class);
            for (Map.Entry<String, ConfigValue> entry : configItem.getReadResult().getBuildTimeRunTimeValues().entrySet()) {
                if (entry.getValue().getValue() != null) {
                    clinit.invokeInterfaceMethod(put, map, clinit.load(entry.getKey()),
                            clinit.load(entry.getValue().getValue()));
                }
            }

            if (configBuildTimeConfig.fixedAtBuildTime()) {
                for (Map.Entry<String, ConfigValue> entry : configItem.getReadResult().getRunTimeValues().entrySet()) {
                    if (entry.getValue().getValue() != null) {
                        clinit.invokeInterfaceMethod(put, map, clinit.load(entry.getKey()),
                                clinit.load(entry.getValue().getValue()));
                    }
                }
            }

            ResultHandle defaultValuesSource = clinit.newInstance(
                    MethodDescriptor.ofConstructor(DefaultValuesConfigSource.class, Map.class, String.class, int.class), map,
                    clinit.load("BuildTime RunTime Fixed"), clinit.load(Integer.MAX_VALUE));

            ResultHandle disableableConfigSource = clinit.newInstance(
                    MethodDescriptor.ofConstructor(DisableableConfigSource.class, ConfigSource.class),
                    defaultValuesSource);
            clinit.writeStaticField(source, disableableConfigSource);
            clinit.returnVoid();

            MethodCreator method = classCreator.getMethodCreator(CONFIG_BUILDER);
            ResultHandle configBuilder = method.getMethodParam(0);

            ResultHandle configSources = method.newArray(ConfigSource.class, 1);
            method.writeArrayValue(configSources, 0, method.readStaticField(source));

            method.invokeVirtualMethod(WITH_SOURCES, configBuilder, configSources);

            method.returnValue(configBuilder);
        }

        reflectiveClass.produce(ReflectiveClassBuildItem.builder(builderClassName).reason(getClass().getName()).build());
        staticInitConfigBuilder.produce(new StaticInitConfigBuilderBuildItem(builderClassName));
        runTimeConfigBuilder.produce(new RunTimeConfigBuilderBuildItem(builderClassName));
    }

    @BuildStep
    void discoverConfigMappings(
            ConfigurationBuildItem configItem,
            CombinedIndexBuildItem combinedIndex,
            BuildProducer<ConfigMappingBuildItem> configMappings) {

        outer: for (AnnotationInstance instance : combinedIndex.getIndex().getAnnotations(DotNames.CONFIG_MAPPING)) {
            AnnotationTarget target = instance.target();
            if (!target.kind().equals(CLASS)) {
                continue;
            }

            ClassInfo configClass = target.asClass();
            // Only interfaces are @ConfigMapping roots. A class may also carry the annotation, for instance to set
            // the naming strategy of a Spring @ConfigurationProperties class or of one of its nested classes, but
            // such classes are registered by the extension that owns the mapping handler for them.
            if (!configClass.isInterface()) {
                continue;
            }
            // Ignore scanned classes from the quarkus-processor.
            // Usually they are not available in Jandex, but there are cases where extensions have jandex to their
            // own classes, or user applications adding @ConfigRoot to generate documentation.
            // In that case, it would generate duplicates.
            for (Class<?> type : configItem.getReadResult().getAllMappingsByClass().keySet()) {
                if (type.getName().equals(configClass.name().toString())) {
                    continue outer;
                }
            }

            AnnotationValue annotationPrefix = instance.value("prefix");
            String prefix = annotationPrefix != null ? annotationPrefix.asString() : "";
            configMappings.produce(new ConfigMappingBuildItem(configClass, prefix, combinedIndex.getIndex()));
        }
    }

    @BuildStep
    void generateConfigMappings(
            ConfigurationBuildItem configItem,
            List<ConfigMappingBuildItem> configMappings,
            BuildProducer<GeneratedConfigClassBuildItem> configClasses) {

        // Extensions ConfigRoots / ConfigMappings - Build Time - Runtime Fixed
        for (ConfigClass buildTimeRunTimeMapping : configItem.getReadResult().getBuildTimeRunTimeMappings()) {
            configClasses.produce(GeneratedConfigClassBuildItem.of(buildTimeRunTimeMapping.getType()));
        }

        // Extensions ConfigRoots / ConfigMappings - Runtime
        for (ConfigClass runTimeMapping : configItem.getReadResult().getRunTimeMappings()) {
            configClasses.produce(GeneratedConfigClassBuildItem.of(runTimeMapping.getType()));
        }

        // Application ConfigMappings
        for (ConfigMappingBuildItem configMapping : configMappings) {
            configClasses.produce(GeneratedConfigClassBuildItem.of(loadClass(configMapping.getConfigClassName())));
        }
    }

    @BuildStep
    void processGeneratedConfigClasses(
            List<GeneratedConfigClassBuildItem> generatedConfigClasses,
            BuildProducer<GeneratedClassBuildItem> generatedClasses,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClasses,
            BuildProducer<ReflectiveMethodBuildItem> reflectiveMethods) {

        Map<Class<?>, ConfigClassImplementation> elements = new HashMap<>();
        for (GeneratedConfigClassBuildItem generatedConfigClass : generatedConfigClasses) {
            elements.putAll(generatedConfigClass.getElements());
        }

        for (Entry<Class<?>, ConfigClassImplementation> element : elements.entrySet()) {
            Class<?> configClass = element.getKey();
            ConfigClassImplementation configImplementation = element.getValue();

            // Generate the bytecode
            generatedClasses.produce(new GeneratedClassBuildItem(
                    configImplementation.isApplicationClass(),
                    configImplementation.getName(),
                    configImplementation.getBytes()));

            // Register for Reflection
            reflectiveClasses.produce(ReflectiveClassBuildItem.builder(configImplementation.getName())
                    .reason("SmallRye Config generated class")
                    .constructors().methods().build());
            reflectiveMethods.produce(new ReflectiveMethodBuildItem("SmallRye Config generated class",
                    configClass.getName(), "getProperties", new String[0]));
            reflectiveMethods.produce(new ReflectiveMethodBuildItem("SmallRye Config generated class",
                    configClass.getName(), "getSecrets", new String[0]));

            registerImplicitConverters(configImplementation, reflectiveClasses);
        }
    }

    private static void registerImplicitConverters(
            ConfigClassImplementation configImplementation,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClasses) {

        for (Property property : configImplementation.getProperties()) {
            if (property.hasConvertWith()) {
                Class<? extends Converter<?>> convertWith;
                if (property.isLeaf()) {
                    convertWith = property.asLeaf().getConvertWith();
                } else {
                    convertWith = property.asPrimitive().getConvertWith();
                }
                reflectiveClasses.produce(ReflectiveClassBuildItem.builder(convertWith)
                        .reason("Required by Config Converter " + convertWith.getName())
                        .build());
            }

            registerImplicitConverter(property, reflectiveClasses);

            if (property.isMap()) {
                MapProperty mapProperty = property.asMap();
                if (mapProperty.hasKeyConvertWith()) {
                    reflectiveClasses.produce(ReflectiveClassBuildItem.builder(mapProperty.getKeyConvertWith())
                            .reason("Required by Config Converter " + mapProperty.getKeyConvertWith().getName())
                            .build());
                } else {
                    registerConverterReflection(mapProperty.getKeyRawType(), reflectiveClasses);
                }

                registerImplicitConverter(mapProperty.getValueProperty(), reflectiveClasses);
            }
        }
    }

    private static void registerImplicitConverter(
            Property property,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClasses) {

        if (property.isLeaf() && !property.isOptional()) {
            LeafProperty leafProperty = property.asLeaf();
            if (leafProperty.hasConvertWith()) {
                reflectiveClasses.produce(ReflectiveClassBuildItem.builder(leafProperty.getConvertWith())
                        .reason("Required by Config Converter " + leafProperty.getConvertWith().getName())
                        .build());
            } else {
                registerConverterReflection(leafProperty.getValueRawType(), reflectiveClasses);
            }
        } else if (property.isOptional()) {
            registerImplicitConverter(property.asOptional().getNestedProperty(), reflectiveClasses);
        } else if (property.isCollection()) {
            registerImplicitConverter(property.asCollection().getElement(), reflectiveClasses);
        }
    }

    /**
     * Registers a config property's raw type for reflection, unless it's in
     * {@link #SMALLRYE_BUILT_IN_CONVERTER_TYPES}. Public methods are enough: types with no explicit
     * converter rely on this for SmallRye to probe implicit converter methods ({@code valueOf},
     * {@code parse}, {@code of}, ...), which per the MicroProfile Config spec are always public.
     */
    private static void registerConverterReflection(
            Class<?> rawType,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClasses) {

        String rawTypeName = rawType.getName();
        if (SMALLRYE_BUILT_IN_CONVERTER_TYPES.contains(rawTypeName)) {
            return;
        }

        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(rawType)
                .reason("Required by Config Converter " + rawTypeName)
                .publicMethods()
                .build());
    }

    @BuildStep(onlyIf = SystemOnlySources.class)
    void systemOnlySources(BuildProducer<StaticInitConfigBuilderBuildItem> staticInitConfigBuilder,
            BuildProducer<RunTimeConfigBuilderBuildItem> runTimeConfigBuilder) {
        // TODO - radcortez - YAML sources are still available because they are registered directly.
        staticInitConfigBuilder.produce(new StaticInitConfigBuilderBuildItem(SystemOnlySourcesConfigBuilder.class.getName()));
        runTimeConfigBuilder.produce(new RunTimeConfigBuilderBuildItem(SystemOnlySourcesConfigBuilder.class.getName()));
    }

    private static class SystemOnlySources implements BooleanSupplier {
        ConfigBuildTimeConfig configBuildTimeConfig;

        @Override
        public boolean getAsBoolean() {
            return configBuildTimeConfig.systemOnly() && !configBuildTimeConfig.fixedAtBuildTime();
        }
    }

    @BuildStep
    void fixedAtBuildTimeSources(ConfigBuildTimeConfig config,
            BuildProducer<StaticInitConfigBuilderBuildItem> staticInitConfigBuilder,
            BuildProducer<RunTimeConfigBuilderBuildItem> runTimeConfigBuilder) {
        if (config.fixedAtBuildTime()) {
            staticInitConfigBuilder
                    .produce(new StaticInitConfigBuilderBuildItem(FixedAtBuildTimeConfigBuilder.class.getName()));
            runTimeConfigBuilder.produce(new RunTimeConfigBuilderBuildItem(FixedAtBuildTimeConfigBuilder.class.getName()));
        }
    }

    @BuildStep
    void generateConfigBuilders(
            ConfigurationBuildItem configItem,
            CombinedIndexBuildItem combinedIndex,
            List<StaticInitConfigBuilderBuildItem> staticInitConfigBuilders,
            List<RunTimeConfigBuilderBuildItem> runTimeConfigBuilders,
            List<RunTimeConfigurationDefaultBuildItem> runTimeDefaults,
            Optional<ConfigMappingsRegistrarBuildItem> configMappings,
            Optional<ReproducibilityCheckBuildItem> reproducibilityCheck,
            BuildProducer<GeneratedClassBuildItem> generatedClass,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClass) throws Exception {

        // we make sure all entries to the config generation are properly sorted to make sure the build is reproducible
        Map<String, String> defaultValues = new TreeMap<>();
        for (RunTimeConfigurationDefaultBuildItem e : runTimeDefaults) {
            if (reproducibilityCheck.isPresent() && !e.isIncludedInReproducibilityCheck()) {
                continue;
            }
            defaultValues.put(e.getKey(), e.getValue());
        }

        Set<String> converters = discoverService(Converter.class, reflectiveClass);
        Set<String> interceptors = discoverService(ConfigSourceInterceptor.class, reflectiveClass);
        Set<String> interceptorFactories = discoverService(ConfigSourceInterceptorFactory.class, reflectiveClass);
        Set<String> configSources = discoverService(ConfigSource.class, reflectiveClass);
        Set<String> configSourceProviders = discoverService(ConfigSourceProvider.class, reflectiveClass);
        Set<String> configSourceFactories = discoverService(ConfigSourceFactory.class, reflectiveClass);
        Set<String> secretKeyHandlers = discoverService(SecretKeysHandler.class, reflectiveClass);
        Set<String> secretKeyHandlerFactories = discoverService(SecretKeysHandlerFactory.class, reflectiveClass);
        Set<String> configCustomizers = discoverService(SmallRyeConfigBuilderCustomizer.class, reflectiveClass);

        // TODO: these mappings exist only for documentation or warning suppression and are never
        // registered with SmallRye Config. This ignore set is duplicated in
        // ConfigServiceRegistrationStep.IGNORED_MAPPINGS — any change here must be mirrored there.
        // The duplication should be eliminated by sharing the ignore set via a build item.
        Set<ConfigClass> ignoreMappings = new LinkedHashSet<>();
        ignoreMappings.add(ConfigClass.configClass(BuildAnalyticsConfig.class, "quarkus.analytics"));
        ignoreMappings.add(ConfigClass.configClass(BuilderConfig.class, "quarkus.builder"));
        ignoreMappings.add(ConfigClass.configClass(CommandLineRuntimeConfig.class, "quarkus"));
        ignoreMappings.add(ConfigClass.configClass(DebugRuntimeConfig.class, "quarkus.debug"));

        Set<ConfigClass> allMappings = new TreeSet<>(
                Comparator.comparing((ConfigClass cc) -> cc.getType().getName()).thenComparing(ConfigClass::getPrefix));
        allMappings.addAll(staticSafeConfigMappings(configMappings));
        allMappings.addAll(runtimeConfigMappings(configMappings));
        allMappings.addAll(configItem.getReadResult().getBuildTimeRunTimeMappings());
        allMappings.addAll(configItem.getReadResult().getRunTimeMappings());
        allMappings.removeAll(ignoreMappings);

        Set<ConfigClass> buildTimeRuntimeMappings = new TreeSet<>(
                Comparator.comparing((ConfigClass cc) -> cc.getType().getName()).thenComparing(ConfigClass::getPrefix));
        buildTimeRuntimeMappings.addAll(configItem.getReadResult().getBuildTimeRunTimeMappings());
        buildTimeRuntimeMappings.removeAll(ignoreMappings);

        // Shared components
        Map<Object, FieldDescriptor> sharedFields = generateSharedConfig(
                generatedClass,
                combinedIndex,
                converters, allMappings, buildTimeRuntimeMappings);

        // For Static Init Config
        Set<ConfigClass> staticMappings = new LinkedHashSet<>(staticSafeConfigMappings(configMappings));
        Set<String> staticCustomizers = new LinkedHashSet<>(staticSafeServices(configCustomizers));
        staticCustomizers.add(StaticInitConfigBuilder.class.getName());

        generateConfigBuilder(generatedClass, reflectiveClass, CONFIG_STATIC_NAME,
                combinedIndex,
                sharedFields,
                defaultValues,
                Map.of(),
                converters,
                interceptors,
                staticSafeServices(interceptorFactories),
                staticSafeServices(configSources),
                staticSafeServices(configSourceProviders),
                staticSafeServices(configSourceFactories),
                secretKeyHandlers,
                staticSafeServices(secretKeyHandlerFactories),
                buildTimeRuntimeMappings,
                Set.of(),
                staticMappings,
                configItem.getReadResult().getMappingsIgnorePaths(),
                staticCustomizers,
                staticInitConfigBuilders.stream().map(StaticInitConfigBuilderBuildItem::getBuilderClassName).collect(toSet()));
        reflectiveClass.produce(ReflectiveClassBuildItem.builder(CONFIG_STATIC_NAME).build());

        // For RunTime Config
        Map<String, String> runtimeValues = new TreeMap<>();
        for (Entry<String, ConfigValue> entry : configItem.getReadResult().getRunTimeValues().entrySet()) {
            runtimeValues.put(entry.getKey(), entry.getValue().getRawValue());
        }
        Set<ConfigClass> runTimeMappings = new TreeSet<>(
                Comparator.comparing((ConfigClass cc) -> cc.getType().getName()).thenComparing(ConfigClass::getPrefix));
        runTimeMappings.addAll(runtimeConfigMappings(configMappings));
        runTimeMappings.addAll(configItem.getReadResult().getBuildTimeRunTimeMappings());
        runTimeMappings.addAll(configItem.getReadResult().getRunTimeMappings());
        runTimeMappings.removeAll(ignoreMappings);
        Set<String> runtimeCustomizers = new LinkedHashSet<>(configCustomizers);
        runtimeCustomizers.add(RuntimeConfigBuilder.class.getName());

        generateConfigBuilder(generatedClass, reflectiveClass, CONFIG_RUNTIME_NAME,
                combinedIndex,
                sharedFields,
                defaultValues,
                runtimeValues,
                converters,
                interceptors,
                interceptorFactories,
                configSources,
                configSourceProviders,
                configSourceFactories,
                secretKeyHandlers,
                secretKeyHandlerFactories,
                buildTimeRuntimeMappings,
                staticMappings,
                runTimeMappings,
                configItem.getReadResult().getMappingsIgnorePaths(),
                runtimeCustomizers,
                runTimeConfigBuilders.stream().map(RunTimeConfigBuilderBuildItem::getBuilderClassName).collect(toSet()));
        reflectiveClass.produce(ReflectiveClassBuildItem.builder(CONFIG_RUNTIME_NAME).build());
    }

    /**
     * Generate the Config class that instantiates MP Config and holds all the config objects
     */
    @BuildStep
    void generateConfigClass(
            ConfigurationBuildItem configItem,
            LaunchModeBuildItem launchModeBuildItem,
            BuildProducer<GeneratedClassBuildItem> generatedClass,
            LiveReloadBuildItem liveReloadBuildItem) {

        // So it only reports during the build, because it is very likely that the property is available in runtime
        // and, it will be caught by the RuntimeConfig and log double warnings
        if (!launchModeBuildItem.getLaunchMode().isDevOrTest()) {
            ConfigDiagnostic.unknownProperties(configItem.getReadResult().getUnknownBuildProperties());
        }

        // TODO - Test live reload with ConfigSource
        if (liveReloadBuildItem.isLiveReload()) {
            return;
        }

        RunTimeConfigurationGenerator.GenerateOperation
                .builder()
                .setLaunchMode(launchModeBuildItem.getLaunchMode())
                .setBuildTimeReadResult(configItem.getReadResult())
                .setClassOutput(new GeneratedClassGizmoAdaptor(generatedClass, false))
                .build();
    }

    private static final String EXTENSION_DESCRIPTOR = "META-INF/quarkus-extension.properties";

    /**
     * Registers the lambda metadata required to support {@code ConfigInstanceBuilder.forInterface} in native mode.
     * <p>
     * The builder resolves a configuration property name from a method reference (for instance {@code Server::host}) by
     * reading the serialized lambda. In native mode, the lambda metadata must be registered in reachability-metadata.json,
     * otherwise {@code writeReplaceForSerialization} returns {@code null} and the property name cannot be resolved
     * (SRCFG00060).
     * <p>
     * The capturing class always references the configuration interface, because the method reference embeds a handle to
     * one of the interface methods. We start from the known users of each configuration interface and confirm, by
     * scanning the bytecode, that they actually create a serializable method reference to a configuration interface
     * method before registering them.
     * <p>
     * The runtime classes of the extensions are not part of the index, so they are also scanned directly, skipping the
     * classes that do not reference the {@code ConfigInstanceBuilder}.
     */
    @BuildStep(onlyIf = NativeOrNativeSourcesBuild.class)
    void registerConfigInstanceBuilderLambdas(
            CombinedIndexBuildItem combinedIndex,
            List<GeneratedConfigClassBuildItem> generatedConfigClasses,
            BuildProducer<LambdaReflectionBuildItem> lambdaReflection) {

        IndexView index = combinedIndex.getIndex();

        // All configuration interfaces (mapping interfaces and their nested interfaces), in internal name form. The capturing
        // class always references the configuration interface (the method reference embeds a handle to one of its
        // methods), so the known users of each interface are the candidates to scan
        Set<String> configInterfaces = new HashSet<>();
        Set<DotName> candidates = new HashSet<>();
        for (GeneratedConfigClassBuildItem generatedConfigClass : generatedConfigClasses) {
            for (DotName configInterface : generatedConfigClass.getInterfaces()) {
                configInterfaces.add(configInterface.toString('/'));
                for (ClassInfo user : index.getKnownUsers(configInterface)) {
                    candidates.add(user.name());
                }
            }
        }

        if (configInterfaces.isEmpty()) {
            return;
        }

        Map<String, ClassPathElement> classes = new HashMap<>();
        for (DotName candidate : candidates) {
            String resourceName = candidate.toString('/') + ".class";
            for (ClassPathElement element : QuarkusClassLoader.getElements(resourceName, false)) {
                if (element.isRuntime()) {
                    classes.putIfAbsent(resourceName, element);
                    break;
                }
            }
        }

        // The runtime jars of the extensions are not part of the index, so the classes using the ConfigInstanceBuilder
        // are not found as known users above
        for (ClassPathElement element : QuarkusClassLoader.getElements(EXTENSION_DESCRIPTOR, false)) {
            if (element.isRuntime()) {
                for (String resourceName : element.getProvidedResources()) {
                    if (resourceName.endsWith(".class") && !resourceName.startsWith("META-INF/")
                            && !resourceName.equals("module-info.class")) {
                        classes.putIfAbsent(resourceName, element);
                    }
                }
            }
        }

        // track what we've already registered to avoid duplicates
        Set<String> registered = new HashSet<>();
        for (Map.Entry<String, ClassPathElement> entry : classes.entrySet()) {
            ClassPathResource resource = entry.getValue().getResource(entry.getKey());
            if (resource == null) {
                continue;
            }
            byte[] bytecode = resource.getData();
            String className = entry.getKey().substring(0, entry.getKey().length() - ".class".length()).replace('/', '.');
            new ClassReader(bytecode).accept(new ClassVisitor(Gizmo.ASM_API_VERSION) {
                @Override
                public MethodVisitor visitMethod(int access, String methodName, String methodDescriptor, String signature,
                        String[] exceptions) {
                    // Skip the synthetic $deserializeLambda$ method.
                    // It's generated to reconstruct lambda instances during deserialization.
                    // The invokedynamic instructions inside it are NOT declarations of new lambdas,
                    // they reconstruct lambdas that were already declared in other methods.
                    // If we register them, we'd record the wrong
                    // declaringMethod e.g. $deserializeLambda$ instead of the actual method like getServerInstance.
                    // It then breaks serialization/deserialization: the metadata won't match the
                    // SerializedLambda. The lambdas are already registered from their true declaring methods.
                    // See native-image-annotations tests for round-trip lambda serialization tests.
                    // See smallrye-config for a case that fails if we register $deserializeLambda$.
                    if ("$deserializeLambda$".equals(methodName)) {
                        return null;
                    }
                    return new MethodVisitor(Gizmo.ASM_API_VERSION) {
                        @Override
                        public void visitInvokeDynamicInsn(String invokeName, String invokeDescriptor,
                                Handle bootstrapMethodHandle,
                                Object... bootstrapMethodArguments) {
                            // Serializable method references are bootstrapped by LambdaMetafactory and the implementation
                            // method handle is the second bootstrap argument
                            if ("java/lang/invoke/LambdaMetafactory".equals(bootstrapMethodHandle.getOwner())
                                    && bootstrapMethodArguments.length > 1
                                    && bootstrapMethodArguments[1] instanceof Handle implementation
                                    && configInterfaces.contains(implementation.getOwner())) {
                                // create a unique key to avoid duplicate registrations
                                // include implementation to differentiate lambdas within the same method
                                final String key = className + "#" + methodName + methodDescriptor + "#" + implementation;
                                if (registered.add(key)) {
                                    // extract parameter types from method descriptor
                                    final String[] paramTypes = extractParameterTypes(methodDescriptor);
                                    // extract lambda interfaces from the invokedynamic descriptor
                                    final String[] interfaces = extractLambdaInterfaces(invokeDescriptor);
                                    lambdaReflection.produce(LambdaReflectionBuildItem.builder(
                                            className,
                                            methodName)
                                            .parameterTypes(paramTypes)
                                            .interfaces(interfaces)
                                            .build());
                                }
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }

    private static String[] extractParameterTypes(String methodDescriptor) {
        final org.objectweb.asm.Type[] argumentTypes = org.objectweb.asm.Type.getArgumentTypes(methodDescriptor);
        final String[] paramTypes = new String[argumentTypes.length];
        for (int i = 0; i < argumentTypes.length; i++) {
            paramTypes[i] = argumentTypes[i].getClassName();
        }
        return paramTypes;
    }

    private static String[] extractLambdaInterfaces(String invokeDescriptor) {
        final org.objectweb.asm.Type returnType = org.objectweb.asm.Type.getReturnType(invokeDescriptor);
        return new String[] { returnType.getClassName() };
    }

    @BuildStep
    public void suppressNonRuntimeConfigChanged(
            BuildProducer<SuppressNonRuntimeConfigChangedWarningBuildItem> suppressNonRuntimeConfigChanged) {
        suppressNonRuntimeConfigChanged.produce(new SuppressNonRuntimeConfigChangedWarningBuildItem("quarkus.profile"));
        suppressNonRuntimeConfigChanged.produce(new SuppressNonRuntimeConfigChangedWarningBuildItem("quarkus.default-locale"));
        suppressNonRuntimeConfigChanged.produce(new SuppressNonRuntimeConfigChangedWarningBuildItem("quarkus.locales"));
        suppressNonRuntimeConfigChanged.produce(new SuppressNonRuntimeConfigChangedWarningBuildItem("quarkus.test.arg-line"));
    }

    /**
     * Releases the runtime configuration when the application shuts down, and clears the build time configuration
     * when the {@link io.quarkus.bootstrap.app.CuratedApplication} is closed.
     * <p>
     * These are two distinct {@link QuarkusConfigFactory} instances. The recorded task runs with the runtime
     * classloader, while the close task runs with the augmentation classloader, which is the one holding the
     * configuration installed by {@link io.quarkus.deployment.ExtensionLoader#loadStepsFrom}.
     */
    @BuildStep
    @Produce(ServiceStartBuildItem.class)
    public void releaseConfigOnShutdown(CuratedApplicationShutdownBuildItem shutdownBuildItem) {
        // The runtime configuration is released by the generated application teardown, after both service
        // graphs have stopped; see MainClassBuildStep. It cannot be a shutdown task, because stop handlers
        // run in reverse dependency order and nothing declares a dependency on the configuration.
        //
        // Releases the build time configuration from both the deployment and the augmentation classloaders,
        // because setConfig releases the previous configuration by instance
        shutdownBuildItem.addCloseTask(() -> QuarkusConfigFactory.setConfig(null), true);
    }

    /**
     * Warns if build time config properties have been changed at runtime.
     */
    @BuildStep
    @Record(ExecutionTime.RUNTIME_INIT)
    public void checkForBuildTimeConfigChange(
            RecorderContext recorderContext,
            ConfigRecorder recorder,
            ConfigurationBuildItem configItem,
            List<SuppressNonRuntimeConfigChangedWarningBuildItem> suppressNonRuntimeConfigChangedWarningItems) {

        recorderContext.registerSubstitution(io.smallrye.config.ConfigValue.class, QuarkusConfigValue.class,
                QuarkusConfigValue.Substitution.class);

        Set<String> excludedConfigKeys = new HashSet<>(suppressNonRuntimeConfigChangedWarningItems.size());
        for (SuppressNonRuntimeConfigChangedWarningBuildItem item : suppressNonRuntimeConfigChangedWarningItems) {
            excludedConfigKeys.add(item.getConfigKey());
        }

        List<ConfigValue> values = new ArrayList<>();
        for (Map.Entry<String, ConfigValue> entry : configItem.getReadResult().getBuildTimeRunTimeValues().entrySet()) {
            if (excludedConfigKeys.contains(entry.getKey())) {
                continue;
            }

            ConfigValue value = entry.getValue();
            values.add(ConfigValue.builder()
                    .withName(value.getName())
                    .withValue(value.getValue())
                    .withRawValue(value.getRawValue())
                    .withConfigSourceOrdinal(value.getConfigSourceOrdinal())
                    .build());
        }

        recorder.handleConfigChange(values);
    }

    @BuildStep
    public void watchConfigFiles(BuildProducer<HotDeploymentWatchedFileBuildItem> watchedFiles) {
        List<String> configWatchedFiles = new ArrayList<>();

        Config config = Config.get();
        String userDir = System.getProperty("user.dir");

        // Main files
        configWatchedFiles.add("application.properties");
        configWatchedFiles.add("META-INF/microprofile-config.properties");
        configWatchedFiles.add(Paths.get(userDir, ".env").toAbsolutePath().toString());
        configWatchedFiles.add(Paths.get(userDir, "config", "application.properties").toAbsolutePath().toString());

        // Profiles
        for (String profile : config.getProfiles()) {
            configWatchedFiles.add(String.format("application-%s.properties", profile));
            configWatchedFiles.add(String.format("META-INF/microprofile-config-%s.properties", profile));
            configWatchedFiles.add(Paths.get(userDir, String.format(".env-%s", profile)).toAbsolutePath().toString());
            configWatchedFiles.add(Paths.get(userDir, "config", String.format("application-%s.properties", profile))
                    .toAbsolutePath().toString());
        }

        Optional<List<URI>> optionalLocations = config.getOptionalValues(QUARKUS_CONFIG_LOCATIONS, URI.class);
        optionalLocations.ifPresent(locations -> {
            for (URI location : locations) {
                Path path = location.getScheme() != null && location.getScheme().equals("file") ? Paths.get(location)
                        : Paths.get(location.getPath());
                if (Files.isRegularFile(path)) {
                    configWatchedFiles.add(path.toAbsolutePath().toString());
                    for (String profile : config.getProfiles()) {
                        configWatchedFiles.add(appendProfileToFilename(path.toAbsolutePath(), profile));
                    }
                } else if (Files.isDirectory(path)) {
                    try (DirectoryStream<Path> files = Files.newDirectoryStream(path, Files::isRegularFile)) {
                        for (Path file : files) {
                            configWatchedFiles.add(file.toAbsolutePath().toString());
                        }
                    } catch (IOException e) {
                        // Ignore
                    }
                }
            }
        });

        for (String configWatchedFile : configWatchedFiles) {
            watchedFiles.produce(new HotDeploymentWatchedFileBuildItem(configWatchedFile));
        }
    }

    @BuildStep
    @Record(RUNTIME_INIT)
    void reportDeprecatedMappingProperties(ConfigRecorder configRecorder, ConfigurationBuildItem configBuildItem) {
        // Build Time
        List<ConfigClass> visibleBuildTimeMappings = new ArrayList<>();
        visibleBuildTimeMappings.addAll(configBuildItem.getReadResult().getBuildTimeMappings());
        visibleBuildTimeMappings.addAll(configBuildItem.getReadResult().getBuildTimeRunTimeMappings());
        Map<String, String> deprecatedProperties = deprecatedProperties(visibleBuildTimeMappings);
        ConfigDiagnostic.deprecatedProperties(deprecatedProperties);

        // Runtime
        Map<String, String> runtimeDeprecatedProperties = deprecatedProperties(
                configBuildItem.getReadResult().getRunTimeMappings());
        configRecorder.deprecatedProperties(runtimeDeprecatedProperties);
    }

    private static Map<String, String> deprecatedProperties(List<ConfigClass> configClasses) {
        Map<String, String> deprecatedProperties = new HashMap<>();
        for (ConfigClass buildTimeMapping : configClasses) {
            Map<String, ConfigMappingInterface.Property> properties = ConfigMappings.getProperties(buildTimeMapping);
            for (Map.Entry<String, ConfigMappingInterface.Property> entry : properties.entrySet()) {
                Deprecated deprecated = entry.getValue().getMethod().getAnnotation(Deprecated.class);
                if (deprecated != null) {
                    // TODO - add javadoc message
                    deprecatedProperties.put(entry.getKey(), "");
                }
            }
        }
        return deprecatedProperties;
    }

    @BuildStep
    @Record(ExecutionTime.RUNTIME_INIT)
    void unknownConfigFiles(
            ApplicationArchivesBuildItem applicationArchives,
            LaunchModeBuildItem launchModeBuildItem,
            ConfigRecorder configRecorder) throws Exception {

        Set<Path> buildTimeFiles = new HashSet<>();
        PathCollection rootDirectories = applicationArchives.getRootArchive().getRootDirectories();
        for (Path directory : rootDirectories) {
            buildTimeFiles.addAll(ConfigDiagnostic.configFiles(directory));
        }
        buildTimeFiles.addAll(ConfigDiagnostic.configFilesFromLocations());

        // Report always at build time since config folder and locations may differ from build to runtime
        ConfigDiagnostic.unknownConfigFiles(buildTimeFiles);

        // No need to include the application files, because they don't change
        if (!launchModeBuildItem.getLaunchMode().isDevOrTest()) {
            configRecorder.unknownConfigFiles();
        }
    }

    @BuildStep(onlyIf = NativeOrNativeSourcesBuild.class)
    @Record(ExecutionTime.RUNTIME_INIT)
    void warnDifferentProfileUsedBetweenBuildAndRunTime(ConfigRecorder configRecorder) {
        configRecorder.handleNativeProfileChange(Config.get().getProfiles());
    }

    @BuildStep(onlyIf = IsProduction.class)
    void persistReadConfigOptions(
            BuildProducer<ArtifactResultBuildItem> dummy,
            QuarkusBuildCloseablesBuildItem closeables,
            BuildSystemTargetBuildItem buildSystemTargetBuildItem,
            ConfigurationBuildItem configBuildItem,
            ConfigTrackingConfig configTrackingConfig) {
        var readOptionsProvider = configBuildItem.getReadResult().getReadOptionsProvider();
        if (readOptionsProvider != null) {
            // The profiles have to be resolved now. The closeable runs at the end of the augmentation, with the
            // augmentation classloader, but this should take the profiles of the deployment classloader.
            List<String> profiles = ConfigUtils.getProfiles();
            closeables.add(new Closeable() {
                @Override
                public void close() throws IOException {
                    ConfigTrackingWriter.write(
                            readOptionsProvider.getReadOptions(),
                            configTrackingConfig,
                            configBuildItem.getReadResult(),
                            profiles,
                            buildSystemTargetBuildItem.getOutputDirectory());
                }
            });
        }
    }

    private String appendProfileToFilename(Path path, String activeProfile) {
        String pathWithoutExtension = getPathWithoutExtension(path);
        return String.format("%s-%s.%s", pathWithoutExtension, activeProfile, getFileExtension(path));
    }

    private static String getFileExtension(Path path) {
        Objects.requireNonNull(path, "path should not be null");
        String fileName = path.getFileName().toString();
        int dotIndex = fileName.lastIndexOf('.');
        return (dotIndex == -1) ? "" : fileName.substring(dotIndex + 1);
    }

    private static String getPathWithoutExtension(Path path) {
        Objects.requireNonNull(path, "path should not be null");
        String fileName = path.toString();
        int dotIndex = fileName.lastIndexOf('.');
        return (dotIndex == -1) ? fileName : fileName.substring(0, dotIndex);
    }

    private static final MethodDescriptor NEW_BUILDER = MethodDescriptor.ofConstructor(SmallRyeConfigBuilder.class);
    private static final MethodDescriptor BUILD = MethodDescriptor.ofMethod(SmallRyeConfigBuilder.class,
            "build", SmallRyeConfig.class);
    private static final MethodDescriptor GET_CONFIG_MAPPING = MethodDescriptor.ofMethod(SmallRyeConfig.class,
            "getConfigMapping", Object.class, Class.class, String.class);
    private static final MethodDescriptor BUILDER_CUSTOMIZER = MethodDescriptor.ofMethod(SmallRyeConfigBuilderCustomizer.class,
            "configBuilder",
            void.class, SmallRyeConfigBuilder.class);
    private static final MethodDescriptor WITH_SHARED_BUILDER = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withSharedBuilder",
            void.class, SmallRyeConfigBuilder.class);
    private static final MethodDescriptor WITH_PROFILES = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withProfiles",
            void.class, SmallRyeConfigBuilder.class, List.class);
    private static final MethodDescriptor WITH_DEFAULTS = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withDefaultValues",
            void.class, SmallRyeConfigBuilder.class, Map.class);
    private static final MethodDescriptor WITH_RUNTIME_VALUES = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withRuntimeValues",
            void.class, SmallRyeConfigBuilder.class, Map.class);
    private static final MethodDescriptor WITH_CONVERTER = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withConverter",
            void.class, SmallRyeConfigBuilder.class, String.class, int.class, Converter.class);
    private static final MethodDescriptor WITH_INTERCEPTOR = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withInterceptor",
            void.class, SmallRyeConfigBuilder.class, ConfigSourceInterceptor.class);
    private static final MethodDescriptor WITH_INTERCEPTOR_FACTORY = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withInterceptorFactory",
            void.class, SmallRyeConfigBuilder.class, ConfigSourceInterceptorFactory.class);
    private static final MethodDescriptor WITH_SOURCE = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withSource",
            void.class, SmallRyeConfigBuilder.class, ConfigSource.class);
    private static final MethodDescriptor WITH_SOURCE_PROVIDER = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withSource",
            void.class, SmallRyeConfigBuilder.class, ConfigSourceProvider.class);
    private static final MethodDescriptor WITH_SOURCE_FACTORY = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withSource",
            void.class, SmallRyeConfigBuilder.class, ConfigSourceFactory.class);
    private static final MethodDescriptor WITH_SECRET_HANDLER = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withSecretKeyHandler",
            void.class, SmallRyeConfigBuilder.class, SecretKeysHandler.class);
    private static final MethodDescriptor WITH_SECRET_HANDLER_FACTORY = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withSecretKeyHandler",
            void.class, SmallRyeConfigBuilder.class, SecretKeysHandlerFactory.class);
    private static final MethodDescriptor WITH_MAPPING = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withMapping",
            void.class, SmallRyeConfigBuilder.class, ConfigClass.class);
    private static final MethodDescriptor WITH_MAPPING_INSTANCE = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withMappingInstance",
            void.class, SmallRyeConfigBuilder.class, ConfigClass.class, Object.class);
    private static final MethodDescriptor WITH_MAPPING_INSTANCE_FROM_CONFIG = MethodDescriptor.ofMethod(
            AbstractConfigBuilder.class,
            "withMappingInstance",
            void.class, SmallRyeConfigBuilder.class, ConfigClass.class);
    private static final MethodDescriptor WITH_MAPPING_IGNORE = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withMappingIgnore",
            void.class, SmallRyeConfigBuilder.class, String.class);
    private static final MethodDescriptor WITH_CUSTOMIZER = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withCustomizer",
            void.class, SmallRyeConfigBuilder.class, SmallRyeConfigBuilderCustomizer.class);
    private static final MethodDescriptor WITH_BUILDER = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "withBuilder",
            void.class, SmallRyeConfigBuilder.class, ConfigBuilder.class);
    private static final MethodDescriptor CONFIG_CLASS = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "configClass",
            ConfigClass.class, String.class, String.class);
    private static final MethodDescriptor CONFIG_CLASS_WITH_HANDLER = MethodDescriptor.ofMethod(AbstractConfigBuilder.class,
            "configClass",
            ConfigClass.class, String.class, String.class, ConfigMappingHandler.class);
    private static final MethodDescriptor LIST_NEW = MethodDescriptor.ofConstructor(ArrayList.class);
    private static final MethodDescriptor LIST_ADD = MethodDescriptor.ofMethod(ArrayList.class,
            "add",
            boolean.class, Object.class);
    private static final MethodDescriptor MAP_NEW = MethodDescriptor.ofConstructor(HashMap.class, int.class);
    private static final MethodDescriptor MAP_PUT = MethodDescriptor.ofMethod(HashMap.class,
            "put",
            Object.class, Object.class, Object.class);

    private static final DotName CONVERTER_NAME = DotName.createSimple(Converter.class.getName());
    private static final DotName PRIORITY_NAME = DotName.createSimple(Priority.class.getName());

    private static Map<Object, FieldDescriptor> generateSharedConfig(
            BuildProducer<GeneratedClassBuildItem> generatedClass,
            CombinedIndexBuildItem combinedIndex,
            Set<String> converters,
            Set<ConfigClass> mappings,
            Set<ConfigClass> staticMappings) {

        Map<Object, FieldDescriptor> fields = new HashMap<>();
        try (ClassCreator classCreator = ClassCreator.builder()
                .classOutput(new GeneratedClassGizmoAdaptor(generatedClass, true))
                .className("io.quarkus.runtime.generated.SharedConfig")
                .superClass(AbstractConfigBuilder.class)
                .setFinal(true)
                .build()) {

            MethodCreator clinit = classCreator.getMethodCreator("<clinit>", void.class);
            clinit.setModifiers(ACC_STATIC);

            int converterIndex = 0;
            for (String converter : converters) {
                String fieldName = "conv$" + converterIndex++;
                FieldDescriptor converterField = classCreator.getFieldCreator(fieldName, Converter.class)
                        .setModifiers(ACC_STATIC).getFieldDescriptor();
                clinit.writeStaticField(converterField, clinit.newInstance(MethodDescriptor.ofConstructor(converter)));
                fields.put(converter, converterField);
            }

            int configClassIndex = 0;
            for (ConfigClass mapping : mappings) {
                FieldDescriptor configClassField = classCreator
                        .getFieldCreator("configClass$" + configClassIndex++, ConfigClass.class)
                        .setModifiers(ACC_STATIC).getFieldDescriptor();

                ConfigMappingHandler handler = mapping.getHandler();
                // Avoid discovering the handler at runtime, since already know the handler
                if (handler instanceof ConfigMappingHandler.ConfigMappingInterfaceHandler) {
                    ResultHandle handlerHandle = clinit.readStaticField(FieldDescriptor.of(
                            ConfigMappingHandler.ConfigMappingInterfaceHandler.class, "CONFIG_MAPPING",
                            ConfigMappingHandler.ConfigMappingInterfaceHandler.class));
                    clinit.writeStaticField(configClassField, clinit.invokeStaticMethod(CONFIG_CLASS_WITH_HANDLER,
                            clinit.load(mapping.getType().getName()), clinit.load(mapping.getPrefix()), handlerHandle));
                } else {
                    clinit.writeStaticField(configClassField, clinit.invokeStaticMethod(CONFIG_CLASS,
                            clinit.load(mapping.getType().getName()), clinit.load(mapping.getPrefix())));
                }

                fields.put(mapping, configClassField);
            }

            // init build and runtime fixed mappings
            ResultHandle configBuilder = clinit.newInstance(NEW_BUILDER);
            clinit.invokeStaticMethod(WITH_SHARED_BUILDER, configBuilder);
            for (String converter : converters) {
                ClassInfo converterClass = combinedIndex.getComputingIndex().getClassByName(converter);
                Type type = getConverterType(converterClass, combinedIndex);
                AnnotationInstance priorityAnnotation = converterClass.annotation(PRIORITY_NAME);
                int priority = priorityAnnotation != null ? priorityAnnotation.value().asInt() : 100;

                clinit.invokeStaticMethod(WITH_CONVERTER, configBuilder,
                        clinit.load(type.name().toString()),
                        clinit.load(priority),
                        clinit.readStaticField(fields.get(converter)));
            }
            for (ConfigClass mapping : staticMappings) {
                clinit.invokeStaticMethod(WITH_MAPPING, configBuilder, clinit.readStaticField(fields.get(mapping)));
            }
            clinit.invokeStaticMethod(WITH_BUILDER, configBuilder, clinit.newInstance(
                    MethodDescriptor.ofConstructor("io.quarkus.runtime.generated.BuildTimeRunTimeFixedConfigSourceBuilder")));

            List<String> profiles = new ArrayList<>(Config.get().getProfiles());
            Collections.reverse(profiles);
            ResultHandle list = clinit.newInstance(LIST_NEW);
            for (String profile : profiles) {
                clinit.invokeVirtualMethod(LIST_ADD, list, clinit.load(profile));
            }
            clinit.invokeStaticMethod(WITH_PROFILES, configBuilder, list);

            ResultHandle config = clinit.invokeVirtualMethod(BUILD, configBuilder);

            int mappingIndex = 0;
            for (ConfigClass mapping : staticMappings) {
                FieldDescriptor mappingField = classCreator.getFieldCreator("mapping$" + mappingIndex++, mapping.getType())
                        .setModifiers(ACC_STATIC).getFieldDescriptor();
                clinit.writeStaticField(mappingField, clinit.invokeVirtualMethod(GET_CONFIG_MAPPING, config,
                        clinit.loadClass(mapping.getType()), clinit.load(mapping.getPrefix())));
                fields.put(fields.get(mapping), mappingField);
            }

            clinit.returnVoid();
        }

        return fields;
    }

    private static void generateConfigBuilder(
            BuildProducer<GeneratedClassBuildItem> generatedClass,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClass,
            String className,
            CombinedIndexBuildItem combinedIndex,
            Map<Object, FieldDescriptor> sharedFields,
            Map<String, String> defaultValues,
            Map<String, String> runtimeValues,
            Set<String> converters,
            Set<String> interceptors,
            Set<String> interceptorFactories,
            Set<String> configSources,
            Set<String> configSourceProviders,
            Set<String> configSourceFactories,
            Set<String> secretKeyHandlers,
            Set<String> secretKeyHandlerFactories,
            Set<ConfigClass> mappingsShared,
            Set<ConfigClass> mappingsInstances,
            Set<ConfigClass> mappings,
            Set<String> mappingsIgnorePaths,
            Set<String> configCustomizers,
            Set<String> configBuilders) {

        // First generate a customizer with all components to ensure order
        try (ClassCreator classCreator = ClassCreator.builder()
                .classOutput(new GeneratedClassGizmoAdaptor(generatedClass, true))
                .className(className + "Customizer")
                .superClass(AbstractConfigBuilder.class)
                .interfaces(SmallRyeConfigBuilderCustomizer.class)
                .setFinal(true)
                .build()) {

            MethodCreator clinit = classCreator.getMethodCreator("<clinit>", void.class);
            clinit.setModifiers(ACC_STATIC);

            MethodCreator method = classCreator.getMethodCreator(BUILDER_CUSTOMIZER);
            ResultHandle configBuilder = method.getMethodParam(0);

            FieldDescriptor defaultsField = classCreator.getFieldCreator("defaults", Map.class).setModifiers(ACC_STATIC)
                    .getFieldDescriptor();
            clinit.writeStaticField(defaultsField,
                    clinit.newInstance(MAP_NEW, clinit.load((int) ((float) defaultValues.size() / 0.75f + 1.0f))));
            for (Map.Entry<String, String> entry : defaultValues.entrySet()) {
                clinit.invokeVirtualMethod(MAP_PUT, clinit.readStaticField(defaultsField), clinit.load(entry.getKey()),
                        clinit.load(entry.getValue()));
            }
            method.invokeStaticMethod(WITH_DEFAULTS, configBuilder, method.readStaticField(defaultsField));

            FieldDescriptor runtimeValuesField = classCreator.getFieldCreator("runtimeValues", Map.class)
                    .setModifiers(ACC_STATIC).getFieldDescriptor();
            clinit.writeStaticField(runtimeValuesField,
                    clinit.newInstance(MAP_NEW, clinit.load((int) ((float) runtimeValues.size() / 0.75f + 1.0f))));
            for (Map.Entry<String, String> entry : runtimeValues.entrySet()) {
                clinit.invokeVirtualMethod(MAP_PUT, clinit.readStaticField(runtimeValuesField), clinit.load(entry.getKey()),
                        clinit.load(entry.getValue()));
            }
            method.invokeStaticMethod(WITH_RUNTIME_VALUES, configBuilder, method.readStaticField(runtimeValuesField));

            for (String converter : converters) {
                ClassInfo converterClass = combinedIndex.getComputingIndex().getClassByName(converter);
                Type type = getConverterType(converterClass, combinedIndex);
                AnnotationInstance priorityAnnotation = converterClass.annotation(PRIORITY_NAME);
                int priority = priorityAnnotation != null ? priorityAnnotation.value().asInt() : 100;

                method.invokeStaticMethod(WITH_CONVERTER, configBuilder,
                        method.load(type.name().toString()),
                        method.load(priority),
                        method.readStaticField(sharedFields.get(converter)));
            }

            for (String interceptor : interceptors) {
                method.invokeStaticMethod(WITH_INTERCEPTOR, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(interceptor)));
            }

            for (String interceptorFactory : interceptorFactories) {
                method.invokeStaticMethod(WITH_INTERCEPTOR_FACTORY, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(interceptorFactory)));
            }

            for (String configSource : configSources) {
                method.invokeStaticMethod(WITH_SOURCE, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(configSource)));
            }

            for (String configSourceProvider : configSourceProviders) {
                method.invokeStaticMethod(WITH_SOURCE_PROVIDER, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(configSourceProvider)));
            }

            for (String configSourceFactory : configSourceFactories) {
                method.invokeStaticMethod(WITH_SOURCE_FACTORY, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(configSourceFactory)));
            }

            for (String secretKeyHandler : secretKeyHandlers) {
                method.invokeStaticMethod(WITH_SECRET_HANDLER, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(secretKeyHandler)));
            }

            for (String secretKeyHandlerFactory : secretKeyHandlerFactories) {
                method.invokeStaticMethod(WITH_SECRET_HANDLER_FACTORY, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(secretKeyHandlerFactory)));
            }

            for (ConfigClass mappingShared : mappingsShared) {
                FieldDescriptor configClassField = sharedFields.get(mappingShared);
                FieldDescriptor mappingInstanceField = sharedFields.get(configClassField);
                method.invokeStaticMethod(WITH_MAPPING_INSTANCE, configBuilder, method.readStaticField(configClassField),
                        method.readStaticField(mappingInstanceField));
            }

            for (ConfigClass mappingInstance : mappingsInstances) {
                FieldDescriptor configClassField = sharedFields.get(mappingInstance);
                method.invokeStaticMethod(WITH_MAPPING_INSTANCE_FROM_CONFIG, configBuilder,
                        method.readStaticField(configClassField));
            }

            mappings.removeAll(mappingsShared);
            mappings.removeAll(mappingsInstances);
            for (ConfigClass mapping : mappings) {
                method.invokeStaticMethod(WITH_MAPPING, configBuilder, method.readStaticField(sharedFields.get(mapping)));
            }

            for (String path : new TreeSet<>(mappingsIgnorePaths)) {
                method.invokeStaticMethod(WITH_MAPPING_IGNORE, configBuilder, method.load(path));
            }

            clinit.returnVoid();
            method.returnVoid();
        }

        configCustomizers.add(className + "Customizer");

        try (ClassCreator classCreator = ClassCreator.builder()
                .classOutput(new GeneratedClassGizmoAdaptor(generatedClass, true))
                .className(className)
                .superClass(AbstractConfigBuilder.class)
                .interfaces(SmallRyeConfigBuilderCustomizer.class)
                .setFinal(true)
                .build()) {

            MethodCreator method = classCreator.getMethodCreator(BUILDER_CUSTOMIZER);
            ResultHandle configBuilder = method.getMethodParam(0);

            for (String configCustomizer : configCustomizers) {
                method.invokeStaticMethod(WITH_CUSTOMIZER, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(configCustomizer)));
            }

            for (String builder : configBuilders) {
                method.invokeStaticMethod(WITH_BUILDER, configBuilder,
                        method.newInstance(MethodDescriptor.ofConstructor(builder)));
            }

            method.returnVoid();
        }

        reflectiveClass.produce(ReflectiveClassBuildItem.builder(className).build());
    }

    private static Set<String> discoverService(
            Class<?> serviceClass,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClass) throws IOException {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        Set<String> services = new LinkedHashSet<>();
        for (String service : classNamesNamedIn(classLoader, SERVICES_PREFIX + serviceClass.getName())) {
            // The discovery includes deployment modules, so we only include services available at runtime
            if (QuarkusClassLoader.isClassPresentAtRuntime(service)) {
                services.add(service);
                reflectiveClass.produce(ReflectiveClassBuildItem.builder(service).build());
            }
        }
        return services;
    }

    private static Set<String> staticSafeServices(Set<String> services) {
        Set<String> staticSafe = new LinkedHashSet<>();
        for (String service : services) {
            // SmallRye Config services are always safe, but they cannot be annotated with @StaticInitSafe
            if (service.startsWith("io.smallrye.config.")) {
                staticSafe.add(service);
                continue;
            }

            Class<?> serviceClass = loadClass(service);
            if (serviceClass.isAnnotationPresent(StaticInitSafe.class)) {
                staticSafe.add(service);
            }
        }
        return staticSafe;
    }

    static Set<ConfigClass> staticSafeConfigMappings(Optional<ConfigMappingsRegistrarBuildItem> configMappings) {
        if (configMappings.isEmpty()) {
            return Collections.emptySet();
        }

        Set<ConfigClass> configClasses = new TreeSet<>(
                Comparator.comparing((ConfigClass cc) -> cc.getType().getName()).thenComparing(ConfigClass::getPrefix));
        for (Entry<String, Set<String>> entry : configMappings.get().getConfigMappings().entrySet()) {
            for (String prefix : entry.getValue()) {
                Class<?> klass = loadClass(entry.getKey());
                if (klass.isAnnotationPresent(StaticInitSafe.class)) {
                    configClasses.add(ConfigClass.configClass(klass, prefix));
                }
            }
        }
        return configClasses;
    }

    private static Set<ConfigClass> runtimeConfigMappings(Optional<ConfigMappingsRegistrarBuildItem> configMappings) {
        if (configMappings.isEmpty()) {
            return Collections.emptySet();
        }

        Set<ConfigClass> configClasses = new HashSet<>();
        for (Entry<String, Set<String>> entry : configMappings.get().getConfigMappings().entrySet()) {
            for (String prefix : entry.getValue()) {
                configClasses.add(ConfigClass.configClass(loadClass(entry.getKey()), prefix));
            }
        }
        return configClasses;
    }

    private static Class<?> loadClass(final String name) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        try {
            return classLoader.loadClass(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("The class (" + name + ") cannot be created during deployment.", e);
        }
    }

    private static Type getConverterType(final ClassInfo converter, final CombinedIndexBuildItem combinedIndex) {
        if (converter.name().toString().equals(Object.class.getName())) {
            throw new IllegalArgumentException(
                    "Can not add converter " + converter.name() + " that is not parameterized with a type");
        }

        for (Type type : converter.interfaceTypes()) {
            if (type instanceof ParameterizedType) {
                ParameterizedType parameterizedType = type.asParameterizedType();
                if (parameterizedType.name().equals(CONVERTER_NAME)) {
                    List<Type> arguments = parameterizedType.arguments();
                    if (arguments.size() != 1) {
                        throw new IllegalArgumentException(
                                "Converter " + converter.name() + " must be parameterized with a single type");
                    }
                    return arguments.get(0);
                }
            }
        }

        return getConverterType(combinedIndex.getComputingIndex().getClassByName(converter.superName()), combinedIndex);
    }
}
