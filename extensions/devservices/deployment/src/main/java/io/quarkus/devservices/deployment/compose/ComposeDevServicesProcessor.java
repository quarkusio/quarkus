package io.quarkus.devservices.deployment.compose;

import static io.quarkus.devservices.common.Labels.DOCKER_COMPOSE_PROJECT;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.SystemUtils;
import org.jboss.logging.Logger;

import io.quarkus.deployment.Feature;
import io.quarkus.deployment.IsDevServicesSupportedByLaunchMode;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.ApplicationInfoBuildItem;
import io.quarkus.deployment.builditem.ContainerRuntimeStatusBuildItem;
import io.quarkus.deployment.builditem.DevServicesComposeProjectBuildItem;
import io.quarkus.deployment.builditem.DevServicesRegistryBuildItem;
import io.quarkus.deployment.builditem.DevServicesResultBuildItem;
import io.quarkus.deployment.builditem.DockerStatusBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.HotDeploymentWatchedFileBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.console.ConsoleInstalledBuildItem;
import io.quarkus.deployment.console.StartupLogCompressor;
import io.quarkus.deployment.dev.devservices.ComposeBuildTimeConfig;
import io.quarkus.deployment.dev.devservices.ComposeDevServicesBuildTimeConfig;
import io.quarkus.deployment.dev.devservices.DevServicesConfig;
import io.quarkus.deployment.dev.devservices.RunningContainer;
import io.quarkus.deployment.logging.LoggingSetupBuildItem;
import io.quarkus.deployment.util.ContainerRuntimeUtil;
import io.quarkus.devservices.common.ContainerUtil;
import io.quarkus.devservices.crossclassloader.runtime.RunningService;
import io.quarkus.runtime.LaunchMode;
import io.smallrye.mutiny.unchecked.Unchecked;

/**
 * Processor that starts the Compose dev services.
 */
@BuildSteps(onlyIf = { IsDevServicesSupportedByLaunchMode.class, DevServicesConfig.Enabled.class })
public class ComposeDevServicesProcessor {

    private static final Logger log = Logger.getLogger(ComposeDevServicesProcessor.class);

    static final String PROJECT_PREFIX = "quarkus-devservices";
    // If you change this, please adapt similar field in io.quarkus.gradle.GradleUtils
    static final Pattern COMPOSE_FILE = Pattern.compile("(^docker-compose|^compose)(-dev(-)?service).*.(yml|yaml)");

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(Feature.COMPOSE);
    }

    @BuildStep
    public void watchComposeFiles(ComposeBuildTimeConfig composeBuildTimeConfig,
            BuildProducer<HotDeploymentWatchedFileBuildItem> producer) {
        if (composeBuildTimeConfig.devservices().enabled()) {
            composeBuildTimeConfig.devservices().files().ifPresentOrElse(files -> {
                for (File file : filesFromConfigList(files)) {
                    producer.produce(new HotDeploymentWatchedFileBuildItem(file.getAbsolutePath()));
                }
            }, () -> producer.produce(HotDeploymentWatchedFileBuildItem.builder()
                    .setLocationPredicate(COMPOSE_FILE.asMatchPredicate())
                    .build()));
        }
    }

    @BuildStep
    public DevServicesComposeProjectBuildItem config(
            Executor buildExecutor,
            ComposeBuildTimeConfig composeBuildTimeConfig,
            ApplicationInfoBuildItem appInfo,
            LaunchModeBuildItem launchMode,
            Optional<ConsoleInstalledBuildItem> consoleInstalledBuildItem,
            LoggingSetupBuildItem loggingSetupBuildItem,
            DockerStatusBuildItem dockerStatusBuildItem,
            DevServicesRegistryBuildItem devServicesRegistry) throws IOException {

        ComposeDevServiceCfg configuration = new ComposeDevServiceCfg(composeBuildTimeConfig.devservices());

        RunningService existingService = devServicesRegistry.getRunningServices(Feature.COMPOSE.getName(), null, configuration);
        if (existingService != null) {
            String projectName = existingService.configs().get(DOCKER_COMPOSE_PROJECT);
            return rediscoverComposeProject(buildExecutor, configuration, projectName);
        }

        // Only close this CuratedApplication's compose services (dev mode config change).
        // Other CuratedApplications' compose projects are left alone to avoid destroying
        // shared Docker networks that other dev services depend on.
        devServicesRegistry.closeOwnRunningServices(Feature.COMPOSE.getName(), null);

        StartupLogCompressor compressor = new StartupLogCompressor(
                (launchMode.isTest() ? "(test) " : "") + "Compose Dev Services Starting:",
                consoleInstalledBuildItem, loggingSetupBuildItem, s -> s.getName().startsWith("ducttape")
                        || s.getName().equals("Process stdout") || s.getName().startsWith("build-"));
        ComposeProjectResult result;
        try {
            result = startCompose(buildExecutor, configuration, appInfo.getName(),
                    dockerStatusBuildItem, launchMode, composeBuildTimeConfig.devservices().startupTimeout());
            if (result == null) {
                compressor.closeAndDumpCaptured();
            } else {
                compressor.close();
            }
        } catch (RuntimeException e) {
            compressor.closeAndDumpCaptured();
            throw e;
        } catch (Throwable t) {
            compressor.closeAndDumpCaptured();
            throw new RuntimeException(t);
        }

        if (result == null) {
            return new DevServicesComposeProjectBuildItem();
        }

        RunningService service = new RunningService(
                Feature.COMPOSE.getName(), "Compose project: " + result.projectName,
                result.configs, null,
                result.isOwner ? result.compose::stop : () -> {
                }, false);
        devServicesRegistry.addRunningService(Feature.COMPOSE.getName(), null, configuration, service);
        if (result.isOwner && configuration.stopServices && launchMode.getLaunchMode() == LaunchMode.TEST) {
            // the running services are closed when the curated application is, which does not happen at the end of
            // a test run: run compose down when the JVM exits, so that the services are stopped and the volumes
            // handled according to the configuration, whether or not Ryuk is in use
            Runtime.getRuntime().addShutdownHook(new Thread(result.compose::stop, "compose-devservices-down"));
        }

        return toComposeBuildItem(result.compose);
    }

    @BuildStep
    public DevServicesResultBuildItem toDevServicesResult(DevServicesComposeProjectBuildItem composeBuildItem) {
        if (composeBuildItem.getProject() != null) {
            return DevServicesResultBuildItem.discovered()
                    .feature(Feature.COMPOSE)
                    .description(String.format("Project: %s, Services: %s", composeBuildItem.getProject(),
                            String.join(", ", composeBuildItem.getComposeServices().keySet())))
                    .config(composeBuildItem.getConfig())
                    .build();
        }
        return null;
    }

    private DevServicesComposeProjectBuildItem rediscoverComposeProject(Executor buildExecutor,
            ComposeDevServiceCfg cfg, String projectName) {
        ComposeFiles composeFiles = new ComposeFiles(cfg.files);
        ComposeProject compose = buildComposeProject(composeFiles, projectName, cfg, Optional.empty());
        compose.discoverServiceInstances(false);
        if (!compose.getServices().isEmpty()) {
            if (!cfg.files.isEmpty()) {
                compose.waitUntilServicesReady(buildExecutor);
            }
            log.infof("Reusing existing Compose services for project %s", projectName);
            return toComposeBuildItem(compose);
        }
        return new DevServicesComposeProjectBuildItem();
    }

    private ComposeProjectResult startCompose(Executor buildExecutor, ComposeDevServiceCfg cfg,
            String appName,
            ContainerRuntimeStatusBuildItem dockerStatusBuildItem,
            LaunchModeBuildItem launchMode,
            Optional<Duration> timeout) {
        if (!cfg.devServicesEnabled) {
            // explicitly disabled
            log.debug("Not starting Compose dev services, as it has been disabled in the config.");
            return null;
        }

        if (cfg.files.isEmpty() && cfg.project == null) {
            log.debug("Not starting Compose dev services, no compose files found or project name provided.");
            return null;
        }

        if (!dockerStatusBuildItem.isContainerRuntimeAvailable()) {
            log.warn("Docker isn't working, not starting Compose dev services.");
            return null;
        }

        ComposeFiles composeFiles = new ComposeFiles(cfg.files);
        String projectName = computeProjectName(cfg, composeFiles, appName, launchMode.getLaunchMode());

        if (composeFiles.getServiceDefinitions().isEmpty()) {
            log.info("No service definitions specified");
            return null;
        }

        ComposeProject compose = buildComposeProject(composeFiles, projectName, cfg, timeout);

        // if compose is configured to not start services, only try discovering existing services
        if (!cfg.startServices) {
            log.infof("Discovering existing Compose services for project %s", compose.getProject());
            // discover existing services
            compose.discoverServiceInstances(true);
            if (!compose.getServices().isEmpty()) {
                return new ComposeProjectResult(compose, projectName, false);
            } else {
                return null;
            }
        }
        // try discovering existing services, without checking for required services
        compose.discoverServiceInstances(false);
        if (!compose.getServices().isEmpty()) {
            // if services are discovered, and compose files are defined, wait and check for them to be ready
            if (!cfg.files.isEmpty()) {
                compose.waitUntilServicesReady(buildExecutor);
            }
            log.infof("Discovered existing Compose services for project %s", compose.getProject());
            return new ComposeProjectResult(compose, projectName, false);
        }
        // failed discovering existing services, no compose files found
        if (cfg.files.isEmpty()) {
            log.debug("Could not find any compose files, not starting Compose dev services");
            return null;
        }

        // Start compose
        try {
            compose.start();
        } catch (Exception e) {
            log.warnf("Could not start successfully Compose dev services for project %s, reason: %s",
                    compose.getProject(), e.getMessage());
            if (cfg.stopServices) {
                try {
                    compose.stop();
                } catch (Exception e1) {
                    log.error("Failed to stop Compose dev services", e1);
                }
            }
            throw e;
        }
        // Wait for services to be ready
        compose.waitUntilServicesReady(buildExecutor);
        return new ComposeProjectResult(compose, projectName, true);
    }

    private static String computeProjectName(ComposeDevServiceCfg cfg, ComposeFiles composeFiles,
            String appName, LaunchMode launchMode) {
        String projectName = (PROJECT_PREFIX + "-" + appName).toLowerCase(Locale.ROOT);
        if (launchMode != LaunchMode.DEVELOPMENT && !cfg.reuseProjectForTests) {
            if (composeFiles.getProjectName() != null) {
                projectName = composeFiles.getProjectName();
            }
            projectName = projectName + "-" + RandomStringUtils.insecure().nextAlphabetic(6).toLowerCase(Locale.ROOT);
        } else {
            if (cfg.project != null) {
                projectName = cfg.project;
            } else if (composeFiles.getProjectName() != null) {
                projectName = composeFiles.getProjectName();
            }
        }
        return projectName;
    }

    private ComposeProject buildComposeProject(ComposeFiles composeFiles, String projectName,
            ComposeDevServiceCfg cfg, Optional<Duration> timeout) {
        ComposeProject.Builder builder = new ComposeProject.Builder(composeFiles, getComposeExecutable())
                .withProject(projectName)
                .withEnv(cfg.envVariables)
                .withStopContainers(cfg.stopServices)
                .withRyukEnabled(cfg.ryukEnabled)
                .withProfiles(cfg.profiles)
                .withOptions(cfg.options)
                .withRemoveImages(cfg.removeImages)
                .withRemoveVolumes(cfg.removeVolumes)
                .withFollowContainerLogs(cfg.followContainerLogs)
                .withScalingPreferences(cfg.scalingPreferences)
                .withStopTimeout(cfg.stopTimeout)
                .withBuild(cfg.build);

        timeout.ifPresent(builder::withStartupTimeout);
        return builder.build();
    }

    private static DevServicesComposeProjectBuildItem toComposeBuildItem(ComposeProject compose) {
        Map<String, String> configs = new HashMap<>();
        configs.putAll(compose.getEnvVarConfig());
        configs.putAll(compose.getExposedPortConfig());
        configs.put(DOCKER_COMPOSE_PROJECT, compose.getProject());

        Map<String, List<RunningContainer>> composeServices = compose.getServices().stream()
                .collect(Collectors.groupingBy(ComposeServiceWaitStrategyTarget::getServiceName,
                        Collectors.mapping(s -> ContainerUtil.toRunningContainer(s.getContainerInfo()),
                                Collectors.toList())));

        return new DevServicesComposeProjectBuildItem(compose.getProject(), compose.getDefaultNetworkId(),
                composeServices, configs);
    }

    private static class ComposeProjectResult {
        final ComposeProject compose;
        final String projectName;
        final boolean isOwner;
        final Map<String, String> configs;

        ComposeProjectResult(ComposeProject compose, String projectName, boolean isOwner) {
            this.compose = compose;
            this.projectName = projectName;
            this.isOwner = isOwner;
            Map<String, String> configs = new HashMap<>();
            configs.putAll(compose.getEnvVarConfig());
            configs.putAll(compose.getExposedPortConfig());
            configs.put(DOCKER_COMPOSE_PROJECT, compose.getProject());
            this.configs = configs;
        }
    }

    private String getComposeExecutable() {
        return ContainerRuntimeUtil.detectContainerRuntime().getExecutableName()
                + (SystemUtils.IS_OS_WINDOWS ? ".exe" : "");
    }

    static boolean isComposeFile(Path p) {
        return COMPOSE_FILE.matcher(p.getFileName().toString()).matches();
    }

    static Path getProjectRoot() {
        String gradlePath = System.getProperty("gradle.project.path");
        if (gradlePath != null) {
            return Path.of(gradlePath);
        } else {
            return Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        }
    }

    static List<File> filesFromConfigList(List<String> l) {
        return l.stream()
                .map(f -> getProjectRoot().resolve(f).toAbsolutePath().normalize())
                .map(Path::toFile)
                .collect(Collectors.toList());
    }

    static List<File> collectComposeFilesFromProjectRoot() throws RuntimeException {
        try (Stream<Path> list = Files.list(getProjectRoot().toAbsolutePath().normalize())) {
            return list
                    .filter(ComposeDevServicesProcessor::isComposeFile)
                    .map(Path::toFile)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static class ComposeDevServiceCfg {
        private final boolean devServicesEnabled;
        private final String project;
        private final boolean startServices;
        private final boolean stopServices;
        private final Duration stopTimeout;
        private final boolean ryukEnabled;
        private final List<File> files;
        private final List<String> profiles;
        private final List<String> options;
        private final String removeImages;
        private final Boolean build;
        private final boolean removeVolumes;
        private final boolean followContainerLogs;
        private final Map<String, String> envVariables;
        private final Map<String, Integer> scalingPreferences;
        private final boolean reuseProjectForTests;
        private final String filesSha;

        public ComposeDevServiceCfg(ComposeDevServicesBuildTimeConfig cfg) {
            this.devServicesEnabled = cfg.enabled();
            this.files = cfg.files()
                    .map(ComposeDevServicesProcessor::filesFromConfigList)
                    .orElseGet(ComposeDevServicesProcessor::collectComposeFilesFromProjectRoot);
            MessageDigest md;
            try {
                md = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new RuntimeException(e);
            }
            Base64.Encoder encoder = Base64.getEncoder();
            this.filesSha = this.files.stream().sorted()
                    .map(Unchecked.function(f -> Files.readAllBytes(f.toPath())))
                    .map(md::digest)
                    .map(encoder::encodeToString)
                    .collect(Collectors.joining());
            this.project = cfg.projectName().orElse(null);
            this.startServices = cfg.startServices();
            this.stopServices = cfg.stopServices();
            this.stopTimeout = cfg.stopTimeout();
            this.ryukEnabled = cfg.ryukEnabled();
            this.profiles = cfg.profiles().orElse(Collections.emptyList());
            this.options = cfg.options().orElse(Collections.emptyList());
            this.removeImages = cfg.removeImages().map(Enum::name).map(s -> s.toLowerCase(Locale.ROOT)).orElse(null);
            this.removeVolumes = cfg.removeVolumes();
            this.envVariables = cfg.envVariables();
            this.scalingPreferences = cfg.scale();
            this.followContainerLogs = cfg.followContainerLogs();
            this.reuseProjectForTests = cfg.reuseProjectForTests();
            this.build = cfg.build().orElse(null);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o)
                return true;
            if (o == null || getClass() != o.getClass())
                return false;
            ComposeDevServiceCfg that = (ComposeDevServiceCfg) o;
            return devServicesEnabled == that.devServicesEnabled
                    && Objects.equals(project, that.project)
                    && Objects.equals(startServices, that.startServices)
                    && Objects.equals(stopServices, that.stopServices)
                    && Objects.equals(ryukEnabled, that.ryukEnabled)
                    && Objects.equals(files, that.files)
                    && Objects.equals(filesSha, that.filesSha)
                    && Objects.equals(profiles, that.profiles)
                    && Objects.equals(options, that.options)
                    && Objects.equals(removeImages, that.removeImages)
                    && Objects.equals(removeVolumes, that.removeVolumes)
                    && Objects.equals(followContainerLogs, that.followContainerLogs)
                    && Objects.equals(build, that.build)
                    && Objects.equals(envVariables, that.envVariables)
                    && Objects.equals(scalingPreferences, that.scalingPreferences)
                    && Objects.equals(reuseProjectForTests, that.reuseProjectForTests);
        }

        @Override
        public int hashCode() {
            return Objects.hash(devServicesEnabled, project, startServices, stopServices, ryukEnabled, files, filesSha,
                    profiles, options, removeImages, removeVolumes,
                    followContainerLogs, build, envVariables, scalingPreferences, reuseProjectForTests);
        }
    }
}
