package io.quarkus.datasource.deployment.devservices;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jboss.logging.Logger;
import org.testcontainers.images.AbstractImagePullPolicy;
import org.testcontainers.images.ImageData;
import org.testcontainers.images.ImagePullPolicy;
import org.testcontainers.images.PullPolicy;
import org.testcontainers.utility.DockerImageName;

import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.datasource.deployment.spi.DataSourceDefinedBuildItem;
import io.quarkus.datasource.deployment.spi.DataSourceFeatureRequirementBuildItem;
import io.quarkus.datasource.deployment.spi.DatabaseFeature;
import io.quarkus.datasource.deployment.spi.DefaultDataSourceDbKindBuildItem;
import io.quarkus.datasource.runtime.DataSourceBuildTimeConfig;
import io.quarkus.datasource.runtime.DataSourcesBuildTimeConfig;
import io.quarkus.datasource.runtime.DevServicesBuildTimeConfig;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.IsDevServicesSupportedByLaunchMode;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.DevServicesComposeProjectBuildItem;
import io.quarkus.deployment.builditem.DevServicesResultBuildItem;
import io.quarkus.deployment.builditem.DevServicesSharedNetworkBuildItem;
import io.quarkus.deployment.builditem.DockerStatusBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.console.ConsoleInstalledBuildItem;
import io.quarkus.deployment.console.StartupLogCompressor;
import io.quarkus.deployment.dev.devservices.DevServicesConfig;
import io.quarkus.deployment.logging.LoggingSetupBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.devservices.datasource.common.DatasourceStartable;
import io.quarkus.devservices.datasource.common.DevServicesDatasourceConfigurationHandlerBuildItem;
import io.quarkus.devservices.datasource.common.DevServicesDatasourceContainerConfig;
import io.quarkus.devservices.datasource.common.DevServicesDatasourceProvider;
import io.quarkus.devservices.datasource.common.DevServicesDatasourceProviderBuildItem;
import io.quarkus.devservices.datasource.common.DevServicesDatasourceResultBuildItem;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.configuration.ConfigUtils;
import io.quarkus.runtime.configuration.ConfigurationException;

@BuildSteps(onlyIf = { IsDevServicesSupportedByLaunchMode.class, DevServicesConfig.Enabled.class })
public class DevServicesDatasourceProcessor {

    private static final Logger log = Logger.getLogger(DevServicesDatasourceProcessor.class);
    private static final int DOCKER_PS_ID_LENGTH = 12;

    @BuildStep
    DevServicesDatasourceResultBuildItem launchDatabases(
            Capabilities capabilities,
            CurateOutcomeBuildItem curateOutcomeBuildItem,
            DockerStatusBuildItem dockerStatusBuildItem,
            DevServicesComposeProjectBuildItem composeProjectBuildItem,
            List<DefaultDataSourceDbKindBuildItem> installedDrivers,
            List<DevServicesDatasourceProviderBuildItem> devDBProviders,
            List<DevServicesSharedNetworkBuildItem> devServicesSharedNetworkBuildItem,
            DataSourcesBuildTimeConfig dataSourcesBuildTimeConfig,
            List<DataSourceDefinedBuildItem> definedDatasources,
            LaunchModeBuildItem launchMode,
            List<DevServicesDatasourceConfigurationHandlerBuildItem> configurationHandlerBuildItems,
            List<DataSourceFeatureRequirementBuildItem> featureRequirements,
            BuildProducer<DevServicesResultBuildItem> devServicesResultBuildItemBuildProducer,
            Optional<ConsoleInstalledBuildItem> consoleInstalledBuildItem,
            LoggingSetupBuildItem loggingSetupBuildItem,
            DevServicesConfig devServicesConfig) {

        boolean useSharedNetwork = DevServicesSharedNetworkBuildItem.isSharedNetworkRequired(devServicesConfig,
                devServicesSharedNetworkBuildItem);

        Map<String, DevServicesDatasourceResultBuildItem.DbResult> results = new HashMap<>();

        Map<String, Set<DatabaseFeature>> featuresByDatasource = featureRequirements
                .stream()
                .collect(Collectors.groupingBy(
                        DataSourceFeatureRequirementBuildItem::getDatasourceName,
                        Collectors.mapping(
                                DataSourceFeatureRequirementBuildItem::getFeature,
                                Collectors.toSet())));
        //now we need to figure out if we need to launch some databases
        //note that because we run in dev and test mode only we know the runtime
        //config at build time, as they both execute in the same JVM

        Map<String, List<DevServicesDatasourceConfigurationHandlerBuildItem>> configHandlersByDbType = configurationHandlerBuildItems
                .stream()
                .collect(Collectors.toMap(DevServicesDatasourceConfigurationHandlerBuildItem::getDbKind,
                        Collections::singletonList,
                        (configurationHandlerBuildItems1, configurationHandlerBuildItems2) -> {
                            List<DevServicesDatasourceConfigurationHandlerBuildItem> ret = new ArrayList<>();
                            ret.addAll(configurationHandlerBuildItems1);
                            ret.addAll(configurationHandlerBuildItems2);
                            return ret;
                        }));
        Map<String, DevServicesDatasourceProvider> devDBProviderMap = devDBProviders.stream()
                .filter(d -> d.getDevServicesProvider() != null)
                .collect(Collectors.toMap(DevServicesDatasourceProviderBuildItem::getDatabase,
                        DevServicesDatasourceProviderBuildItem::getDevServicesProvider));

        Set<String> definedDatasourceNames = definedDatasources.stream().map(DataSourceDefinedBuildItem::getName)
                .collect(Collectors.toSet());
        Map<String, Object> newDatasourceConfigs = buildMapFromBuildConfig(dataSourcesBuildTimeConfig,
                definedDatasourceNames);

        for (DataSourceDefinedBuildItem ds : definedDatasources) {
            String name = ds.getName();
            DataSourceBuildTimeConfig config = dataSourcesBuildTimeConfig.dataSources().get(name);
            Set<DatabaseFeature> features = featuresByDatasource
                    .getOrDefault(name, Collections.emptySet());
            DevServicesResultBuildItem devService = startDevDb(name, capabilities,
                    ds,
                    devDBProviderMap, config, configHandlersByDbType,
                    dockerStatusBuildItem, composeProjectBuildItem,
                    launchMode.getLaunchMode(), consoleInstalledBuildItem, loggingSetupBuildItem,
                    devServicesConfig, useSharedNetwork, newDatasourceConfigs, features);
            if (devService != null) {
                devServicesResultBuildItemBuildProducer.produce(devService);
            }
        }

        return new DevServicesDatasourceResultBuildItem(results);
    }

    /**
     * Returns a map of properties that can trigger a datasource dev service restart if modified.
     * Only includes datasources that are actually defined.
     */
    private static Map<String, Object> buildMapFromBuildConfig(DataSourcesBuildTimeConfig dataSourcesBuildTimeConfig,
            Set<String> definedDatasourceNames) {
        Map<String, Object> res = new HashMap<>();
        for (String name : definedDatasourceNames) {
            DataSourceBuildTimeConfig config = dataSourcesBuildTimeConfig.dataSources().get(name);
            res.put(name + ".db-kind", config.dbKind());
            res.put(name + ".db-version", config.dbVersion());
            res.put(name + ".devservices.command", config.devservices().command());
            res.put(name + ".devservices.container-env", config.devservices().containerEnv());
            res.put(name + ".devservices.container-properties.", config.devservices().containerProperties());
            res.put(name + ".devservices.db-name", config.devservices().dbName());
            res.put(name + ".devservices.image-name", config.devservices().imageName());
            res.put(name + ".devservices.image-pull-policy", config.devservices().imagePullPolicy());
            res.put(name + ".devservices.init-script-path", config.devservices().initScriptPath());
            res.put(name + ".devservices.init-privileged-script-path", config.devservices().initPrivilegedScriptPath());
            res.put(name + ".devservices.password", config.devservices().password());
            res.put(name + ".devservices.port", config.devservices().port());
            res.put(name + ".devservices.properties", config.devservices().properties());
            res.put(name + ".devservices.reuse", config.devservices().reuse());
            res.put(name + ".devservices.shared", config.devservices().shared());
            res.put(name + ".devservices.service-name", config.devservices().serviceName());
            res.put(name + ".devservices.username", config.devservices().username());
            res.put(name + ".devservices.volumes", config.devservices().volumes());
            Optional<String> username = ConfigUtils.getFirstOptionalValue(
                    DataSourceUtil.dataSourcePropertyKeys(name, "username"), String.class);
            res.put(name + ".username", username);
            Optional<String> password = ConfigUtils.getFirstOptionalValue(
                    DataSourceUtil.dataSourcePropertyKeys(name, "password"), String.class);
            res.put(name + ".password", password);
        }
        return res;
    }

    private DevServicesResultBuildItem startDevDb(
            String dbName,
            Capabilities capabilities,
            DataSourceDefinedBuildItem definition,
            Map<String, DevServicesDatasourceProvider> devDBProviders,
            DataSourceBuildTimeConfig dataSourceBuildTimeConfig,
            Map<String, List<DevServicesDatasourceConfigurationHandlerBuildItem>> configurationHandlerBuildItems,
            DockerStatusBuildItem dockerStatusBuildItem,
            DevServicesComposeProjectBuildItem composeProjectBuildItem, LaunchMode launchMode,
            Optional<ConsoleInstalledBuildItem> consoleInstalledBuildItem,
            LoggingSetupBuildItem loggingSetupBuildItem, DevServicesConfig devServicesConfig, boolean useSharedNetwork,
            Map<String, Object> configForWhichChangesShouldTriggerARestart,
            Set<DatabaseFeature> requiredFeatures) {

        String dataSourcePrettyName = getDataSourcePrettyName(dbName);

        if (!shouldStart(dbName, dataSourceBuildTimeConfig, useSharedNetwork, dataSourcePrettyName)) {
            return null;
        }

        String defaultDbKind = definition.getDbKind();

        DevServicesDatasourceProvider devDbProvider = devDBProviders.get(defaultDbKind);
        List<DevServicesDatasourceConfigurationHandlerBuildItem> configHandlers = configurationHandlerBuildItems
                .get(defaultDbKind);

        if (!shouldStartBasedOnConfigHandler(dbName, devDBProviders, dataSourceBuildTimeConfig,
                configurationHandlerBuildItems, dockerStatusBuildItem, launchMode, devDbProvider, configHandlers, defaultDbKind,
                dataSourcePrettyName)) {
            return null;
        }

        //ok, so we know we need to start one
        StartupLogCompressor compressor = getCompressor(launchMode, consoleInstalledBuildItem, loggingSetupBuildItem,
                dataSourcePrettyName, defaultDbKind);

        try {
            DevServicesDatasourceContainerConfig containerConfig = getContainerConfig(dataSourceBuildTimeConfig,
                    dbName, requiredFeatures, defaultDbKind);

            Map<String, Function<DatasourceStartable, String>> deferredConfigProviders = new HashMap<>();
            for (DevServicesDatasourceConfigurationHandlerBuildItem devDbConfigurationHandlerBuildItem : configHandlers) {
                Map<String, Function<DatasourceStartable, String>> properties = devDbConfigurationHandlerBuildItem
                        .getDeferredConfigProviderFunction().apply(
                                dbName);
                processConfigMap(capabilities, properties, deferredConfigProviders);
            }

            Optional<String> usernameFromConfig = ConfigUtils.getFirstOptionalValue(
                    DataSourceUtil.dataSourcePropertyKeys(dbName, "username"),
                    String.class);
            Optional<String> passwordFromConfig = ConfigUtils.getFirstOptionalValue(
                    DataSourceUtil.dataSourcePropertyKeys(dbName, "password"),
                    String.class);

            String feature = devDbProvider.getFeature();

            DevServicesResultBuildItem buildItem = devDbProvider
                    .findRunningSharedDatasource(launchMode, containerConfig)
                    .or(() -> devDbProvider.findRunningComposeDatasource(launchMode, useSharedNetwork, containerConfig,
                            composeProjectBuildItem))
                    .map(datasource -> DevServicesResultBuildItem.discovered().feature(feature).containerId(datasource.id())
                            .config(makeConfigMapForRunningDatasource(dbName, capabilities, configHandlers, datasource))
                            .build())
                    .orElseGet(() -> {
                        DatasourceStartable startable = devDbProvider
                                .createDatasourceStartable(
                                        usernameFromConfig,
                                        passwordFromConfig,
                                        dbName, containerConfig,
                                        launchMode, useSharedNetwork, devServicesConfig.timeout());

                        Map<String, String> credentials = new HashMap<>();
                        setDataSourceProperties(credentials, dbName, "username", startable.getUsername());
                        setDataSourceProperties(credentials, dbName, "password", startable.getPassword());

                        return DevServicesResultBuildItem.owned().feature(feature).startable(() -> startable)
                                .serviceName(dbName)
                                .serviceConfig(configForWhichChangesShouldTriggerARestart)
                                .config(credentials)
                                .configProvider(s -> resolveDeferredConfig(s, deferredConfigProviders))
                                .postStartHook((s) -> {
                                    String id = s.runningDevServicesDatasource().id();
                                    logStart(id, dataSourcePrettyName, defaultDbKind);
                                })
                                .build();
                    });

            compressor.close();

            return buildItem;
        } catch (Throwable t) {
            compressor.closeAndDumpCaptured();
            throw new RuntimeException(t);
        }
    }

    private static void logStart(String id, String dataSourcePrettyName, String defaultDbKind) {
        if (id == null) {
            log.infof("Dev Services for %s (%s) started", dataSourcePrettyName, defaultDbKind);
        } else {
            log.infof("Dev Services for %s (%s) started - container ID is %s", dataSourcePrettyName,
                    defaultDbKind,
                    id.length() > DOCKER_PS_ID_LENGTH
                            ? id.substring(0,
                                    DOCKER_PS_ID_LENGTH)
                            : id);
        }
    }

    private static StartupLogCompressor getCompressor(LaunchMode launchMode,
            Optional<ConsoleInstalledBuildItem> consoleInstalledBuildItem, LoggingSetupBuildItem loggingSetupBuildItem,
            String dataSourcePrettyName, String defaultDbKind) {
        return new StartupLogCompressor(
                (launchMode == LaunchMode.TEST ? "(test) " : "") + "Database for " + dataSourcePrettyName
                        + " (" + defaultDbKind + ") starting:",
                consoleInstalledBuildItem,
                loggingSetupBuildItem);
    }

    private static String getDataSourcePrettyName(String dbName) {
        return DataSourceUtil.isDefault(dbName) ? "default datasource" : "datasource " + dbName;
    }

    private static void maybeWarnAboutMissingProvider(
            Map<String, List<DevServicesDatasourceConfigurationHandlerBuildItem>> configurationHandlerBuildItems,
            Map<String, DevServicesDatasourceProvider> devDBProviderMap,
            String defaultDbKind, String dataSourcePrettyName) {
        boolean hasProvider = devDBProviderMap.containsKey(defaultDbKind);
        boolean hasConfigHandler = configurationHandlerBuildItems
                .containsKey(defaultDbKind);
        if (!hasProvider || !hasConfigHandler) {
            log.warn("Unable to start Dev Services for " + dataSourcePrettyName
                    + " as this datasource type (" + defaultDbKind + ") does not support Dev Services");
        }
    }

    private Map<String, String> makeConfigMapForRunningDatasource(String dbName, Capabilities capabilities,
            List<DevServicesDatasourceConfigurationHandlerBuildItem> configHandlers,
            DevServicesDatasourceProvider.RunningDevServicesDatasource datasource) {
        Map<String, String> devDebProperties = new HashMap<>();
        for (DevServicesDatasourceConfigurationHandlerBuildItem devDbConfigurationHandlerBuildItem : configHandlers) {
            Map<String, String> properties = devDbConfigurationHandlerBuildItem.getConfigProviderFunction().apply(dbName,
                    datasource);
            processConfigMap(capabilities, properties, devDebProperties);
        }
        if (datasource.username() != null) {
            setDataSourceProperties(devDebProperties, dbName, "username", datasource.username());
        }
        if (datasource.password() != null) {
            setDataSourceProperties(devDebProperties, dbName, "password", datasource.password());
        }
        return devDebProperties;
    }

    private static Map<String, String> resolveDeferredConfig(DatasourceStartable startable,
            Map<String, Function<DatasourceStartable, String>> deferredConfigProviders) {
        Map<String, String> resolved = new HashMap<>();
        for (Map.Entry<String, Function<DatasourceStartable, String>> entry : deferredConfigProviders.entrySet()) {
            resolved.put(entry.getKey(), entry.getValue().apply(startable));
        }
        return resolved;
    }

    private static <T> void processConfigMap(Capabilities capabilities, Map<String, T> properties,
            Map<String, T> devDebProperties) {
        for (Map.Entry<String, T> entry : properties.entrySet()) {
            if (entry.getKey().contains(".jdbc.") && entry.getKey().endsWith(".url")) {
                if (capabilities.isCapabilityWithPrefixPresent(Capability.AGROAL)) {
                    devDebProperties.put(entry.getKey(), entry.getValue());
                }
            } else {
                devDebProperties.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private static boolean shouldStartBasedOnConfigHandler(String dbName,
            Map<String, DevServicesDatasourceProvider> devDBProviderMap,
            DataSourceBuildTimeConfig dataSourceBuildTimeConfig,
            Map<String, List<DevServicesDatasourceConfigurationHandlerBuildItem>> configurationHandlerBuildItems,
            DockerStatusBuildItem dockerStatusBuildItem, LaunchMode launchMode,
            DevServicesDatasourceProvider devDbProvider,
            List<DevServicesDatasourceConfigurationHandlerBuildItem> configHandlers, String defaultDbKind,
            String dataSourcePrettyName) {
        if (devDbProvider == null || configHandlers == null) {
            maybeWarnAboutMissingProvider(configurationHandlerBuildItems, devDBProviderMap,
                    defaultDbKind,
                    dataSourcePrettyName);
            return false;
        }

        if (dataSourceBuildTimeConfig.devservices().enabled().isEmpty()) {
            for (DevServicesDatasourceConfigurationHandlerBuildItem i : configHandlers) {
                if (i.getCheckConfiguredFunction().test(dbName)) {
                    //this database has explicit configuration
                    //we don't start the devservices
                    log.debug("Not starting Dev Services for " + dataSourcePrettyName
                            + " as it has explicit configuration");
                    return false;
                }
            }
        }

        if (devDbProvider.isDockerRequired() && !dockerStatusBuildItem.isContainerRuntimeAvailable()) {
            String message = "Please configure the datasource URL for " + dataSourcePrettyName
                    + " or ensure the Docker daemon is up and running.";
            if (launchMode == LaunchMode.TEST) {
                throw new IllegalStateException(message);
            } else {
                // in dev-mode we just want to warn users and allow them to recover
                log.warn(message);
                return false;
            }

        }
        return true;
    }

    private static boolean shouldStart(String dbName, DataSourceBuildTimeConfig dataSourceBuildTimeConfig,
            boolean useSharedNetwork, String dataSourcePrettyName) {
        if (!ConfigUtils.getFirstOptionalValue(
                DataSourceUtil.dataSourcePropertyKeys(dbName, "active"), Boolean.class)
                .orElse(true)) {
            log.debug("Not starting Dev Services for " + dataSourcePrettyName
                    + " as the datasource has been deactivated in the configuration");
            return false;
        }

        if (!(dataSourceBuildTimeConfig.devservices().enabled().orElse(true))) {
            log.debug("Not starting Dev Services for " + dataSourcePrettyName
                    + " as it has been disabled in the configuration");
            return false;
        }

        if (useSharedNetwork && dataSourceBuildTimeConfig.devservices().port().isPresent()) {
            throw new ConfigurationException(String.format(Locale.ROOT,
                    "Cannot set a port for the Dev Service of datasource '%s' using '%s', because it is using a shared network, which disables port mapping",
                    DataSourceUtil.dataSourcePropertyKey(dbName, "devservices.port"),
                    dataSourcePrettyName));
        }
        return true;
    }

    private static DevServicesDatasourceContainerConfig getContainerConfig(
            DataSourceBuildTimeConfig dataSourceBuildTimeConfig,
            String datasourceName,
            Set<DatabaseFeature> requiredFeatures,
            String dbKind) {
        return new DevServicesDatasourceContainerConfig(
                dataSourceBuildTimeConfig.devservices().imageName(),
                dataSourceBuildTimeConfig.devservices().imagePullPolicy().map(DevServicesDatasourceProcessor::imagePullPolicy),
                dataSourceBuildTimeConfig.devservices().containerEnv(),
                dataSourceBuildTimeConfig.devservices().containerProperties(),
                dataSourceBuildTimeConfig.devservices().properties(),
                dataSourceBuildTimeConfig.devservices().port(),
                dataSourceBuildTimeConfig.devservices().command(),
                dataSourceBuildTimeConfig.devservices().dbName(),
                dataSourceBuildTimeConfig.devservices().username(),
                dataSourceBuildTimeConfig.devservices().password(),
                dataSourceBuildTimeConfig.devservices().initScriptPath(),
                dataSourceBuildTimeConfig.devservices().initPrivilegedScriptPath(),
                dataSourceBuildTimeConfig.devservices().volumes(),
                dataSourceBuildTimeConfig.devservices().reuse(),
                dataSourceBuildTimeConfig.devservices().showLogs(),
                datasourceName,
                requiredFeatures,
                dataSourceBuildTimeConfig.devservices().shared(),
                dataSourceBuildTimeConfig.devservices().serviceName().orElse(dbKind));
    }

    private static ImagePullPolicy imagePullPolicy(DevServicesBuildTimeConfig.ImagePullPolicy imagePullPolicy) {
        return switch (imagePullPolicy) {
            case ALWAYS -> PullPolicy.alwaysPull();
            // unlike PullPolicy.defaultPolicy(), this does not depend on the pull.policy set in testcontainers.properties
            case MISSING -> new AbstractImagePullPolicy() {
                @Override
                protected boolean shouldPullCached(DockerImageName imageName, ImageData localImageData) {
                    return false;
                }
            };
            case NEVER -> imageName -> false;
        };
    }

    private void setDataSourceProperties(Map<String, String> propertiesMap, String dbName, String propertyKeyRadical,
            String value) {
        // the user configuration has priority over Dev Services, so there is no need to set a property the user already
        // set; setting it with a different quoted or unquoted datasource name would make the key ambiguous
        if (ConfigUtils.isAnyPropertyPresent(DataSourceUtil.dataSourcePropertyKeys(dbName, propertyKeyRadical))) {
            return;
        }
        propertiesMap.put(DataSourceUtil.dataSourcePropertyKey(dbName, propertyKeyRadical), value);
    }

}
