package io.quarkus.devservices.deployment;

import static io.quarkus.deployment.dev.testing.MessageFormat.BOLD;
import static io.quarkus.deployment.dev.testing.MessageFormat.GREEN;
import static io.quarkus.deployment.dev.testing.MessageFormat.NO_BOLD;
import static io.quarkus.deployment.dev.testing.MessageFormat.NO_UNDERLINE;
import static io.quarkus.deployment.dev.testing.MessageFormat.RED;
import static io.quarkus.deployment.dev.testing.MessageFormat.RESET;
import static io.quarkus.deployment.dev.testing.MessageFormat.UNDERLINE;
import static io.quarkus.devservices.common.ConfigureUtil.configureLabels;
import static io.quarkus.devservices.common.ConfigureUtil.shouldConfigureSharedServiceLabel;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Flow;
import java.util.concurrent.SubmissionPublisher;
import java.util.function.Supplier;

import org.jboss.logging.Logger;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.FrameConsumerResultCallback;
import org.testcontainers.containers.output.OutputFrame;

import com.github.dockerjava.api.command.LogContainerCmd;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.ContainerNetworkSettings;

import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.IsDevServicesSupportedByLaunchMode;
import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.ApplicationInstanceIdBuildItem;
import io.quarkus.deployment.builditem.ConsoleCommandBuildItem;
import io.quarkus.deployment.builditem.CuratedApplicationShutdownBuildItem;
import io.quarkus.deployment.builditem.DevServicesComposeProjectBuildItem;
import io.quarkus.deployment.builditem.DevServicesCustomizerBuildItem;
import io.quarkus.deployment.builditem.DevServicesLauncherConfigResultBuildItem;
import io.quarkus.deployment.builditem.DevServicesNetworkIdBuildItem;
import io.quarkus.deployment.builditem.DevServicesRegistryBuildItem;
import io.quarkus.deployment.builditem.DevServicesResultBuildItem;
import io.quarkus.deployment.builditem.DevServicesSharedNetworkBuildItem;
import io.quarkus.deployment.builditem.DockerStatusBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.RunTimeConfigBuilderBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.console.ConsoleCommand;
import io.quarkus.deployment.console.ConsoleStateManager;
import io.quarkus.deployment.dev.devservices.ContainerInfo;
import io.quarkus.deployment.dev.devservices.DevServiceDescriptionBuildItem;
import io.quarkus.deployment.dev.devservices.DevServicesConfig;
import io.quarkus.deployment.util.ContainerRuntimeUtil;
import io.quarkus.deployment.util.ContainerRuntimeUtil.ContainerRuntime;
import io.quarkus.dev.spi.DevModeType;
import io.quarkus.devservice.runtime.config.DevServicesConfigBuilder;
import io.quarkus.devservices.common.ContainerUtil;
import io.quarkus.devservices.common.Labels;
import io.quarkus.devservices.common.StartableContainer;
import io.quarkus.devservices.crossclassloader.runtime.RunningDevServicesRegistry;
import io.quarkus.devservices.crossclassloader.runtime.RunningService;
import io.quarkus.devui.spi.buildtime.FooterLogBuildItem;
import io.quarkus.runtime.LaunchMode;
import io.smallrye.config.Config;

public class DevServicesProcessor {

    private static final Logger log = Logger.getLogger(DevServicesProcessor.class);

    private static final String EXEC_FORMAT = "%s exec -it %s /bin/bash";

    static volatile ConsoleStateManager.ConsoleContext context;
    static volatile boolean logForwardEnabled = false;
    static Set<ContainerLogForwarder> containerLogForwarders = new HashSet<>();

    @BuildStep
    public DevServicesNetworkIdBuildItem networkId(
            DevServicesConfig devServicesConfig,
            List<DevServicesSharedNetworkBuildItem> sharedNetworkBuildItems,
            Optional<DevServicesComposeProjectBuildItem> composeProjectBuildItem) {
        Optional<String> configuredNetwork = Config.get().getOptionalValue(
                "quarkus.test.container.network", String.class);
        String networkId = configuredNetwork.flatMap(this::getOrCreateNetworkId)
                .or(() -> composeProjectBuildItem.map(DevServicesComposeProjectBuildItem::getDefaultNetworkId))
                .orElseGet(() -> (devServicesConfig.launchOnSharedNetwork() || !sharedNetworkBuildItems.isEmpty())
                        ? getSharedNetworkId()
                        : null);
        return new DevServicesNetworkIdBuildItem(networkId);
    }

    private Optional<String> getOrCreateNetworkId(String name) {
        // Skip creation for pre-defined/reserved network names
        if ("default".equals(name) || // alias to choose the platform-specific default network stack
                "host".equals(name) || // NetworkMode host is selected
                "none".equals(name) || // NetworkMode none is selected
                "bridge".equals(name) || // NetworkMode bridge is selected (default network on Linux)
                "nat".equals(name) || // NetworkMode nat is selected (default network on Windows)
                "container".equals(name) || // NetworkMode container is selected
                name.startsWith("container:") // NetworkMode container is selected with a specific container name or id
        ) {
            return Optional.of(name);
        }
        var networks = DockerClientFactory.lazyClient().listNetworksCmd().exec();
        for (var network : networks) {
            if (network.getName().equals(name)) {
                return Optional.of(network.getId());
            }
        }
        // if the network doesn't exist, create it
        try {
            // do the cleanup in a shutdown hook because there might be more services (launched via QuarkusTestResourceLifecycleManager) connected to the network
            String id = DockerClientFactory.lazyClient().createNetworkCmd().withName(name).exec().getId();
            Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        DockerClientFactory.lazyClient().removeNetworkCmd(id).exec();
                    } catch (Exception e) {
                        log.errorf("Unable to delete container network '%s'", id);
                    }
                }
            }));
            return Optional.of(id);
        } catch (Exception e) {
            log.warnf(e, "Creating container network '%s' completed unsuccessfully", name);
            return Optional.empty();
        }
    }

    @BuildStep(onlyIf = IsDevServicesSupportedByLaunchMode.class)
    @Produce(ServiceStartBuildItem.class)
    public DevServicesCustomizerBuildItem containerCustomizer(LaunchModeBuildItem launchModeBuildItem,
            DevServicesConfig devServicesConfig) {
        return new DevServicesCustomizerBuildItem((devService, startable) -> {
            LaunchMode launchMode = launchModeBuildItem.getLaunchMode();
            if (startable instanceof StartableContainer startableContainer) {
                GenericContainer<?> container = startableContainer.getContainer();
                configureLabels(container, launchMode);
                if (shouldConfigureSharedServiceLabel(launchMode)) {
                    container.withLabel(Labels.QUARKUS_DEV_SERVICE, devService.getServiceName());
                }
                devServicesConfig.timeout().ifPresent(container::withStartupTimeout);
            } else if (startable instanceof GenericContainer container) {
                configureLabels(container, launchMode);
                devServicesConfig.timeout().ifPresent(container::withStartupTimeout);
                if (shouldConfigureSharedServiceLabel(launchMode)) {
                    container.withLabel(Labels.QUARKUS_DEV_SERVICE, devService.getServiceName());
                }
            }
            return startable;
        });
    }

    /**
     * Get the network id from the shared testcontainers network, Creates the SHARED Network instance if not already created
     *
     * @return the network id if available, null otherwise
     */
    private String getSharedNetworkId() {
        try {
            Method id;
            Object sharedNetwork;
            var tccl = Thread.currentThread().getContextClassLoader();
            if (tccl.getName().contains("Deployment")) {
                Class<?> networkClass = tccl.getParent().loadClass("org.testcontainers.containers.Network");
                sharedNetwork = networkClass.getField("SHARED").get(null);
                Class<?> networkImplClass = tccl.getParent().loadClass("org.testcontainers.containers.Network$NetworkImpl");
                id = networkImplClass.getDeclaredMethod("getId");
            } else {
                sharedNetwork = Network.SHARED;
                id = Network.NetworkImpl.class.getDeclaredMethod("getId");
            }
            return (String) id.invoke(sharedNetwork);
        } catch (Exception e) {
            return null;
        }
    }

    @BuildStep(onlyIf = IsDevServicesSupportedByLaunchMode.class)
    @Produce(ServiceStartBuildItem.class)
    DevServicesRegistryBuildItem devServicesRegistry(LaunchModeBuildItem launchMode,
            ApplicationInstanceIdBuildItem applicationId,
            DevServicesConfig devServicesConfig,
            CuratedApplicationShutdownBuildItem shutdownBuildItem) {
        // Capture the build time configuration of this augmentation. The services only start later, when it is no
        // longer registered for the deployment classloader, and QuarkusConfigFactory may hold another application's
        DevServicesRegistryBuildItem registryBuildItem = new DevServicesRegistryBuildItem(applicationId.getUUID(),
                devServicesConfig, launchMode.getLaunchMode(), Config.get());
        shutdownBuildItem.addCloseTask(closeOwnRunningServices(applicationId.getUUID(), launchMode.getLaunchMode().name()),
                true);
        return registryBuildItem;
    }

    /**
     * The task outlives the augmentation that adds it, so it must not capture the {@link DevServicesRegistryBuildItem}, whose
     * build time configuration references the deployment class loader.
     */
    private static Runnable closeOwnRunningServices(UUID applicationUuid, String launchMode) {
        return () -> RunningDevServicesRegistry.INSTANCE.closeOwnRunningServices(applicationUuid, launchMode);
    }

    /**
     * Provides the {@link RunningDevServicesRegistry}, shared across class loaders, to the services that publish values
     * of the running application to its dev services, with {@link RunningDevServicesRegistry#publish}.
     */
    @BuildStep(onlyIf = IsDevServicesSupportedByLaunchMode.class)
    void runningDevServicesRegistry(ServiceRegistrar serviceRegistrar) {
        serviceRegistrar.forService(RunningDevServicesRegistry.class)
                .atPhase(Phase.INFRASTRUCTURE)
                .onStart(ctx -> RunningDevServicesRegistry.INSTANCE);
    }

    @BuildStep
    public void registerDevResourcesConfigSource(BuildProducer<RunTimeConfigBuilderBuildItem> runtimeConfigBuilders) {
        // Once all the dev services are registered, we can share config
        runtimeConfigBuilders.produce(new RunTimeConfigBuilderBuildItem(DevServicesConfigBuilder.class));
    }

    @BuildStep(onlyIf = { IsLocalDevelopment.class, IsDevServicesSupportedByLaunchMode.class, DevServicesConfig.Enabled.class })
    public List<DevServiceDescriptionBuildItem> config(
            DockerStatusBuildItem dockerStatusBuildItem,
            BuildProducer<ConsoleCommandBuildItem> commandBuildItemBuildProducer,
            BuildProducer<FooterLogBuildItem> footerLogProducer,
            LaunchModeBuildItem launchModeBuildItem,
            Optional<DevServicesLauncherConfigResultBuildItem> devServicesLauncherConfig,
            List<DevServicesResultBuildItem> devServicesResults,
            DevServicesRegistryBuildItem devServicesRegistry) {
        containerLogForwarders.clear();
        List<DevServiceDescriptionBuildItem> serviceDescriptions = buildServiceDescriptions(
                dockerStatusBuildItem, devServicesResults, devServicesRegistry,
                devServicesLauncherConfig);

        for (DevServiceDescriptionBuildItem devService : serviceDescriptions) {

            containerLogForwarders.add(new ContainerLogForwarder(devService));

        }

        // Build commands if we are in local dev mode
        if (launchModeBuildItem.getDevModeType().orElse(null) != DevModeType.LOCAL) {
            return serviceDescriptions;
        }

        commandBuildItemBuildProducer.produce(
                new ConsoleCommandBuildItem(new DevServicesCommand(serviceDescriptions)));

        // Dev UI Log stream
        for (DevServiceDescriptionBuildItem service : serviceDescriptions) {

            footerLogProducer.produce(new FooterLogBuildItem(service.getName(), () -> {
                ContainerInfo containerInfo = service.getContainerInfo();
                return createLogPublisher(containerInfo);
            }));
        }

        if (context == null) {
            context = ConsoleStateManager.INSTANCE.createContext("Dev Services");
        }
        context.reset(
                new ConsoleCommand('c', "Show Dev Services containers", null, () -> {
                    List<DevServiceDescriptionBuildItem> descriptions = buildServiceDescriptions(
                            dockerStatusBuildItem, devServicesResults, devServicesRegistry,
                            devServicesLauncherConfig);
                    StringBuilder builder = new StringBuilder();
                    builder.append("\n\n")
                            .append(RED + "==" + RESET + " " + UNDERLINE + "Dev Services" + NO_UNDERLINE)
                            .append("\n\n");
                    for (DevServiceDescriptionBuildItem devService : descriptions) {
                        printDevService(builder, devService, true);
                        builder.append("\n");
                    }
                    System.out.println(builder);
                }),
                new ConsoleCommand('g', "Follow Dev Services logs in the console",
                        new ConsoleCommand.HelpState(() -> logForwardEnabled ? GREEN : RED,
                                () -> logForwardEnabled ? "enabled" : "disabled"),
                        this::toggleLogForwarders));
        return serviceDescriptions;
    }

    private Flow.Publisher<String> createLogPublisher(ContainerInfo containerInfo) {

        try (FrameConsumerResultCallback resultCallback = new FrameConsumerResultCallback()) {
            SubmissionPublisher<String> publisher = new SubmissionPublisher<>();
            resultCallback.addConsumer(OutputFrame.OutputType.STDERR,
                    frame -> publisher.submit(frame.getUtf8String()));
            resultCallback.addConsumer(OutputFrame.OutputType.STDOUT,
                    frame -> publisher.submit(frame.getUtf8String()));
            if (containerInfo != null) {
                String containerId = containerInfo.id();
                LogContainerCmd logCmd = DockerClientFactory.lazyClient()
                        .logContainerCmd(containerId)
                        .withFollowStream(true)
                        .withTailAll()
                        .withStdErr(true)
                        .withStdOut(true);
                logCmd.exec(resultCallback);
            }

            return publisher;
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private List<DevServiceDescriptionBuildItem> buildServiceDescriptions(
            DockerStatusBuildItem dockerStatusBuildItem,
            List<DevServicesResultBuildItem> devServicesResults,
            DevServicesRegistryBuildItem devServicesRegistry,
            Optional<DevServicesLauncherConfigResultBuildItem> devServicesLauncherConfig) {

        // Build descriptions
        Set<String> configKeysFromDevServices = new HashSet<>();
        List<DevServiceDescriptionBuildItem> descriptions = new ArrayList<>();
        for (DevServicesResultBuildItem buildItem : devServicesResults) {
            configKeysFromDevServices.addAll(buildItem.getConfig().keySet());
            descriptions.add(toDevServiceDescription(buildItem, buildItem::getContainerId,
                    dockerStatusBuildItem.isContainerRuntimeAvailable(),
                    devServicesRegistry));
        }
        // Sort descriptions by name
        descriptions.sort(Comparator.comparing(DevServiceDescriptionBuildItem::getName));
        // Add description from other dev service configs as last
        if (devServicesLauncherConfig.isPresent()) {
            Map<String, String> config = new TreeMap<>(devServicesLauncherConfig.get().getConfig());
            for (String key : configKeysFromDevServices) {
                config.remove(key);
            }
            if (!config.isEmpty()) {
                descriptions.add(new DevServiceDescriptionBuildItem("Additional Dev Services config", config));
            }
        }
        return descriptions;
    }

    private Optional<Container> fetchContainerInfo(String containerId, boolean isContainerRuntimeAvailable) {
        if (containerId == null || !isContainerRuntimeAvailable) {
            return Optional.empty();
        }
        return DockerClientFactory.lazyClient().listContainersCmd()
                .withIdFilter(Collections.singleton(containerId))
                .withShowAll(true)
                .exec()
                .stream()
                .findAny();
    }

    private DevServiceDescriptionBuildItem toDevServiceDescription(DevServicesResultBuildItem buildItem,
            Supplier<String> containerIdFun,
            boolean isContainerRuntimeAvailable,
            DevServicesRegistryBuildItem devServicesRegistry) {
        if (!buildItem.isStartable()) {
            return new DevServiceDescriptionBuildItem(buildItem.getName(), buildItem.getDescription(),
                    toContainerInfo(containerIdFun, isContainerRuntimeAvailable), buildItem.getConfig());
        } else {
            return new DevServiceDescriptionBuildItem(buildItem.getName(),
                    buildItem.getDescription(),
                    toContainerInfo(() -> {
                        RunningService runningService = devServicesRegistry.getRunningServices(buildItem.getName(),
                                buildItem.getServiceName(), buildItem.getServiceConfig());
                        return runningService == null ? null : runningService.containerId();
                    }, isContainerRuntimeAvailable), () -> {
                        RunningService runningService = devServicesRegistry.getRunningServices(buildItem.getName(),
                                buildItem.getServiceName(), buildItem.getServiceConfig());
                        return runningService == null ? null : runningService.configs();
                    });
        }
    }

    private Supplier<ContainerInfo> toContainerInfo(Supplier<String> containerIdFun, boolean isContainerRuntimeAvailable) {

        return () -> {
            String containerId = containerIdFun.get();
            if (containerId != null) {
                Optional<Container> maybeContainer = fetchContainerInfo(containerId, isContainerRuntimeAvailable);
                if (maybeContainer.isPresent()) {
                    Container container = maybeContainer.get();
                    return new ContainerInfo(container.getId(), container.getNames(), container.getImage(),
                            container.getStatus(), getNetworks(container), container.getLabels(), getExposedPorts(container));
                }
            }
            return null;

        };

    }

    private static Map<String, String[]> getNetworks(Container container) {
        ContainerNetworkSettings networkSettings = container.getNetworkSettings();
        if (networkSettings == null) {
            return null;
        }
        return ContainerUtil.getNetworks(networkSettings.getNetworks());
    }

    private ContainerInfo.ContainerPort[] getExposedPorts(Container container) {
        if (container.getPorts() == null) {
            return new ContainerInfo.ContainerPort[0];
        }

        return Arrays.stream(container.getPorts())
                .map(c -> new ContainerInfo.ContainerPort(c.getIp(), c.getPrivatePort(), c.getPublicPort(), c.getType()))
                .toArray(ContainerInfo.ContainerPort[]::new);
    }

    private synchronized void toggleLogForwarders() {
        if (logForwardEnabled) {
            for (ContainerLogForwarder logForwarder : containerLogForwarders) {
                if (logForwarder.isRunning()) {
                    logForwarder.close();
                }
            }
            logForwardEnabled = false;
        } else {
            for (ContainerLogForwarder logForwarder : containerLogForwarders) {
                logForwarder.start();
            }
            logForwardEnabled = true;
        }
    }

    public static void printDevService(StringBuilder builder, DevServiceDescriptionBuildItem devService, boolean withStatus) {
        builder.append(BOLD).append(devService.getName()).append(NO_BOLD);
        builder.append("\n");

        ContainerInfo containerInfo = devService.getContainerInfo();
        if (containerInfo != null) {
            builder.append(String.format("  %-18s", "Container: "))
                    .append(containerInfo.id(), 0, 12)
                    .append(containerInfo.formatNames())
                    .append("  ")
                    .append(containerInfo.imageName())
                    .append("\n");
            builder.append(String.format("  %-18s", "Network: "))
                    .append(containerInfo.formatNetworks())
                    .append(" - ")
                    .append(containerInfo.formatPorts())
                    .append("\n");

            ContainerRuntime containerRuntime = ContainerRuntimeUtil.detectContainerRuntime(false);
            if (containerRuntime != null) {
                builder.append(String.format("  %-18s", "Exec command: "))
                        .append(String.format(EXEC_FORMAT,
                                containerRuntime.getExecutableName(),
                                containerInfo.getShortId()))
                        .append("\n");
            }
        }

        if (!devService.getConfigs().isEmpty()) {
            builder.append(String.format("  %-18s", "Injected config: "));
            boolean indent = false;
            for (Entry<String, String> devServiceConfigEntry : devService.getConfigs().entrySet()) {
                if (indent) {
                    builder.append(String.format("  %-18s", " "));
                }
                builder.append(
                        String.format("- %s=%s\n",
                                devServiceConfigEntry.getKey(), devServiceConfigEntry.getValue()));
                indent = true;
            }
        }
    }

}
