package io.quarkus.flyway.deployment;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.AbstractCollection;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.enterprise.inject.Default;
import jakarta.inject.Singleton;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.migration.JavaMigration;
import org.flywaydb.core.extensibility.ConfigurationExtension;
import org.flywaydb.core.internal.exception.FlywaySqlException;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.jboss.logging.Logger;

import io.quarkus.agroal.deployment.AgroalDataSourceBuildUtil;
import io.quarkus.agroal.spi.JdbcDataSourceBuildItem;
import io.quarkus.agroal.spi.JdbcDataSourceSchemaReadyBuildItem;
import io.quarkus.agroal.spi.JdbcInitialSQLGeneratorBuildItem;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeansRuntimeInitBuildItem;
import io.quarkus.arc.processor.DotNames;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.datasource.deployment.spi.component.DataSourceRequestBuildItem;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.ApplicationInfoBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.HotDeploymentWatchedFileBuildItem;
import io.quarkus.deployment.builditem.InitTaskBuildItem;
import io.quarkus.deployment.builditem.InitTaskCompletedBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveHierarchyBuildItem;
import io.quarkus.flyway.FlywayDataSource;
import io.quarkus.flyway.runtime.FlywayBuildTimeConfig;
import io.quarkus.flyway.runtime.FlywayContainer;
import io.quarkus.flyway.runtime.FlywayContainerProducer;
import io.quarkus.flyway.runtime.FlywayContainerUtil;
import io.quarkus.flyway.runtime.FlywayDataSourceBuildTimeConfig;
import io.quarkus.flyway.runtime.FlywayRecorder;
import io.quarkus.flyway.runtime.FlywayRuntimeConfig;
import io.quarkus.runtime.util.ClassPathUtils;
import io.quarkus.runtime.util.ProgrammingParadigm;

@BuildSteps(onlyIf = FlywayEnabled.class)
class FlywayProcessor {

    private static final String MODEL_CLASS_SUFFIX = "Model";
    private static final String CLASSPATH_APPLICATION_MIGRATIONS_PROTOCOL = "classpath";

    private static final String FLYWAY_CONTAINER_BEAN_NAME_PREFIX = "flyway_container_";
    private static final String FLYWAY_BEAN_NAME_PREFIX = "flyway_";

    private static final DotName JAVA_MIGRATION = DotName.createSimple(JavaMigration.class.getName());

    private static final String APPLICATION_MIGRATIONS_SERVICE = "io.quarkus.flyway.application-migrations";

    private static final Logger LOGGER = Logger.getLogger(FlywayProcessor.class);

    @BuildStep
    void reflection(CombinedIndexBuildItem index, BuildProducer<ReflectiveClassBuildItem> reflectiveClasses,
            BuildProducer<ReflectiveHierarchyBuildItem> reflectiveHierarchyProducer) {
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(ConfigurationExtension.class)
                .reason(getClass().getName())
                .fields().methods().build());
        reflectiveClasses.produce(
                ReflectiveClassBuildItem.builder(index.getIndex().getAllKnownSubclasses(FlywaySqlException.class).stream()
                        .map(ci -> ci.name().toString()).toArray(String[]::new)).methods().constructors().build());

        for (ClassInfo configurationExtension : index.getIndex().getAllKnownImplementors(ConfigurationExtension.class)) {
            var extensionName = configurationExtension.name();
            // we also register Model from the extension fields so that 'ConfigurationExtension#copy' works
            var reflectiveHierarchyItem = ReflectiveHierarchyBuildItem
                    .builder(extensionName)
                    .ignoreTypePredicate(
                            type -> !extensionName.equals(type) && !type.toString().endsWith(MODEL_CLASS_SUFFIX))
                    .ignoreMethodPredicate(m -> !extensionName.equals(m.declaringClass().name()))
                    .ignoreFieldPredicate(f -> !extensionName.equals(f.declaringClass().name())
                            && !f.type().name().toString().endsWith(MODEL_CLASS_SUFFIX))
                    .build();
            reflectiveHierarchyProducer.produce(reflectiveHierarchyItem);
        }
    }

    @BuildStep
    void collectImplicitDataSourceRequestsFromConfiguration(
            FlywayBuildTimeConfig flywayBuildTimeConfig,
            BuildProducer<DataSourceRequestBuildItem> dataSourceRequests) {
        for (String dsName : flywayBuildTimeConfig.datasources().keySet()) {
            dataSourceRequests.produce(new DataSourceRequestBuildItem(dsName,
                    ProgrammingParadigm.BLOCKING,
                    String.format("Configuration '%s'", FlywayContainerUtil.flywayPropertyKey(dsName, "*"))));
        }

        // We don't derive requests from injection points of datasource related beans,
        // because those could just be referencing custom beans,
        // as we suggest in https://quarkus.io/guides/datasource#datasource-active
        // TODO https://github.com/quarkusio/quarkus/issues/55217
        //  Find a way to collect injection points for a given DS that have no matching user-defined producer
    }

    @BuildStep
    MigrationStateBuildItem build(BuildProducer<NativeImageResourceBuildItem> resourceProducer,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClassProducer,
            BuildProducer<HotDeploymentWatchedFileBuildItem> hotDeploymentProducer,
            ServiceRegistrar serviceRegistrar,
            CombinedIndexBuildItem combinedIndexBuildItem,
            List<JdbcDataSourceBuildItem> jdbcDataSourceBuildItems,
            FlywayBuildTimeConfig flywayBuildTimeConfig) throws Exception {

        Collection<String> dataSourceNames = getDataSourceNames(jdbcDataSourceBuildItems);
        Map<String, MigrationState> migrationState = new TreeMap<>();
        for (var dataSourceName : dataSourceNames) {
            FlywayDataSourceBuildTimeConfig flywayDataSourceBuildTimeConfig = flywayBuildTimeConfig
                    .datasources().get(dataSourceName);
            Set<String> resourcesLocations = new LinkedHashSet<>();
            Set<String> migrations = new LinkedHashSet<>();
            discoverApplicationMigrations(flywayDataSourceBuildTimeConfig.locations(), hotDeploymentProducer,
                    resourcesLocations, migrations);
            migrationState.put(dataSourceName, new MigrationState(resourcesLocations, migrations));
        }

        Collection<String> applicationMigrations = migrationState.values().stream()
                .map(MigrationState::migrations)
                .collect(LinkedHashSet::new, AbstractCollection::addAll, LinkedHashSet::addAll);
        for (String applicationMigration : applicationMigrations) {
            Location applicationMigrationLocation = new Location(applicationMigration);
            String applicationMigrationPath = applicationMigrationLocation.getPath();

            if ((applicationMigrationPath != null) &&
            // we don't include .class files in the watched files because that messes up live reload
                    !applicationMigrationPath.endsWith(".class")) {
                hotDeploymentProducer.produce(new HotDeploymentWatchedFileBuildItem(applicationMigrationPath));
            }
        }
        List<String> migrationFiles = List.copyOf(applicationMigrations);

        Set<Class<? extends JavaMigration>> javaMigrationClasses = new LinkedHashSet<>();
        // TODO: this can be reverted once Jandex outputs stably ordered collections
        List<ClassInfo> allKnownImplementors = combinedIndexBuildItem.getIndex().getAllKnownImplementors(JAVA_MIGRATION)
                .stream()
                .sorted(Comparator.comparing(ClassInfo::name))
                .toList();
        addJavaMigrations(allKnownImplementors, reflectiveClassProducer, javaMigrationClasses);
        List<Class<? extends JavaMigration>> migrationClasses = List.copyOf(javaMigrationClasses);

        final Map<String, Collection<Callback>> callbacks = FlywayCallbacksLocator.with(
                dataSourceNames,
                flywayBuildTimeConfig,
                combinedIndexBuildItem,
                reflectiveClassProducer).getCallbacks();
        Map<String, List<Class<? extends Callback>>> callbackClasses = new HashMap<>();
        callbacks.forEach((dataSourceName, instances) -> callbackClasses.put(dataSourceName,
                instances.stream().<Class<? extends Callback>> map(callback -> callback.getClass()).toList()));
        Map<String, List<Class<? extends Callback>>> capturedCallbackClasses = Map.copyOf(callbackClasses);

        serviceRegistrar.forService(APPLICATION_MIGRATIONS_SERVICE)
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> {
                    FlywayRecorder.setApplicationMigrationFiles(migrationFiles);
                    FlywayRecorder.setApplicationMigrationClasses(migrationClasses);
                    FlywayRecorder.setApplicationCallbackClasses(capturedCallbackClasses);
                });

        resourceProducer.produce(new NativeImageResourceBuildItem(applicationMigrations.toArray(new String[0])));
        return new MigrationStateBuildItem(migrationState);
    }

    private void addJavaMigrations(List<ClassInfo> candidates,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClassProducer,
            Set<Class<? extends JavaMigration>> javaMigrationClasses) throws ClassNotFoundException {
        for (ClassInfo javaMigration : candidates) {
            if (Modifier.isAbstract(javaMigration.flags())) {
                continue;
            }
            javaMigrationClasses.add(Class.forName(javaMigration.name().toString(), false,
                    Thread.currentThread().getContextClassLoader()).asSubclass(JavaMigration.class));
            reflectiveClassProducer.produce(
                    ReflectiveClassBuildItem.builder(javaMigration.name().toString()).build());
        }
    }

    @BuildStep
    @Produce(SyntheticBeansRuntimeInitBuildItem.class)
    @Record(ExecutionTime.RUNTIME_INIT)
    void createBeans(FlywayRecorder recorder,
            List<JdbcDataSourceBuildItem> jdbcDataSourceBuildItems,
            List<JdbcInitialSQLGeneratorBuildItem> sqlGeneratorBuildItems,
            BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeanBuildItemBuildProducer,
            MigrationStateBuildItem migrationsBuildItem,
            FlywayBuildTimeConfig flywayBuildTimeConfig) {
        // make a FlywayContainerProducer bean
        additionalBeans.produce(AdditionalBeanBuildItem.builder().addBeanClasses(FlywayContainerProducer.class).setUnremovable()
                .setDefaultScope(DotNames.SINGLETON).build());
        // add the @FlywayDataSource class otherwise it won't be registered as a qualifier
        additionalBeans.produce(AdditionalBeanBuildItem.builder().addBeanClass(FlywayDataSource.class).build());

        Collection<String> dataSourceNames = getDataSourceNames(jdbcDataSourceBuildItems);

        for (String dataSourceName : dataSourceNames) {
            var state = migrationsBuildItem.state.get(dataSourceName);
            boolean hasMigrations = !state.migrations.isEmpty();
            boolean createPossible = !hasMigrations
                    && sqlGeneratorBuildItems.stream().anyMatch(s -> s.getDatabaseName().equals(dataSourceName));
            var ressourcesLocations = state.resourcesLocations;

            SyntheticBeanBuildItem.ExtendedBeanConfigurator flywayContainerConfigurator = SyntheticBeanBuildItem
                    .configure(FlywayContainer.class)
                    .scope(Singleton.class)
                    .setRuntimeInit()
                    .unremovable()
                    .addInjectionPoint(ClassType.create(DotName.createSimple(FlywayContainerProducer.class)))
                    .addInjectionPoint(ClassType.create(DotName.createSimple(DataSource.class)),
                            AgroalDataSourceBuildUtil.qualifier(dataSourceName))
                    .startup()
                    .checkActive(recorder.flywayCheckActiveSupplier(dataSourceName))
                    .createWith(recorder.flywayContainerFunction(dataSourceName, hasMigrations, createPossible,
                            ressourcesLocations));

            AnnotationInstance flywayContainerQualifier;

            if (DataSourceUtil.isDefault(dataSourceName)) {
                flywayContainerConfigurator.addQualifier(Default.class);

                // Flyway containers used to be ordered with the default database coming first.
                // Some multitenant tests are relying on this order.
                flywayContainerConfigurator.priority(10);

                flywayContainerQualifier = AnnotationInstance.builder(Default.class).build();
            } else {
                String beanName = FLYWAY_CONTAINER_BEAN_NAME_PREFIX + dataSourceName;
                flywayContainerConfigurator.name(beanName);

                flywayContainerConfigurator.addQualifier().annotation(DotNames.NAMED).addValue("value", beanName).done();
                flywayContainerConfigurator.addQualifier().annotation(FlywayDataSource.class).addValue("value", dataSourceName)
                        .done();
                flywayContainerConfigurator.priority(5);

                flywayContainerQualifier = AnnotationInstance.builder(FlywayDataSource.class).add("value", dataSourceName)
                        .build();
            }

            syntheticBeanBuildItemBuildProducer.produce(flywayContainerConfigurator.done());

            SyntheticBeanBuildItem.ExtendedBeanConfigurator flywayConfigurator = SyntheticBeanBuildItem
                    .configure(Flyway.class)
                    .scope(Singleton.class)
                    .setRuntimeInit()
                    .unremovable()
                    .addInjectionPoint(ClassType.create(DotName.createSimple(FlywayContainer.class)), flywayContainerQualifier)
                    .startup()
                    .checkActive(recorder.flywayCheckActiveSupplier(dataSourceName))
                    .createWith(recorder.flywayFunction(dataSourceName));

            if (DataSourceUtil.isDefault(dataSourceName)) {
                flywayConfigurator.addQualifier(Default.class);
                flywayConfigurator.priority(10);
            } else {
                String beanName = FLYWAY_BEAN_NAME_PREFIX + dataSourceName;
                flywayConfigurator.name(beanName);
                flywayConfigurator.priority(5);

                flywayConfigurator.addQualifier().annotation(DotNames.NAMED).addValue("value", beanName).done();
                flywayConfigurator.addQualifier().annotation(FlywayDataSource.class).addValue("value", dataSourceName).done();
            }

            syntheticBeanBuildItemBuildProducer.produce(flywayConfigurator.done());
        }
    }

    @BuildStep
    public ServiceStartBuildItem startActions(ServiceRegistrar serviceRegistrar,
            BuildProducer<JdbcDataSourceSchemaReadyBuildItem> schemaReadyBuildItem,
            BuildProducer<InitTaskCompletedBuildItem> initializationCompleteBuildItem,
            List<JdbcDataSourceBuildItem> jdbcDataSourceBuildItems,
            MigrationStateBuildItem migrationsBuildItem) {

        List<String> dataSourceNames = List.copyOf(getDataSourceNames(jdbcDataSourceBuildItems));
        serviceRegistrar.forService("io.quarkus.flyway.start")
                .atPhase(Phase.INIT)
                .after(APPLICATION_MIGRATIONS_SERVICE)
                .require(FlywayRuntimeConfig.class)
                .require(BeanContainer.class)
                .afterBuildItem(JdbcDataSourceBuildItem.class)
                .afterBuildItem(SyntheticBeansRuntimeInitBuildItem.class)
                .onStart((ctx, config, beanContainer) -> {
                    for (String dataSourceName : dataSourceNames) {
                        FlywayRecorder.doStartActions(config, dataSourceName);
                    }
                });

        // once we are done running the migrations, we produce a build item indicating that the
        // schema is "ready"
        schemaReadyBuildItem.produce(new JdbcDataSourceSchemaReadyBuildItem(migrationsBuildItem.state.entrySet().stream()
                .filter(e -> !e.getValue().migrations.isEmpty())
                .map(Map.Entry::getKey)
                .toList()));
        initializationCompleteBuildItem.produce(new InitTaskCompletedBuildItem("flyway"));
        return new ServiceStartBuildItem("flyway");
    }

    @BuildStep
    public InitTaskBuildItem configureInitTask(ApplicationInfoBuildItem app) {
        return InitTaskBuildItem.create()
                .withName(app.getName() + "-flyway-init")
                .withTaskEnvVars(Map.of("QUARKUS_INIT_AND_EXIT", "true", "QUARKUS_FLYWAY_ACTIVE", "true"))
                .withAppEnvVars(Map.of("QUARKUS_FLYWAY_ACTIVE", "false"))
                .withSharedEnvironment(true)
                .withSharedFilesystem(true);
    }

    private Set<String> getDataSourceNames(List<JdbcDataSourceBuildItem> jdbcDataSourceBuildItems) {
        Set<String> result = new LinkedHashSet<>(jdbcDataSourceBuildItems.size());
        for (JdbcDataSourceBuildItem item : jdbcDataSourceBuildItems) {
            result.add(item.getName());
        }
        return result;
    }

    private void discoverApplicationMigrations(Collection<String> locations,
            BuildProducer<HotDeploymentWatchedFileBuildItem> hotDeploymentProducer,
            Set<String> resourcesLocations,
            Set<String> applicationMigrationResources)
            throws IOException {
        // Locations can be a comma separated list
        for (String location : locations) {
            location = normalizeLocation(location);
            if (location.startsWith(Location.FILESYSTEM_PREFIX)) {
                applicationMigrationResources.add(location);
                continue;
            }

            resourcesLocations.add(location);
            String finalLocation = location;
            // We need to restart/reprocess this if new migration files are added
            hotDeploymentProducer.produce(HotDeploymentWatchedFileBuildItem.builder()
                    .setRestartNeeded(true)
                    .setLocationPredicate(l -> l.startsWith(finalLocation))
                    .build());
            ClassPathUtils.consumeAsPaths(Thread.currentThread().getContextClassLoader(), location, path -> {
                Set<String> applicationMigrations = null;
                try {
                    applicationMigrations = FlywayProcessor.this.getApplicationMigrationsFromPath(finalLocation, path);
                } catch (IOException e) {
                    LOGGER.warnv(e,
                            "Can't process files in path %s", path);
                }
                if (applicationMigrations != null) {
                    applicationMigrationResources.addAll(applicationMigrations);
                }
            });
        }
    }

    private String normalizeLocation(String location) {
        if (location == null) {
            throw new IllegalStateException("Flyway migration location may not be null.");
        }

        // Strip any 'classpath:' protocol prefixes because they are assumed
        // but not recognized by ClassLoader.getResources()
        if (location.startsWith(CLASSPATH_APPLICATION_MIGRATIONS_PROTOCOL + ':')) {
            location = location.substring(CLASSPATH_APPLICATION_MIGRATIONS_PROTOCOL.length() + 1);
            if (location.startsWith("/")) {
                location = location.substring(1);
            }
        }
        if (!location.endsWith("/")) {
            location += "/";
        }

        return location;
    }

    private Set<String> getApplicationMigrationsFromPath(final String location, final Path rootPath)
            throws IOException {

        try (final Stream<Path> pathStream = Files.walk(rootPath)) {
            return pathStream.filter(Files::isRegularFile)
                    .map(it -> Paths.get(location, rootPath.relativize(it).toString()).normalize().toString())
                    // we don't want windows paths here since the paths are going to be used as classpath paths anyway
                    .map(it -> it.replace('\\', '/'))
                    .peek(it -> LOGGER.debugf("Discovered path: %s", it))
                    .collect(Collectors.toSet());
        }
    }

    public static final class MigrationStateBuildItem extends SimpleBuildItem {

        final Map<String, MigrationState> state;

        MigrationStateBuildItem(Map<String, MigrationState> state) {
            this.state = Collections.unmodifiableMap(state);
        }
    }

    public record MigrationState(Set<String> resourcesLocations, Set<String> migrations) {
    }
}
