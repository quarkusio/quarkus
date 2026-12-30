package io.quarkus.deployment.pkg.steps;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jboss.logging.Logger;

import io.quarkus.bootstrap.util.IoUtils;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ModuleExportBuildItem;
import io.quarkus.deployment.builditem.NativeImageFeatureBuildItem;
import io.quarkus.deployment.builditem.NativeMonitoringBuildItem;
import io.quarkus.deployment.builditem.SuppressNonRuntimeConfigChangedWarningBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ExcludeConfigBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageAgentConfigDirectoryBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageAllowIncompleteClasspathAggregateBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageEnableModule;
import io.quarkus.deployment.builditem.nativeimage.NativeImageSecurityProviderBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageSystemPropertyBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeMinimalJavaVersionBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedPackageBuildItem;
import io.quarkus.deployment.builditem.nativeimage.UnsupportedOSBuildItem;
import io.quarkus.deployment.configuration.NativeConfigUtils;
import io.quarkus.deployment.pkg.NativeConfig;
import io.quarkus.deployment.pkg.PackageConfig;
import io.quarkus.deployment.pkg.builditem.ArtifactResultBuildItem;
import io.quarkus.deployment.pkg.builditem.BuildPgoOptimizedNativeRequestBuildItem;
import io.quarkus.deployment.pkg.builditem.BuildPgoOptimizedNativeResultBuildItem;
import io.quarkus.deployment.pkg.builditem.BuildSystemTargetBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.deployment.pkg.builditem.JarTreeShakeBuildItem;
import io.quarkus.deployment.pkg.builditem.NativeImageBuildItem;
import io.quarkus.deployment.pkg.builditem.NativeImageRunnerBuildItem;
import io.quarkus.deployment.pkg.builditem.NativeImageSourceJarBuildItem;
import io.quarkus.deployment.pkg.builditem.NativeImageSourcesBuildItem;
import io.quarkus.deployment.pkg.builditem.OutputTargetBuildItem;
import io.quarkus.deployment.pkg.builditem.ProcessInheritIODisabledBuildItem;
import io.quarkus.deployment.pkg.jar.LegacyThinJarFormat;
import io.quarkus.deployment.steps.LocaleProcessor;
import io.quarkus.deployment.steps.NativeImageFeatureStep;
import io.quarkus.maven.dependency.ResolvedDependency;
import io.quarkus.modular.spi.model.AppModuleModel;
import io.quarkus.runtime.LocalesBuildTimeConfig;
import io.quarkus.runtime.graal.DisableLoggingFeature;
import io.quarkus.runtime.graal.GraalVM.Distribution;
import io.quarkus.runtime.graal.GraalVM.Version;
import io.quarkus.runtime.graal.JVMChecksFeature;
import io.quarkus.runtime.graal.SkipConsoleServiceProvidersFeature;
import io.quarkus.runtime.util.CommandLineQuoting;
import io.quarkus.sbom.CoreSbomContributionConfig;
import io.quarkus.sbom.Purl;
import io.smallrye.common.os.OS;
import io.smallrye.common.process.AbnormalExitException;
import io.smallrye.common.process.ProcessBuilder;
import io.smallrye.common.process.ProcessUtil;

public class NativeImageBuildStep {

    private static final Logger log = Logger.getLogger(NativeImageBuildStep.class);
    public static final String DEBUG_BUILD_PROCESS_PORT = "5005";

    /**
     * Name of the <em>system</em> property to retrieve JAVA_HOME
     */
    private static final String JAVA_HOME_SYS = "java.home";

    /**
     * Name of the <em>environment</em> variable to retrieve JAVA_HOME
     */
    private static final String JAVA_HOME_ENV = "JAVA_HOME";

    private static final String QUARKUS_XMX_PROPERTY = "quarkus.native.native-image-xmx";
    public static final String CONTAINER_BUILD_VOLUME_PATH = "/project";
    private static final String TRUST_STORE_SYSTEM_PROPERTY_MARKER = "-Djavax.net.ssl.trustStore=";
    private static final String MOVED_TRUST_STORE_NAME = "trustStore";
    public static final String APP_SOURCES = "app-sources";
    public static final String ARTIFACT_RESULT_TYPE = "native";

    @BuildStep
    void nativeImageFeatures(BuildProducer<NativeImageFeatureBuildItem> features, NativeConfig nativeConfig) {
        features.produce(new NativeImageFeatureBuildItem(NativeImageFeatureStep.GRAAL_FEATURE));
        features.produce(new NativeImageFeatureBuildItem(DisableLoggingFeature.class));
        features.produce(new NativeImageFeatureBuildItem(JVMChecksFeature.class));
        if (!nativeConfig.autoServiceLoaderRegistration()) {
            features.produce(new NativeImageFeatureBuildItem(SkipConsoleServiceProvidersFeature.class));
        }
    }

    @BuildStep(onlyIf = NativeBuild.class)
    ArtifactResultBuildItem result(NativeImageBuildItem image,
            CurateOutcomeBuildItem curateOutcomeBuildItem,
            JarTreeShakeBuildItem treeShakeResult) {
        NativeImageBuildItem.GraalVMVersion graalVMVersion = image.getGraalVMInfo();
        var manifestConfig = new CoreSbomContributionConfig()
                .setApplicationModel(curateOutcomeBuildItem.getApplicationModel())
                .setMainPurl(Purl.generic(image.getPath().getFileName().toString(),
                        curateOutcomeBuildItem.getApplicationModel().getAppArtifact().getVersion()))
                .setMainDependencies(List.of(curateOutcomeBuildItem.getApplicationModel().getAppArtifact()))
                .setMainPath(image.getPath());
        for (ResolvedDependency dep : curateOutcomeBuildItem.getApplicationModel().getDependencies()) {
            manifestConfig.addComponent(dep, null, treeShakeResult.computePedigree(dep.getKey()));
        }
        return new ArtifactResultBuildItem(image.getPath(), ARTIFACT_RESULT_TYPE,
                graalVMVersion.toMap(), manifestConfig);
    }

    @BuildStep(onlyIf = NativeSourcesBuild.class)
    ArtifactResultBuildItem nativeSourcesResult(NativeConfig nativeConfig,
            LocalesBuildTimeConfig localesBuildTimeConfig,
            BuildSystemTargetBuildItem buildSystemTargetBuildItem,
            NativeImageSourceJarBuildItem nativeImageSourceJarBuildItem,
            OutputTargetBuildItem outputTargetBuildItem,
            PackageConfig packageConfig,
            List<NativeImageSystemPropertyBuildItem> nativeImageProperties,
            List<ExcludeConfigBuildItem> excludeConfigs,
            NativeImageAllowIncompleteClasspathAggregateBuildItem incompleteClassPathAllowed,
            List<NativeImageEnableModule> enableModules,
            List<ModuleExportBuildItem> moduleExportBuildItems,
            List<NativeImageSecurityProviderBuildItem> nativeImageSecurityProviders,
            List<NativeImageFeatureBuildItem> nativeImageFeatures,
            NativeImageRunnerBuildItem nativeImageRunner,
            List<NativeMonitoringBuildItem> nativeMonitoringBuildItems,
            CurateOutcomeBuildItem curateOutcomeBuildItem,
            BuildProducer<NativeImageSourcesBuildItem> nativeImageSources) {

        Path outputDir;
        try {
            outputDir = buildSystemTargetBuildItem.getOutputDirectory().resolve("native-sources");
            IoUtils.createOrEmptyDir(outputDir);
            IoUtils.copy(nativeImageSourceJarBuildItem.getPath().getParent(), outputDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to create native-sources output directory", e);
        }

        Path runnerJar = outputDir.resolve(nativeImageSourceJarBuildItem.getPath().getFileName());

        String nativeImageName = getNativeImageName(outputTargetBuildItem, packageConfig);

        NativeImageInvokerInfo nativeImageArgs = new NativeImageInvokerInfo.Builder()
                .setNativeConfig(nativeConfig)
                .setLocalesBuildTimeConfig(localesBuildTimeConfig)
                .setOutputTargetBuildItem(outputTargetBuildItem)
                .setNativeImageProperties(nativeImageProperties)
                .setExcludeConfigs(excludeConfigs)
                .setModuleExportBuildItems(moduleExportBuildItems)
                .setEnableModules(enableModules)
                .setBrokenClasspath(incompleteClassPathAllowed.isAllow())
                .setNativeImageSecurityProviders(nativeImageSecurityProviders)
                .setOutputDir(outputDir)
                .setRunnerJarName(runnerJar.getFileName().toString())
                // the path to native-image is not known now, it is only known at the time the native-sources will be consumed
                .setNativeImageName(nativeImageName)
                .setGraalVMVersion(GraalVM.Version.CURRENT)
                .setNativeImageFeatures(nativeImageFeatures)
                .setContainerBuild(nativeImageRunner.isContainerBuild())
                .setNativeMonitoringOptions(nativeMonitoringBuildItems)
                .build();
        List<String> command = nativeImageArgs.getArgs();
        String graalVMVersion = GraalVM.Version.CURRENT.getVersionAsString();
        Optional<String> builderImage = nativeImageRunner.isContainerBuild()
                ? Optional.of(nativeConfig.builderImage().getEffectiveImage())
                : Optional.empty();

        try {
            // Use argument-file quoting, not shell quoting: native-image consumes this file with @native-image.args.
            Files.writeString(outputDir.resolve("native-image.args"), command.stream()
                    .map(CommandLineQuoting::quoteForArgumentFile)
                    .collect(Collectors.joining(" ")));
            Files.writeString(outputDir.resolve("graalvm.version"), graalVMVersion);
            if (builderImage.isPresent()) {
                Files.writeString(outputDir.resolve("native-builder.image"), builderImage.get());
            }
        } catch (IOException | RuntimeException e) {
            throw new RuntimeException("Failed to build native image sources", e);
        }

        nativeImageSources.produce(new NativeImageSourcesBuildItem(outputDir, runnerJar.getFileName().toString(),
                nativeImageName, command, graalVMVersion, builderImage));

        log.info("The sources for a subsequent native-image run along with the necessary arguments can be found in "
                + outputDir);

        // drop the original output to avoid confusion
        IoUtils.recursiveDelete(nativeImageSourceJarBuildItem.getPath().getParent());

        return new ArtifactResultBuildItem(nativeImageSourceJarBuildItem.getPath(),
                "native-sources",
                Collections.emptyMap(),
                new CoreSbomContributionConfig()
                        .setApplicationModel(curateOutcomeBuildItem.getApplicationModel())
                        .setMainPath(nativeImageSourceJarBuildItem.getPath()));
    }

    @BuildStep(onlyIf = NativeImageFutureDefault.RunTimeInitializeFileSystemProvider.class)
    RuntimeInitializedPackageBuildItem runtimeInitialized() {
        return new RuntimeInitializedPackageBuildItem("io.smallrye.common.classloader");
    }

    @BuildStep
    public NativeImageBuildItem build(NativeConfig nativeConfig, LocalesBuildTimeConfig localesBuildTimeConfig,
            NativeImageSourceJarBuildItem nativeImageSourceJarBuildItem,
            OutputTargetBuildItem outputTargetBuildItem,
            PackageConfig packageConfig,
            CurateOutcomeBuildItem curateOutcomeBuildItem,
            List<NativeImageSystemPropertyBuildItem> nativeImageProperties,
            List<ExcludeConfigBuildItem> excludeConfigs,
            NativeImageAllowIncompleteClasspathAggregateBuildItem incompleteClassPathAllowed,
            List<NativeImageSecurityProviderBuildItem> nativeImageSecurityProviders,
            List<ModuleExportBuildItem> moduleExportBuildItems,
            List<NativeImageEnableModule> enableModules,
            List<NativeMinimalJavaVersionBuildItem> nativeMinimalJavaVersions,
            List<UnsupportedOSBuildItem> unsupportedOses,
            Optional<ProcessInheritIODisabledBuildItem> processInheritIODisabledBuildItem,
            List<NativeImageFeatureBuildItem> nativeImageFeatures,
            Optional<NativeImageAgentConfigDirectoryBuildItem> nativeImageAgentConfigDirectoryBuildItem,
            List<NativeMonitoringBuildItem> nativeMonitoringItems,
            NativeImageRunnerBuildItem nativeImageRunner) {
        if (nativeConfig.debug().enabled()) {
            copyJarSourcesToLib(outputTargetBuildItem, curateOutcomeBuildItem);
            copySourcesToSourceCache(outputTargetBuildItem);
        }

        Path runnerJar = nativeImageSourceJarBuildItem.getPath();
        log.info("Building native image from " + runnerJar);
        Path outputDir = nativeImageSourceJarBuildItem.getPath().getParent();
        final String runnerJarName = runnerJar.getFileName().toString();

        String pie = "";

        boolean isContainerBuild = nativeImageRunner.isContainerBuild();
        if (!isContainerBuild && OS.LINUX.isCurrent()) {
            if (nativeConfig.pie().isPresent() && nativeConfig.pie().get()) {
                pie = detectPIE();
            } else {
                pie = detectNoPIE();
            }
        }

        String nativeImageName = getNativeImageName(outputTargetBuildItem, packageConfig);
        String resultingExecutableName = getResultingExecutableName(nativeImageName, nativeImageRunner.isContainerBuild());
        Path generatedExecutablePath = outputDir.resolve(resultingExecutableName);
        Path finalExecutablePath = outputTargetBuildItem.getOutputDirectory().resolve(resultingExecutableName);
        if (nativeConfig.reuseExisting()) {
            if (Files.exists(finalExecutablePath)) {
                return new NativeImageBuildItem(finalExecutablePath,
                        NativeImageBuildItem.GraalVMVersion.unknown(),
                        true);
            }
        }

        NativeImageBuildRunner buildRunner = nativeImageRunner.getBuildRunner();

        buildRunner.setup(processInheritIODisabledBuildItem.isPresent());
        final GraalVM.Version graalVMVersion = buildRunner.getGraalVMVersion();
        checkGraalVMVersion(graalVMVersion);

        try {
            NativeImageInvokerInfo commandAndExecutable = new NativeImageInvokerInfo.Builder()
                    .setNativeConfig(nativeConfig)
                    .setLocalesBuildTimeConfig(localesBuildTimeConfig)
                    .setOutputTargetBuildItem(outputTargetBuildItem)
                    .setNativeImageProperties(nativeImageProperties)
                    .setExcludeConfigs(excludeConfigs)
                    .setBrokenClasspath(incompleteClassPathAllowed.isAllow())
                    .setNativeImageSecurityProviders(nativeImageSecurityProviders)
                    .setModuleExportBuildItems(moduleExportBuildItems)
                    .setNativeMonitoringOptions(nativeMonitoringItems)
                    .setEnableModules(enableModules)
                    .setNativeMinimalJavaVersions(nativeMinimalJavaVersions)
                    .setUnsupportedOSes(unsupportedOses)
                    .setOutputDir(outputDir)
                    .setRunnerJarName(runnerJarName)
                    .setNativeImageName(nativeImageName)
                    .setPIE(pie)
                    .setGraalVMVersion(graalVMVersion)
                    .setNativeImageFeatures(nativeImageFeatures)
                    .setContainerBuild(isContainerBuild)
                    .setNativeImageAgentConfigDirectory(nativeImageAgentConfigDirectoryBuildItem)
                    .build();

            List<String> nativeImageArgs = commandAndExecutable.args;

            if (nativeConfig.pgo().enabled()) {
                Path pgoArgsFile = outputTargetBuildItem.getOutputDirectory().resolve("native-image-pgo-args.txt");
                Path pgoOutputDirFile = outputTargetBuildItem.getOutputDirectory().resolve("native-image-pgo-outputdir.txt");
                try {
                    Files.write(pgoArgsFile, commandAndExecutable.getArgs());
                    Files.writeString(pgoOutputDirFile, outputDir.toAbsolutePath().toString());
                } catch (IOException e) {
                    throw new UncheckedIOException("Unable to save PGO args file", e);
                }
            }

            try {
                buildRunner.build(nativeImageArgs,
                        nativeImageName,
                        resultingExecutableName, outputDir,
                        graalVMVersion, nativeConfig.debug().enabled(),
                        processInheritIODisabledBuildItem.isPresent(), nativeConfig.enableReports());
            } catch (Throwable t) {
                throw imageGenerationFailed(t, isContainerBuild);
            }

            if (!nativeConfig.isCreateNativeBundle()) {
                IoUtils.copy(generatedExecutablePath, finalExecutablePath);
                Files.delete(generatedExecutablePath);
                if (nativeConfig.debug().enabled()) {
                    final String symbolsName = String.format("%s.debug", nativeImageName);
                    Path generatedSymbols = outputDir.resolve(symbolsName);
                    if (generatedSymbols.toFile().exists()) {
                        Path finalSymbolsPath = outputTargetBuildItem.getOutputDirectory().resolve(symbolsName);
                        IoUtils.copy(generatedSymbols, finalSymbolsPath);
                        Files.delete(generatedSymbols);
                    }
                }

                // See https://github.com/oracle/graal/issues/4921
                try (DirectoryStream<Path> sharedLibs = Files.newDirectoryStream(outputDir, "*.{so,dll,dylib}")) {
                    sharedLibs.forEach(src -> {
                        Path dst = null;
                        try {
                            dst = Path.of(outputTargetBuildItem.getOutputDirectory().toAbsolutePath().toString(),
                                    src.getFileName().toString());
                            log.debugf("Copying a shared lib from %s to %s.", src, dst);
                            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
                        } catch (IOException e) {
                            log.errorf("Could not copy shared lib from %s to %s. Continuing. Error: %s", src, dst, e);
                        }
                    });
                } catch (IOException e) {
                    log.errorf("Could not list files in directory %s. Continuing. Error: %s", outputDir, e);
                }

                System.setProperty("native.image.path", finalExecutablePath.toAbsolutePath().toString());
            } else {
                String defaultNibFileName = runnerJar.getFileName().toString().replaceFirst(".jar$", ".nib");
                String nibFileName = nativeConfig.bundle().name().isPresent() ? nativeConfig.bundle().name().get()
                        : defaultNibFileName;
                Path nibFileOriginPath = Path.of(runnerJar.getParent().toAbsolutePath().toString(), nibFileName);
                Path nibFileTargetPath = Path.of(outputTargetBuildItem.getOutputDirectory().toAbsolutePath().toString(),
                        nibFileName);
                log.debug("Copying " + nibFileOriginPath + " to " + nibFileTargetPath);
                IoUtils.copy(nibFileOriginPath, nibFileTargetPath);
                Files.delete(nibFileOriginPath);
                log.info("Native image Bundle available at " + nibFileTargetPath.toAbsolutePath());
            }

            return new NativeImageBuildItem(finalExecutablePath,
                    new NativeImageBuildItem.GraalVMVersion(graalVMVersion.getFullVersion(),
                            graalVMVersion.getVersionAsString(),
                            graalVMVersion.javaVersion.feature(),
                            graalVMVersion.getDistribution().name()),
                    false);
        } catch (ImageGenerationFailureException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to build native image", e);
        } finally {
            if (nativeConfig.debug().enabled()) {
                removeJarSourcesFromLib(outputTargetBuildItem);
                IoUtils.recursiveDelete(outputDir.resolve(Paths.get(APP_SOURCES)));
            }
        }
    }

    private String getNativeImageName(OutputTargetBuildItem outputTargetBuildItem, PackageConfig packageConfig) {
        return outputTargetBuildItem.getBaseName() + packageConfig.computedRunnerSuffix();
    }

    private String getResultingExecutableName(String nativeImageName, boolean isContainerBuild) {
        String resultingExecutableName = nativeImageName;
        if (OS.WINDOWS.isCurrent() && !isContainerBuild) {
            //once image is generated it gets added .exe on Windows
            resultingExecutableName = resultingExecutableName + ".exe";
        }
        return resultingExecutableName;
    }

    /**
     * Resolves the runner factory. Happens quite early, *before* the build.
     */
    @BuildStep(onlyIf = NativeBuild.class)
    public NativeImageRunnerBuildItem resolveNativeImageBuildRunner(NativeConfig nativeConfig) {
        boolean isExplicitContainerBuild = nativeConfig.containerBuild()
                .orElse(nativeConfig.containerRuntime().isPresent() || nativeConfig.remoteContainerBuild());
        if (!isExplicitContainerBuild) {
            NativeImageBuildLocalRunner localRunner = getNativeImageBuildLocalRunner(nativeConfig);
            if (localRunner != null) {
                return new NativeImageRunnerBuildItem(localRunner);
            }
            String executableName = getNativeImageExecutableName();
            String errorMessage = "Cannot find the `" + executableName
                    + "` in the GRAALVM_HOME, JAVA_HOME and System PATH.";
            if (!OS.LINUX.isCurrent()) {
                // Delay the error: if we're just building native sources, we may not need the build runner at all.
                return new NativeImageRunnerBuildItem(new NativeImageBuildRunnerError(errorMessage));
            }
            log.warn(errorMessage + " Attempting to fall back to container build.");
        }
        if (nativeConfig.remoteContainerBuild()) {
            return new NativeImageRunnerBuildItem(new NativeImageBuildRemoteContainerRunner(nativeConfig));
        }
        return new NativeImageRunnerBuildItem(new NativeImageBuildLocalContainerRunner(nativeConfig));
    }

    /**
     * Creates a dummy runner for native-sources builds. This allows the creation of native-source jars without requiring
     * podman/docker or a local native-image installation.
     */
    @BuildStep(onlyIf = NativeSourcesBuild.class)
    public NativeImageRunnerBuildItem dummyNativeImageBuildRunner(NativeConfig nativeConfig) {
        boolean explicitContainerBuild = nativeConfig.isExplicitContainerBuild();
        return new NativeImageRunnerBuildItem(new NoopNativeImageBuildRunner(explicitContainerBuild));
    }

    @BuildStep
    public void ignoreBuildPropertyChanges(BuildProducer<SuppressNonRuntimeConfigChangedWarningBuildItem> producer) {
        // Don't produce warnings on static init for properties that are overridden through environment variables
        // if they are clearly only relevant when building.
        for (String propertyKey : new String[] {
                "quarkus.native.container-build",
                "quarkus.native.remote-container-build",
                "quarkus.native.builder-image.image",
                "quarkus.native.builder-image.pull",
                "quarkus.native.container-runtime",
                "quarkus.native.container-runtime-options"
        }) {
            producer.produce(new SuppressNonRuntimeConfigChangedWarningBuildItem(propertyKey));
        }
    }

    @BuildStep
    public BuildPgoOptimizedNativeResultBuildItem buildPgoOptimizedNative(
            BuildPgoOptimizedNativeRequestBuildItem request,
            OutputTargetBuildItem outputTargetBuildItem,
            NativeConfig nativeConfig) {
        Path profilePath = request.getProfilePath();
        Path targetDir = outputTargetBuildItem.getOutputDirectory();
        Path argsFile = targetDir.resolve("native-image-pgo-args.txt");
        Path outputDirFile = targetDir.resolve("native-image-pgo-outputdir.txt");

        if (!Files.exists(argsFile)) {
            throw new RuntimeException("PGO args file not found at " + argsFile
                    + ". Was the instrumented native build run with quarkus.native.pgo.enabled=true?");
        }

        // The native-image process must run in the same directory as the original build,
        // because the saved args reference the runner JAR by filename only.
        Path outputDir;
        try {
            outputDir = Path.of(Files.readString(outputDirFile).trim());
        } catch (IOException e) {
            throw new RuntimeException("PGO output directory file not found at " + outputDirFile
                    + ". Was the instrumented native build run with quarkus.native.pgo.enabled=true?", e);
        }

        try {
            List<String> originalArgs = Files.readAllLines(argsFile);

            // Replace --pgo-instrument with --pgo=<profile>
            List<String> pgoArgs = new ArrayList<>();
            for (String arg : originalArgs) {
                if ("--pgo-instrument".equals(arg)) {
                    pgoArgs.add("--pgo=" + profilePath.toAbsolutePath());
                } else {
                    pgoArgs.add(arg);
                }
            }

            // Find native image name: the arg right before "-jar"
            String nativeImageName = null;
            for (int i = 0; i < pgoArgs.size() - 1; i++) {
                if ("-jar".equals(pgoArgs.get(i + 1))) {
                    nativeImageName = pgoArgs.get(i);
                    break;
                }
            }

            if (nativeImageName == null) {
                throw new RuntimeException("Could not determine native image name from saved args");
            }

            String resultingExecutableName = nativeImageName;
            if (OS.current() == OS.WINDOWS) {
                resultingExecutableName = resultingExecutableName + ".exe";
            }

            // Rename the existing instrumented binary (located in targetDir, where the original build copied it)
            Path existingBinary = targetDir.resolve(resultingExecutableName);
            if (Files.exists(existingBinary)) {
                Path instrumentedBinary = targetDir.resolve(resultingExecutableName + ".instrumented");
                log.infof("Renaming instrumented binary to %s", instrumentedBinary.getFileName());
                Files.move(existingBinary, instrumentedBinary, StandardCopyOption.REPLACE_EXISTING);
            }

            // Find native-image executable and rebuild
            NativeImageBuildLocalRunner localRunner = getNativeImageBuildLocalRunner(nativeConfig);
            if (localRunner == null) {
                throw new RuntimeException("Cannot find native-image executable for PGO rebuild");
            }

            log.info("Rebuilding native image with PGO profile...");
            localRunner.build(pgoArgs, nativeImageName, resultingExecutableName, outputDir,
                    null, nativeConfig.debug().enabled(), false, nativeConfig.enableReports());

            // Copy the optimized binary from outputDir to targetDir (same as the original build flow)
            Path generatedBinary = outputDir.resolve(resultingExecutableName);
            Path finalBinary = targetDir.resolve(resultingExecutableName);
            IoUtils.copy(generatedBinary, finalBinary);
            Files.delete(generatedBinary);
            log.infof("PGO-optimized native image built: %s", finalBinary);

            return new BuildPgoOptimizedNativeResultBuildItem(finalBinary);
        } catch (Exception e) {
            throw new RuntimeException("Failed to build PGO-optimized native image", e);
        }
    }

    private void copyJarSourcesToLib(OutputTargetBuildItem outputTargetBuildItem,
            CurateOutcomeBuildItem curateOutcomeBuildItem) {
        Path targetDirectory = outputTargetBuildItem.getOutputDirectory()
                .resolve(outputTargetBuildItem.getBaseName() + "-native-image-source-jar");
        Path libDir = targetDirectory.resolve(LegacyThinJarFormat.LIB);
        File libDirFile = libDir.toFile();
        if (!libDirFile.exists()) {
            libDirFile.mkdirs();
        }

        for (ResolvedDependency depArtifact : curateOutcomeBuildItem.getApplicationModel().getRuntimeDependencies()) {
            if (depArtifact.isJar()) {
                for (Path resolvedDep : depArtifact.getResolvedPaths()) {
                    if (!Files.isDirectory(resolvedDep)) {
                        // Do we need to handle transformed classes?
                        // Their bytecode might have been modified but is there source for such modification?
                        final Path jarSourceDep = toJarSource(resolvedDep);
                        if (jarSourceDep.toFile().exists()) {
                            final String fileName = depArtifact.getGroupId() + "." + jarSourceDep.getFileName();
                            final Path targetPath = libDir.resolve(fileName);
                            try {
                                Files.copy(jarSourceDep, targetPath, StandardCopyOption.REPLACE_EXISTING);
                            } catch (IOException e) {
                                throw new RuntimeException("Unable to copy from " + jarSourceDep + " to " + targetPath, e);
                            }
                        }
                    }
                }
            }
        }
    }

    private static Path toJarSource(Path path) {
        final Path parent = path.getParent();
        final String fileName = path.getFileName().toString();
        final int extensionIndex = fileName.lastIndexOf('.');
        final String sourcesFileName = String.format("%s-sources.jar", fileName.substring(0, extensionIndex));
        return parent.resolve(sourcesFileName);
    }

    private void removeJarSourcesFromLib(OutputTargetBuildItem outputTargetBuildItem) {
        Path targetDirectory = outputTargetBuildItem.getOutputDirectory()
                .resolve(outputTargetBuildItem.getBaseName() + "-native-image-source-jar");
        Path libDir = targetDirectory.resolve(LegacyThinJarFormat.LIB);

        final File[] jarSources = libDir.toFile()
                .listFiles((file, name) -> name.endsWith("-sources.jar"));
        Stream.of(Objects.requireNonNull(jarSources)).forEach(File::delete);
    }

    private static void copySourcesToSourceCache(OutputTargetBuildItem outputTargetBuildItem) {
        Path targetDirectory = outputTargetBuildItem.getOutputDirectory()
                .resolve(outputTargetBuildItem.getBaseName() + "-native-image-source-jar");

        final Path targetSrc = targetDirectory.resolve(Paths.get(APP_SOURCES));
        final File targetSrcFile = targetSrc.toFile();
        if (!targetSrcFile.exists()) {
            targetSrcFile.mkdirs();
        }

        final Path javaSourcesPath = outputTargetBuildItem.getOutputDirectory().resolve(
                Paths.get("..", "src", "main", "java"));

        if (Files.exists(javaSourcesPath)) {
            try (Stream<Path> paths = Files.walk(javaSourcesPath)) {
                paths.forEach(path -> {
                    Path targetPath = Paths.get(targetSrc.toString(),
                            path.toString().substring(javaSourcesPath.toString().length()));
                    try {
                        Files.copy(path, targetPath, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        throw new UncheckedIOException("Unable to copy from " + path + " to " + targetPath, e);
                    }
                });
            } catch (IOException e) {
                throw new UncheckedIOException("Unable to walk path " + javaSourcesPath, e);
            }
        }
    }

    private RuntimeException imageGenerationFailed(Throwable cause, boolean isContainerBuild) {
        if (cause instanceof AbnormalExitException aee) {
            return new ImageGenerationFailureException(describeFailure(aee.exitCode(), isContainerBuild), cause);
        }
        return new ImageGenerationFailureException("Image generation failed", cause);
    }

    /**
     * Turns a native-image process exit code into a human-readable explanation.
     * <p>
     * The codes are the ones the native-image driver uses ({@code com.oracle.svm.core.util.ExitStatus}), plus the
     * Unix {@code 128 + signal} codes for a builder that was killed by a signal. The exit code is always included,
     * and for failures where the builder already printed the real cause the message points at the native-image
     * output above.
     */
    static String describeFailure(int exitCode, boolean isContainerBuild) {
        String prefix = "Image generation failed with exit code " + exitCode;
        switch (exitCode) {
            case 1: // ExitStatus.BUILDER_ERROR
                return prefix + ": the native-image builder reported an error. "
                        + "See the native-image output above for the cause.";
            case 2: // fallback image created; Quarkus passes --no-fallback and fallback images are gone since GraalVM 25.1,
                    // so this case can be dropped once GraalVM 25.0 is no longer supported
                return prefix + ": native-image produced a fallback image instead of a native executable. "
                        + "See the native-image output above for the reason.";
            case 3: // ExitStatus.OUT_OF_MEMORY (builder Java heap, via -XX:+ExitOnOutOfMemoryError)
                return prefix + ": the native-image builder ran out of Java heap. Increase the maximum heap size for "
                        + "the build by setting the \"" + QUARKUS_XMX_PROPERTY + "\" property.";
            case 20: // ExitStatus.DRIVER_ERROR
                return prefix + " (native-image driver error). See the native-image output above for the cause.";
            case 21: // ExitStatus.DRIVER_TO_BUILDER_ERROR
                return prefix + ": the native-image driver could not communicate with the builder. "
                        + "See the native-image output above.";
            case 30: // ExitStatus.WATCHDOG_EXIT
                return prefix + ": the native-image build watchdog fired because the build appears to be stuck. "
                        + "See the native-image output above.";
            case 125: // ExitStatus.CONTAINER_REUSE, only expected from a bundle build with a container
                return prefix + ": the native-image driver could not reuse its build container. "
                        + "See the native-image output above.";
            case 134: // 128 + 6, SIGABRT
                return prefix + ": the native-image builder aborted (SIGABRT). See the native-image output above.";
            case 137: // ExitStatus.OUT_OF_MEMORY_KILLED (128 + 9, SIGKILL)
                return prefix + ": the native-image build process was killed, which indicates it ran out of memory. "
                        + oomGuidance(isContainerBuild);
            case 139: // 128 + 11, SIGSEGV
                return prefix + ": the native-image builder crashed with a segmentation fault (SIGSEGV). "
                        + "See the native-image output above.";
            case 143: // 128 + 15, SIGTERM
                return prefix + ": the native-image build was terminated (SIGTERM), "
                        + "usually because of a timeout or an external stop.";
            case 172: // ExitStatus.MISSING_METADATA
                return prefix + ": required reachability metadata is missing. "
                        + "See the native-image output above for the missing entries.";
            default:
                return prefix + ". See the native-image output above for details.";
        }
    }

    /**
     * Guidance for an out-of-memory <em>kill</em> (exit code 137). Unlike an in-process Java-heap OOM (exit code 3),
     * the builder here was killed from the outside because system or container memory was exhausted, so the fix is to
     * make more memory available rather than to raise the builder heap - raising it actually makes a kill more likely.
     * The advice is the same for every build; only a container build needs an extra hint about where the memory limit
     * lives, and that hint differs between a Linux host (the container/cgroup limit) and a non-Linux host (the
     * container runtime's Linux VM).
     */
    private static String oomGuidance(boolean isContainerBuild) {
        String containerHint = "";
        if (isContainerBuild) {
            containerHint = OS.LINUX.isCurrent()
                    ? "Raise the container/cgroup memory limit, and check vm.max_map_count and memory overcommit "
                            + "settings (the kernel records the real reason in dmesg / 'journalctl -k'). "
                    : "Give the container runtime more memory (Docker Desktop: Settings > Resources; "
                            + "Podman: 'podman machine set --memory 8192') or raise vm.max_map_count inside its Linux VM. ";
        }
        return containerHint + "Free up memory on the machine, or give it more RAM or swap. "
                + "Raising the \"" + QUARKUS_XMX_PROPERTY + "\" property makes the process more likely to be killed, "
                + "so if it is set high relative to the available memory, lowering it may help instead.";
    }

    private void checkGraalVMVersion(GraalVM.Version version) {
        log.info("Running Quarkus native-image plugin on " + version.getDistribution().name() + " "
                + version.getVersionAsString() + " JDK " + version.javaVersion);
        if (version.isObsolete()) {
            throw new IllegalStateException(
                    "Out of date version of GraalVM or Mandrel detected: " + version.getVersionAsString() + "."
                            + " Quarkus currently supports " + GraalVM.Version.CURRENT.getVersionAsString()
                            + ". Please upgrade to this version.");
        }
        if (!version.isSupported()) {
            log.warn("You are using an older version of GraalVM or Mandrel : " + version.getVersionAsString() + "."
                    + " Quarkus currently supports " + GraalVM.Version.CURRENT.getVersionAsString()
                    + ". Please upgrade to this version.");
        }
    }

    private static NativeImageBuildLocalRunner getNativeImageBuildLocalRunner(NativeConfig nativeConfig) {
        String executableName = getNativeImageExecutableName();
        if (nativeConfig.graalvmHome().isPresent()) {
            File file = Paths.get(nativeConfig.graalvmHome().get(), "bin", executableName).toFile();
            if (file.exists()) {
                return new NativeImageBuildLocalRunner(file.getAbsolutePath());
            }
        }

        File javaHome = nativeConfig.javaHome();
        if (javaHome == null) {
            // try system property first - it will be the JAVA_HOME used by the current JVM
            String home = System.getProperty(JAVA_HOME_SYS);
            if (home == null) {
                // No luck, somewhat an odd JVM not enforcing this property
                // try with the JAVA_HOME environment variable
                home = System.getenv(JAVA_HOME_ENV);
            }

            if (home != null) {
                javaHome = new File(home);
            }
        }

        if (javaHome != null) {
            File file = new File(javaHome, "bin/" + executableName);
            if (file.exists()) {
                return new NativeImageBuildLocalRunner(file.getAbsolutePath());
            }
        }

        return ProcessUtil.pathOfCommand(Path.of(executableName))
                .map(value -> new NativeImageBuildLocalRunner(value.toString()))
                .orElse(null);
    }

    private static String getNativeImageExecutableName() {
        return OS.WINDOWS.isCurrent() ? "native-image.cmd" : "native-image";
    }

    private static String detectNoPIE() {
        String argument = testGCCArgument("-no-pie");

        return argument.isEmpty() ? testGCCArgument("-nopie") : argument;
    }

    private static String detectPIE() {
        return testGCCArgument("-pie");
    }

    private static String testGCCArgument(String argument) {
        try {
            ProcessBuilder<Void> pb = ProcessBuilder.newBuilder("cc", "-v", "-E", argument, "-");
            pb.error().logOnSuccess(log.isTraceEnabled());
            pb.run();
            return argument;
        } catch (Exception ignored) {
            return "";
        }
    }

    static void addModuleExports(List<String> nativeImageArgs, List<ModuleExportBuildItem> exports) {
        if (exports != null) {
            // The builder loads application libraries and generated features on the classpath.
            // Their expected module names are therefore mapped to ALL-UNNAMED, as for fast-jar runners.
            // For the same reason, exports of library modules are skipped: these modules are not named in the
            // builder, so the packages are accessible anyway and native-image warns about the unknown module.
            exports.stream()
                    .filter(export -> isNativeImageBuilderModule(export.exportedModuleName()))
                    .flatMap(export -> export.packageNames().stream()
                            .map(packageName -> "-J--add-exports=" + export.exportedModuleName() + "/" + packageName
                                    + "=ALL-UNNAMED"))
                    .distinct().sorted().forEach(nativeImageArgs::add);
        }
    }

    // only the modules of the JDK and of GraalVM are named modules in the native-image builder
    private static boolean isNativeImageBuilderModule(String moduleName) {
        return AppModuleModel.isJdkModule(moduleName) || moduleName.startsWith("org.graalvm.");
    }

    static class NativeImageInvokerInfo {
        private final List<String> args;

        private NativeImageInvokerInfo(List<String> args) {
            this.args = args;
        }

        List<String> getArgs() {
            return args;
        }

        static class Builder {
            private NativeConfig nativeConfig;
            private LocalesBuildTimeConfig localesBuildTimeConfig;
            private OutputTargetBuildItem outputTargetBuildItem;
            private List<NativeImageSystemPropertyBuildItem> nativeImageProperties;
            private List<ExcludeConfigBuildItem> excludeConfigs;
            private List<NativeImageSecurityProviderBuildItem> nativeImageSecurityProviders;
            private List<ModuleExportBuildItem> moduleExports;
            private List<NativeImageEnableModule> enableModules;
            private List<NativeMinimalJavaVersionBuildItem> nativeMinimalJavaVersions;
            private List<UnsupportedOSBuildItem> unsupportedOSes;
            private List<NativeImageFeatureBuildItem> nativeImageFeatures;
            private List<NativeMonitoringBuildItem> nativeMonitoringItems;
            private Path outputDir;
            private String runnerJarName;
            private String pie = "";
            private GraalVM.Version graalVMVersion = null;
            private String nativeImageName;
            private boolean classpathIsBroken;
            private boolean containerBuild;
            private Optional<NativeImageAgentConfigDirectoryBuildItem> nativeImageAgentConfigDirectory = Optional.empty();

            public Builder setNativeConfig(NativeConfig nativeConfig) {
                this.nativeConfig = nativeConfig;
                return this;
            }

            public Builder setNativeImageAgentConfigDirectory(
                    Optional<NativeImageAgentConfigDirectoryBuildItem> nativeImageAgentConfigDirectory) {
                this.nativeImageAgentConfigDirectory = nativeImageAgentConfigDirectory;
                return this;
            }

            public Builder setLocalesBuildTimeConfig(LocalesBuildTimeConfig localesBuildTimeConfig) {
                this.localesBuildTimeConfig = localesBuildTimeConfig;
                return this;
            }

            public Builder setOutputTargetBuildItem(OutputTargetBuildItem outputTargetBuildItem) {
                this.outputTargetBuildItem = outputTargetBuildItem;
                return this;
            }

            public Builder setNativeImageProperties(List<NativeImageSystemPropertyBuildItem> nativeImageProperties) {
                this.nativeImageProperties = nativeImageProperties;
                return this;
            }

            public Builder setBrokenClasspath(boolean classpathIsBroken) {
                this.classpathIsBroken = classpathIsBroken;
                return this;
            }

            public Builder setContainerBuild(boolean containerBuild) {
                this.containerBuild = containerBuild;
                return this;
            }

            public Builder setExcludeConfigs(List<ExcludeConfigBuildItem> excludeConfigs) {
                this.excludeConfigs = excludeConfigs;
                return this;
            }

            public Builder setNativeImageSecurityProviders(
                    List<NativeImageSecurityProviderBuildItem> nativeImageSecurityProviders) {
                this.nativeImageSecurityProviders = nativeImageSecurityProviders;
                return this;
            }

            public Builder setModuleExportBuildItems(List<ModuleExportBuildItem> moduleExportBuildItems) {
                this.moduleExports = moduleExportBuildItems;
                return this;
            }

            public Builder setEnableModules(List<NativeImageEnableModule> modules) {
                this.enableModules = modules;
                return this;
            }

            public Builder setNativeMinimalJavaVersions(
                    List<NativeMinimalJavaVersionBuildItem> nativeMinimalJavaVersions) {
                this.nativeMinimalJavaVersions = nativeMinimalJavaVersions;
                return this;
            }

            public Builder setUnsupportedOSes(
                    List<UnsupportedOSBuildItem> unsupportedOSes) {
                this.unsupportedOSes = unsupportedOSes;
                return this;
            }

            public Builder setNativeImageFeatures(List<NativeImageFeatureBuildItem> nativeImageFeatures) {
                this.nativeImageFeatures = nativeImageFeatures;
                return this;
            }

            public Builder setOutputDir(Path outputDir) {
                this.outputDir = outputDir;
                return this;
            }

            public Builder setRunnerJarName(String runnerJarName) {
                this.runnerJarName = runnerJarName;
                return this;
            }

            public Builder setPIE(String pie) {
                this.pie = pie;
                return this;
            }

            public Builder setGraalVMVersion(io.quarkus.runtime.graal.GraalVM.Version graalVMVersion) {
                this.graalVMVersion = new GraalVM.Version(graalVMVersion);
                return this;
            }

            public Builder setNativeImageName(String nativeImageName) {
                this.nativeImageName = nativeImageName;
                return this;
            }

            public Builder setNativeMonitoringOptions(List<NativeMonitoringBuildItem> options) {
                this.nativeMonitoringItems = options;
                return this;
            }

            @SuppressWarnings("deprecation")
            public NativeImageInvokerInfo build() {
                List<String> nativeImageArgs = new ArrayList<>();
                boolean enableSslNative = false;
                boolean addAllCharsets = nativeConfig.addAllCharsets();
                boolean enableHttpsUrlHandler = nativeConfig.enableHttpsUrlHandler();
                for (NativeImageSystemPropertyBuildItem prop : nativeImageProperties) {
                    //todo: this should be specific build items
                    if (prop.getKey().equals("quarkus.ssl.native") && prop.getValue() != null) {
                        enableSslNative = Boolean.parseBoolean(prop.getValue());
                    } else if (prop.getKey().equals("quarkus.native.enable-all-charsets") && prop.getValue() != null) {
                        addAllCharsets |= Boolean.parseBoolean(prop.getValue());
                    } else {
                        // todo maybe just -D is better than -J-D in this case
                        if (prop.getValue() == null) {
                            nativeImageArgs.add("-J-D" + prop.getKey());
                        } else {
                            nativeImageArgs.add("-J-D" + prop.getKey() + "=" + prop.getValue());
                        }
                    }
                }
                final String includeLocales = LocaleProcessor.nativeImageIncludeLocales(nativeConfig, localesBuildTimeConfig);
                if (!includeLocales.isEmpty()) {
                    if ("all".equals(includeLocales)) {
                        log.warn(
                                "Your application is setting the 'quarkus.locales' configuration key to include 'all'. " +
                                        "All JDK locales, languages, currencies, etc. will be included, inflating the size of the executable.");
                        addExperimentalVMOption(nativeImageArgs, "-H:+IncludeAllLocales");
                    } else {
                        addExperimentalVMOption(nativeImageArgs, "-H:IncludeLocales=" + includeLocales);
                    }
                }

                nativeImageArgs.add("--enable-native-access=ALL-UNNAMED");//Avoid such warnings, as we're working to resolve them in JVM mode first.
                nativeImageArgs.add("-J-Dfile.encoding=" + nativeConfig.fileEncoding());

                if (enableSslNative) {
                    enableHttpsUrlHandler = true;
                }

                if (nativeImageFeatures == null || nativeImageFeatures.isEmpty()) {
                    throw new IllegalStateException("GraalVM features can't be empty, quarkus core is using some.");
                }
                List<String> featuresList = new ArrayList<>(nativeImageFeatures.size());
                for (NativeImageFeatureBuildItem nativeImageFeature : nativeImageFeatures) {
                    featuresList.add(nativeImageFeature.getQualifiedName());
                }
                if (!nativeConfig.autoServiceLoaderRegistration()) {
                    // required by the feature
                    nativeImageArgs.add("-J--add-exports=org.graalvm.nativeimage.builder/com.oracle.svm.core.jdk=ALL-UNNAMED");
                }
                nativeImageArgs.add("--features=" + String.join(",", featuresList));

                if (nativeConfig.debug().enabled()) {
                    /*
                     * Instruct GraalVM / Mandrel to keep more accurate information about source locations when generating
                     * debug info for debugging and monitoring tools. This parameter may break compatibility with Truffle.
                     * Affected users should explicitly pass {@code -H:-TrackNodeSourcePosition} through
                     * {@code quarkus.native.additional-build-args} or {@code quarkus.native.additional-build-args-append}
                     * to override it.
                     *
                     * See https://github.com/quarkusio/quarkus/issues/30772 for more details.
                     */
                    addExperimentalVMOption(nativeImageArgs, "-H:+TrackNodeSourcePosition");
                    /* See https://github.com/Karm/mandrel-integration-tests/issues/154 for more details. */
                    addExperimentalVMOption(nativeImageArgs, "-H:+DebugCodeInfoUseSourceMappings");
                }

                /**
                 * This makes sure the Kerberos integration module is made available in case any library
                 * refers to it (e.g. the PostgreSQL JDBC requires it, seems plausible that many others will as well):
                 * the module is not available by default on Java 17.
                 * No flag was introduced as this merely exposes the visibility of the module, it doesn't
                 * control its actual inclusion which will depend on the usual analysis.
                 */
                nativeImageArgs.add("-J--add-exports=java.security.jgss/sun.security.krb5=ALL-UNNAMED");
                nativeImageArgs.add("-J--add-exports=java.security.jgss/sun.security.jgss=ALL-UNNAMED");

                //address https://github.com/quarkusio/quarkus-quickstarts/issues/993
                nativeImageArgs.add("-J--add-opens=java.base/java.text=ALL-UNNAMED");
                // kogito-dmn-quickstart is failing if we don't have this
                nativeImageArgs.add("-J--add-opens=java.base/java.io=ALL-UNNAMED");
                // mybatis extension
                nativeImageArgs.add("-J--add-opens=java.base/java.lang.invoke=ALL-UNNAMED");
                // required by camel-quarkus-xstream
                nativeImageArgs.add("-J--add-opens=java.base/java.util=ALL-UNNAMED");

                if (nativeConfig.enableReports()) {
                    addExperimentalVMOption(nativeImageArgs, "-H:PrintAnalysisCallTreeType=CSV");
                }

                // For getting the build output stats as a JSON file
                addExperimentalVMOption(nativeImageArgs,
                        "-H:BuildOutputJSONFile=" + nativeImageName + "-build-output-stats.json");

                // Generate a file with the list of built artifacts
                addExperimentalVMOption(nativeImageArgs, "-H:+GenerateBuildArtifactsFile");

                // Enable the new single callsite inliner on Mandrel 25.0.4+ by default.
                // The feature is not yet available upstream, so do not enable for versions >= 25.1
                if (graalVMVersion.compareTo(io.quarkus.runtime.graal.GraalVM.Version.VERSION_25_1_0) < 0
                        && graalVMVersion.getDistribution() == Distribution.MANDREL) {
                    final List<String> additionalBuildArgs = NativeConfigUtils.getNativeAdditionalBuildArgs(nativeConfig);
                    if (additionalBuildArgs.stream().noneMatch(arg -> arg.contains("AOTSingleCallsiteInline"))) {
                        log.info(
                                "Single callsite inlining has been enabled for this build. It aims to improve runtime performance at the expense of 1-2% binary size increase. To disable this feature use -Dquarkus.native.additional-build-args-append=-H:-AOTSingleCallsiteInline");
                        addExperimentalVMOption(nativeImageArgs, "-H:+AOTSingleCallsiteInline");
                    }
                }

                /*
                 * Any parameters following this call are forced over the user provided parameters in
                 * quarkus.native.additional-build-args or quarkus.native.additional-build-args-append. So if you need
                 * a parameter to be overridable through quarkus.native.additional-build-args or
                 * quarkus.native.additional-build-args-append please make sure to add it before this call.
                 */
                if (nativeConfig.pgo().enabled()) {
                    if (graalVMVersion.getDistribution() != Distribution.ORACLE) {
                        throw new RuntimeException(
                                "Profile-Guided Optimization (PGO) requires Oracle GraalVM. " +
                                        "Detected distribution: " + graalVMVersion.getDistribution() + ". " +
                                        "Please use Oracle GraalVM or disable PGO with quarkus.native.pgo.enabled=false");
                    }
                    nativeImageArgs.add("--pgo-instrument");
                }

                handleAdditionalProperties(nativeImageArgs);

                if (nativeConfig.headless()) {
                    nativeImageArgs.add("-J-Djava.awt.headless=true");
                }

                if (nativeConfig.enableFallbackImages()) {
                    if (graalVMVersion.compareTo(io.quarkus.runtime.graal.GraalVM.Version.VERSION_25_1_0) < 0) {
                        nativeImageArgs.add("--auto-fallback");
                    } else {
                        log.warn("Option deprecated in GraalVM 25.1 and is a no-op,"
                                + " fallback images are not supported in GraalVM 25.1 and later."
                                + " Avoid using it to prevent warnings.");
                    }
                } else {
                    // Option Deprecated in GraalVM 25.1 and is a no-op, avoid using it to prevent warnings
                    if (graalVMVersion.compareTo(io.quarkus.runtime.graal.GraalVM.Version.VERSION_25_1_0) < 0) {
                        //Default: be strict as those fallback images aren't very useful
                        //and tend to cover up real problems.
                        nativeImageArgs.add("--no-fallback");
                    }
                }

                if (!classpathIsBroken) {
                    nativeImageArgs.add("--link-at-build-time");
                }

                if (!nativeConfig.reportErrorsAtRuntime()) {
                    // --report-unsupported-elements-at-runtime is deprecated and enabled by default since GraalVM 24.1
                    addExperimentalVMOption(nativeImageArgs, "-H:-ReportUnsupportedElementsAtRuntime");
                }
                if (nativeConfig.reportExceptionStackTraces()) {
                    addExperimentalVMOption(nativeImageArgs, "-H:+ReportExceptionStackTraces");
                }
                if (nativeConfig.debug().enabled()) {
                    nativeImageArgs.add("-g");
                    addExperimentalVMOption(nativeImageArgs, "-H:DebugInfoSourceSearchPath=" + APP_SOURCES);
                }
                if (nativeConfig.debugBuildProcess()) {
                    String debugBuildProcessHost;
                    if (containerBuild) {
                        debugBuildProcessHost = "0.0.0.0";
                    } else {
                        debugBuildProcessHost = "localhost";
                    }
                    nativeImageArgs
                            .add("-J-Xrunjdwp:transport=dt_socket,address=" + debugBuildProcessHost + ":"
                                    + DEBUG_BUILD_PROCESS_PORT + ",server=y,suspend=y");
                }
                if (nativeConfig.dumpProxies()) {
                    nativeImageArgs.add("-Dsun.misc.ProxyGenerator.saveGeneratedFiles=true");
                }
                if (nativeConfig.nativeImageXmx().isPresent()) {
                    nativeImageArgs.add("-J-Xmx" + nativeConfig.nativeImageXmx().get());
                }
                if (addAllCharsets) {
                    nativeImageArgs.add("-H:+AddAllCharsets");
                } else {
                    nativeImageArgs.add("-H:-AddAllCharsets");
                }
                // Option deprecated in GraalVM 25.1, which enables URL protocol handlers through the reachability
                // metadata registered by NativeImageConfigBuildStep instead: avoid using it to prevent warnings.
                // The enabled protocols must match NativeImageConfigBuildStep#registerUrlProtocolHandlers
                if (graalVMVersion.compareTo(io.quarkus.runtime.graal.GraalVM.Version.VERSION_25_1_0) < 0) {
                    List<String> protocols = new ArrayList<>(2);
                    if (nativeConfig.enableHttpUrlHandler()) {
                        protocols.add("http");
                    }
                    if (enableHttpsUrlHandler) {
                        protocols.add("https");
                    }
                    if (!protocols.isEmpty()) {
                        nativeImageArgs.add("--enable-url-protocols=" + String.join(",", protocols));
                    }
                }
                if (!pie.isEmpty()) {
                    nativeImageArgs.add("-H:NativeLinkerOption=" + pie);
                }
                if (nativeConfig.isCreateNativeBundle()) {
                    StringBuilder nativeBundleArg = new StringBuilder("--bundle-create");
                    if (nativeConfig.bundle().name().isPresent()) {
                        nativeBundleArg
                                .append("=")
                                .append(nativeConfig.bundle().name().get());
                    }
                    if (nativeConfig.bundle().dryRun()) {
                        nativeBundleArg.append(",dry-run");
                    }
                    nativeImageArgs.add(nativeBundleArg.toString());
                }

                if (!nativeConfig.enableIsolates()) {
                    // -H:-SpawnIsolates is a build-time error since GraalVM 25.2, see https://github.com/oracle/graal/commit/2ef43e94b2d
                    if (graalVMVersion.compareTo(io.quarkus.runtime.graal.GraalVM.Version.VERSION_25_2_0) < 0) {
                        addExperimentalVMOption(nativeImageArgs, "-H:-SpawnIsolates");
                    } else {
                        log.warn("Ignoring quarkus.native.enable-isolates=false: " + graalVMVersion.getDistribution() + " "
                                + graalVMVersion.getVersionAsString()
                                + " does not support disabling isolates. GraalVM 25.2 removed -H:-SpawnIsolates.");
                    }
                }
                if (nativeConfig.march().isPresent()) {
                    nativeImageArgs.add("-march=" + nativeConfig.march().get());
                }

                Set<NativeConfig.MonitoringOption> monitoringOptions = new LinkedHashSet<>();
                if (nativeMonitoringItems != null && !nativeMonitoringItems.isEmpty()) {
                    monitoringOptions.addAll(nativeMonitoringItems.stream()
                            .map(NativeMonitoringBuildItem::getOption)
                            .collect(Collectors.toSet()));
                }

                if (nativeConfig.monitoring().isPresent()) {
                    monitoringOptions.addAll(nativeConfig.monitoring().get());
                }

                if (monitoringOptions.remove(NativeConfig.MonitoringOption.NONE)) {
                    // Don't add any monitoring options since 'none' was present.
                    // Only log a warning when additional options were present as well
                    if (!monitoringOptions.isEmpty()) {
                        String otherOpts = monitoringOptions.stream()
                                .map(o -> o.name().toLowerCase(Locale.ROOT))
                                .collect(Collectors.joining(","));
                        log.warn(
                                "Your application is setting monitoring option 'quarkus.native.monitoring' to 'none' AND '"
                                        + otherOpts + "'"
                                        + " Please consider removing options '" + otherOpts + "' as they will be ignored."
                                        + " Monitoring option 'none' disables all monitoring options regardless of other settings.");
                        // Explicitly clear all monitoring options otherwise specified
                        monitoringOptions.clear();
                    }
                } else {
                    // Add heapdump monitoring option if and only if 'none' wasn't included
                    if (!OS.WINDOWS.isCurrent() || containerBuild) {
                        // --enable-monitoring=heapdump is not supported on Windows
                        monitoringOptions.add(NativeConfig.MonitoringOption.HEAPDUMP);
                    }

                    /*
                     * Since GraalVM/Mandrel 24.2, JCMD is available. The Quarkus thread dumper handled
                     * SIGQUIT which interferes with JCMD. To avoid this problem, Quarkus uses the GraalVM
                     * built-in thread dumper instead.
                     */
                    monitoringOptions.add(NativeConfig.MonitoringOption.THREADDUMP);
                }

                if (!monitoringOptions.isEmpty()) {
                    nativeImageArgs.add("--enable-monitoring=" + monitoringOptions.stream()
                            .map(o -> o.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(",")));
                }

                if (nativeConfig.autoServiceLoaderRegistration()) {
                    addExperimentalVMOption(nativeImageArgs, "-H:+UseServiceLoaderFeature");
                } else {
                    addExperimentalVMOption(nativeImageArgs, "-H:-UseServiceLoaderFeature");
                }

                if (nativeConfig.enableDashboardDump()) {
                    addExperimentalVMOption(nativeImageArgs,
                            "-H:DashboardDump=" + outputTargetBuildItem.getBaseName() + "_dashboard.dump");
                    addExperimentalVMOption(nativeImageArgs, "-H:+DashboardAll");
                }

                if (nativeImageSecurityProviders != null && !nativeImageSecurityProviders.isEmpty()) {
                    String additionalSecurityProviders = nativeImageSecurityProviders.stream()
                            .map(p -> p.getSecurityProvider())
                            .collect(Collectors.joining(","));
                    addExperimentalVMOption(nativeImageArgs, "-H:AdditionalSecurityProviders=" + additionalSecurityProviders);
                }

                addModuleExports(nativeImageArgs, moduleExports);
                if (enableModules != null && enableModules.size() > 0) {
                    String modules = enableModules.stream().map(NativeImageEnableModule::getModuleName).distinct().sorted()
                            .collect(Collectors.joining(","));
                    nativeImageArgs.add("--add-modules=" + modules);
                }

                if (nativeMinimalJavaVersions != null && !nativeMinimalJavaVersions.isEmpty()) {
                    nativeMinimalJavaVersions.stream()
                            .filter(a -> !graalVMVersion.jdkVersionGreaterOrEqualTo(a))
                            .forEach(a -> log.warnf("Expected: Java %s, Actual: Java %s. %s",
                                    a.minVersion, graalVMVersion.javaVersion, a.warning));
                }

                if (unsupportedOSes != null && !unsupportedOSes.isEmpty()) {
                    final String errs = unsupportedOSes.stream()
                            .filter(o -> o.triggerError(containerBuild))
                            .map(UnsupportedOSBuildItem::error)
                            .collect(Collectors.joining(", "));
                    if (!errs.isEmpty()) {
                        throw new UnsupportedOperationException(errs);
                    }
                }

                nativeImageAgentConfigDirectory
                        .ifPresent(dir -> nativeImageArgs.add("-H:ConfigurationFileDirectories=" + dir.getDirectory()));

                for (ExcludeConfigBuildItem excludeConfig : excludeConfigs) {
                    nativeImageArgs.add("--exclude-config");
                    nativeImageArgs.add(excludeConfig.getJarFile());
                    nativeImageArgs.add(excludeConfig.getResourceName());
                }

                nativeImageArgs.add("-o");
                nativeImageArgs.add(nativeImageName);

                //Make sure to have the -jar as last one, as it otherwise breaks "--exclude-config"
                nativeImageArgs.add("-jar");
                nativeImageArgs.add(runnerJarName);

                return new NativeImageInvokerInfo(nativeImageArgs);
            }

            private void handleAdditionalProperties(List<String> command) {
                final List<String> additionalBuildArgs = NativeConfigUtils.getNativeAdditionalBuildArgs(nativeConfig);
                for (String buildArg : additionalBuildArgs) {
                    String trimmedBuildArg = buildArg.trim();
                    if (trimmedBuildArg.contains(TRUST_STORE_SYSTEM_PROPERTY_MARKER) && containerBuild) {
                        /*
                         * When the native binary is being built with a docker container, because a volume is created,
                         * we need to copy the trustStore file into the output directory (which is the root of volume)
                         * and change the value of 'javax.net.ssl.trustStore' property to point to this value
                         *
                         * TODO: we might want to introduce a dedicated property in order to overcome this ugliness
                         */
                        int index = trimmedBuildArg.indexOf(TRUST_STORE_SYSTEM_PROPERTY_MARKER);
                        if (trimmedBuildArg.length() > index + 2) {
                            String configuredTrustStorePath = trimmedBuildArg
                                    .substring(index + TRUST_STORE_SYSTEM_PROPERTY_MARKER.length());
                            try {
                                IoUtils.copy(Paths.get(configuredTrustStorePath),
                                        outputDir.resolve(MOVED_TRUST_STORE_NAME));
                                command.add(trimmedBuildArg.substring(0, index) + TRUST_STORE_SYSTEM_PROPERTY_MARKER
                                        + CONTAINER_BUILD_VOLUME_PATH + "/" + MOVED_TRUST_STORE_NAME);
                            } catch (IOException e) {
                                throw new UncheckedIOException("Unable to copy trustStore file '" + configuredTrustStorePath
                                        + "' to volume root directory '" + outputDir.toAbsolutePath() + "'", e);
                            }
                        }
                    } else {
                        command.add(trimmedBuildArg);
                    }
                }
            }

            private void addExperimentalVMOption(List<String> nativeImageArgs, String option) {
                nativeImageArgs.add("-H:+UnlockExperimentalVMOptions");
                nativeImageArgs.add(option);
                nativeImageArgs.add("-H:-UnlockExperimentalVMOptions");
            }
        }
    }

    private static class ImageGenerationFailureException extends RuntimeException {

        private ImageGenerationFailureException(final String message, final Throwable cause) {
            super(message, cause);
        }
    }
}
