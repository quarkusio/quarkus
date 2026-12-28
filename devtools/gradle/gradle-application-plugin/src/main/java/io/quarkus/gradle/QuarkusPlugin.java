package io.quarkus.gradle;

import static io.quarkus.gradle.GradleUtils.composeDevFiles;
import static io.quarkus.gradle.extension.QuarkusPluginExtension.combinedOutputSourceDirs;
import static io.quarkus.gradle.tasks.QuarkusGradleUtils.getSourceSet;
import static io.quarkus.gradle.tooling.dependency.DependencyDataCollector.declaredDependencyCollectorEnabled;

import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.UnknownTaskException;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.artifacts.ProjectDependency;
import org.gradle.api.file.FileCollection;
import org.gradle.api.java.archives.Attributes;
import org.gradle.api.plugins.BasePlugin;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.ClasspathNormalizer;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.tooling.provider.model.ToolingModelBuilderRegistry;

import io.quarkus.deployment.dev.AnnotationProcessorConfig;
import io.quarkus.gradle.actions.BeforeTestAction;
import io.quarkus.gradle.dependency.ApplicationDeploymentClasspathBuilder;
import io.quarkus.gradle.extension.QuarkusPluginExtension;
import io.quarkus.gradle.extension.SourceSetExtension;
import io.quarkus.gradle.tasks.BuildAotEnhancedImage;
import io.quarkus.gradle.tasks.Deploy;
import io.quarkus.gradle.tasks.ImageBuild;
import io.quarkus.gradle.tasks.ImageCheckRequirementsTask;
import io.quarkus.gradle.tasks.ImagePush;
import io.quarkus.gradle.tasks.QuarkusAddExtension;
import io.quarkus.gradle.tasks.QuarkusApplicationModelTask;
import io.quarkus.gradle.tasks.QuarkusBuild;
import io.quarkus.gradle.tasks.QuarkusBuildCacheableAppParts;
import io.quarkus.gradle.tasks.QuarkusBuildDependencies;
import io.quarkus.gradle.tasks.QuarkusBuildTask;
import io.quarkus.gradle.tasks.QuarkusDev;
import io.quarkus.gradle.tasks.QuarkusGenerateCode;
import io.quarkus.gradle.tasks.QuarkusGoOffline;
import io.quarkus.gradle.tasks.QuarkusInfo;
import io.quarkus.gradle.tasks.QuarkusListCategories;
import io.quarkus.gradle.tasks.QuarkusListExtensions;
import io.quarkus.gradle.tasks.QuarkusListPlatforms;
import io.quarkus.gradle.tasks.QuarkusPluginExtensionView;
import io.quarkus.gradle.tasks.QuarkusRemoteDev;
import io.quarkus.gradle.tasks.QuarkusRemoveExtension;
import io.quarkus.gradle.tasks.QuarkusRun;
import io.quarkus.gradle.tasks.QuarkusShowEffectiveConfig;
import io.quarkus.gradle.tasks.QuarkusTest;
import io.quarkus.gradle.tasks.QuarkusUpdate;
import io.quarkus.gradle.tasks.services.ForcedPropertieBuildService;
import io.quarkus.gradle.tooling.DefaultProjectDescriptor;
import io.quarkus.gradle.tooling.GradleApplicationModelBuilder;
import io.quarkus.gradle.tooling.GradleVersionSupport;
import io.quarkus.gradle.tooling.ProjectDescriptorBuilder;
import io.quarkus.gradle.tooling.ToolingUtils;
import io.quarkus.gradle.tooling.dependency.DependencyDataCollector;
import io.quarkus.gradle.tooling.dependency.DependencyUtils;
import io.quarkus.gradle.tooling.dependency.ExtensionDependency;
import io.quarkus.gradle.tooling.dependency.ProjectExtensionDependency;
import io.quarkus.gradle.util.CustomFileSystemOperations;
import io.quarkus.runtime.LaunchMode;

public class QuarkusPlugin implements Plugin<Project> {

    public static final String ID = "io.quarkus";
    public static final String DEFAULT_OUTPUT_DIRECTORY = "quarkus-app";

    public static final String EXTENSION_NAME = "quarkus";
    public static final String LIST_EXTENSIONS_TASK_NAME = "listExtensions";
    public static final String LIST_CATEGORIES_TASK_NAME = "listCategories";
    public static final String LIST_PLATFORMS_TASK_NAME = "listPlatforms";
    public static final String ADD_EXTENSION_TASK_NAME = "addExtension";
    public static final String REMOVE_EXTENSION_TASK_NAME = "removeExtension";
    public static final String QUARKUS_GENERATE_CODE_TASK_NAME = "quarkusGenerateCode";
    public static final String QUARKUS_GENERATE_CODE_DEV_TASK_NAME = "quarkusGenerateCodeDev";
    public static final String QUARKUS_GENERATE_CODE_TESTS_TASK_NAME = "quarkusGenerateCodeTests";
    public static final String QUARKUS_BUILD_DEP_TASK_NAME = "quarkusDependenciesBuild";
    public static final String QUARKUS_BUILD_APP_PARTS_TASK_NAME = "quarkusAppPartsBuild";
    public static final String QUARKUS_SHOW_EFFECTIVE_CONFIG_TASK_NAME = "quarkusShowEffectiveConfig";
    public static final String QUARKUS_BUILD_TASK_NAME = "quarkusBuild";
    public static final String QUARKUS_DEV_TASK_NAME = "quarkusDev";
    public static final String QUARKUS_RUN_TASK_NAME = "quarkusRun";
    public static final String QUARKUS_REMOTE_DEV_TASK_NAME = "quarkusRemoteDev";
    public static final String QUARKUS_TEST_TASK_NAME = "quarkusTest";
    public static final String QUARKUS_GO_OFFLINE_TASK_NAME = "quarkusGoOffline";
    public static final String QUARKUS_INFO_TASK_NAME = "quarkusInfo";
    public static final String QUARKUS_UPDATE_TASK_NAME = "quarkusUpdate";
    public static final String IMAGE_BUILD_TASK_NAME = "imageBuild";
    public static final String IMAGE_PUSH_TASK_NAME = "imagePush";
    public static final String DEPLOY_TASK_NAME = "deploy";
    public static final String BUILD_AOT_ENHANCED_IMAGE_TASK_NAME = "buildAotEnhancedImage";

    public static final String TEST_NATIVE_TASK_NAME = "testNative";

    // this name has to be the same as the directory in which the tests reside
    public static final String NATIVE_TEST_SOURCE_SET_NAME = "native-test";

    public static final String NATIVE_TEST_IMPLEMENTATION_CONFIGURATION_NAME = "nativeTestImplementation";
    public static final String NATIVE_TEST_RUNTIME_ONLY_CONFIGURATION_NAME = "nativeTestRuntimeOnly";

    public static final String INTEGRATION_TEST_TASK_NAME = "quarkusIntTest";
    public static final String INTEGRATION_TEST_SOURCE_SET_NAME = "integrationTest";
    public static final String INTEGRATION_TEST_IMPLEMENTATION_CONFIGURATION_NAME = "integrationTestImplementation";
    public static final String INTEGRATION_TEST_RUNTIME_ONLY_CONFIGURATION_NAME = "integrationTestRuntimeOnly";
    public static final String IMAGE_CHECK_REQUIREMENTS_NAME = "quarkusImageExtensionChecks";

    private final ToolingModelBuilderRegistry registry;

    @SuppressWarnings("CdiInjectionPointsInspection")
    @Inject
    public QuarkusPlugin(ToolingModelBuilderRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void apply(Project project) {
        GradleVersionSupport.requireMinimumGradleVersion();

        // Apply the `java` plugin
        project.getPluginManager().apply(JavaPlugin.class);

        registerModel();

        // register extension
        final QuarkusPluginExtension quarkusExt = project.getExtensions().create(EXTENSION_NAME, QuarkusPluginExtension.class,
                project);

        createSourceSets(project);
        createConfigurations(project);
        registerTasks(project, quarkusExt);
    }

    private void registerTasks(Project project, QuarkusPluginExtension quarkusExt) {
        TaskContainer tasks = project.getTasks();
        String forcedPropertiesService = String.format("forcedPropertiesService-%s", project.getName());
        Provider<ForcedPropertieBuildService> serviceProvider = project.getGradle().getSharedServices().registerIfAbsent(
                forcedPropertiesService, ForcedPropertieBuildService.class,
                spec -> {
                });

        // register custom file system operations build service
        Provider<CustomFileSystemOperations> customFs = project.getGradle().getSharedServices().registerIfAbsent(
                "customFileSystemOperations-%s".formatted(project.getPath().replace(":", "_")),
                CustomFileSystemOperations.class,
                spec -> {
                });

        final String devRuntimeConfigName = ApplicationDeploymentClasspathBuilder
                .getBaseRuntimeConfigName(LaunchMode.DEVELOPMENT);
        final Configuration devRuntimeDependencies = project.getConfigurations().maybeCreate(devRuntimeConfigName);

        tasks.register(LIST_EXTENSIONS_TASK_NAME, QuarkusListExtensions.class);
        tasks.register(LIST_CATEGORIES_TASK_NAME, QuarkusListCategories.class);
        tasks.register(LIST_PLATFORMS_TASK_NAME, QuarkusListPlatforms.class);
        tasks.register(ADD_EXTENSION_TASK_NAME, QuarkusAddExtension.class);
        tasks.register(REMOVE_EXTENSION_TASK_NAME, QuarkusRemoveExtension.class);
        tasks.register(QUARKUS_INFO_TASK_NAME, QuarkusInfo.class);
        tasks.register(QUARKUS_UPDATE_TASK_NAME, QuarkusUpdate.class);
        tasks.register(QUARKUS_GO_OFFLINE_TASK_NAME, QuarkusGoOffline.class, task -> {
            task.setCompileClasspath(project.getConfigurations()
                    .getByName(ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.NORMAL)));
            task.setTestCompileClasspath(project.getConfigurations()
                    .getByName(ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.TEST)));
            task.setQuarkusDevClasspath(project.getConfigurations()
                    .getByName(ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.DEVELOPMENT)));
        });

        ApplicationDeploymentClasspathBuilder normalClasspath = new ApplicationDeploymentClasspathBuilder(project,
                LaunchMode.NORMAL);
        ApplicationDeploymentClasspathBuilder testClasspath = new ApplicationDeploymentClasspathBuilder(project,
                LaunchMode.TEST);
        ApplicationDeploymentClasspathBuilder devClasspath = new ApplicationDeploymentClasspathBuilder(project,
                LaunchMode.DEVELOPMENT);
        // The run launch mode uses the production classpath, extended with the extensions that enable
        // themselves when the application is launched by the build tool, such as dev services.
        ApplicationDeploymentClasspathBuilder runClasspath = new ApplicationDeploymentClasspathBuilder(project,
                LaunchMode.RUN);

        Provider<DefaultProjectDescriptor> projectDescriptor = ProjectDescriptorBuilder.buildForApp(project);
        DependencyDataCollector depDataCollector = new DependencyDataCollector(project);

        TaskProvider<QuarkusApplicationModelTask> quarkusGenerateTestAppModelTask = tasks.register(
                "quarkusGenerateTestAppModel",
                QuarkusApplicationModelTask.class, task -> {
                    configureApplicationModelTask(project, task, projectDescriptor,
                            testClasspath, depDataCollector, LaunchMode.TEST,
                            "quarkus/application-model/quarkus-app-test-model.dat");
                });
        TaskProvider<QuarkusApplicationModelTask> quarkusGenerateDevAppModelTask = tasks.register("quarkusGenerateDevAppModel",
                QuarkusApplicationModelTask.class, task -> {
                    configureApplicationModelTask(project, task, projectDescriptor,
                            devClasspath, depDataCollector, LaunchMode.DEVELOPMENT,
                            "quarkus/application-model/quarkus-app-dev-model.dat");
                });
        TaskProvider<QuarkusApplicationModelTask> quarkusGenerateAppModelTask = tasks.register("quarkusGenerateAppModel",
                QuarkusApplicationModelTask.class, task -> {
                    configureApplicationModelTask(project, task, projectDescriptor,
                            normalClasspath, depDataCollector, LaunchMode.NORMAL,
                            "quarkus/application-model/quarkus-app-model.dat");
                });

        // quarkusGenerateCode
        TaskProvider<QuarkusGenerateCode> quarkusGenerateCode = tasks.register(QUARKUS_GENERATE_CODE_TASK_NAME,
                QuarkusGenerateCode.class, LaunchMode.NORMAL, SourceSet.MAIN_SOURCE_SET_NAME,
                quarkusExt.getCodeGenerationInputs().get());
        quarkusGenerateCode.configure(task -> configureGenerateCodeTask(task, quarkusGenerateAppModelTask,
                normalClasspath.getDeploymentConfiguration(), QuarkusGenerateCode.QUARKUS_GENERATED_SOURCES, quarkusExt));
        // quarkusGenerateCodeDev
        TaskProvider<QuarkusGenerateCode> quarkusGenerateCodeDev = tasks.register(QUARKUS_GENERATE_CODE_DEV_TASK_NAME,
                QuarkusGenerateCode.class, LaunchMode.DEVELOPMENT, SourceSet.MAIN_SOURCE_SET_NAME,
                quarkusExt.getCodeGenerationInputs().get());
        quarkusGenerateCodeDev.configure(task -> {
            task.dependsOn(quarkusGenerateCode);
            configureGenerateCodeTask(task, quarkusGenerateDevAppModelTask, devClasspath.getDeploymentConfiguration(),
                    QuarkusGenerateCode.QUARKUS_GENERATED_SOURCES,
                    quarkusExt);
        });
        // quarkusGenerateCodeTests
        TaskProvider<QuarkusGenerateCode> quarkusGenerateCodeTests = tasks.register(QUARKUS_GENERATE_CODE_TESTS_TASK_NAME,
                QuarkusGenerateCode.class, LaunchMode.TEST, SourceSet.TEST_SOURCE_SET_NAME,
                quarkusExt.getCodeGenerationInputs().get());
        quarkusGenerateCodeTests.configure(task -> {
            task.dependsOn("compileQuarkusTestGeneratedSourcesJava");
            configureGenerateCodeTask(task, quarkusGenerateTestAppModelTask, testClasspath.getDeploymentConfiguration(),
                    QuarkusGenerateCode.QUARKUS_TEST_GENERATED_SOURCES, quarkusExt);
        });

        TaskProvider<QuarkusApplicationModelTask> quarkusBuildAppModelTask = tasks.register("quarkusBuildAppModel",
                QuarkusApplicationModelTask.class, task -> {
                    task.dependsOn(tasks.named(JavaPlugin.CLASSES_TASK_NAME));
                    configureApplicationModelTask(project, task, projectDescriptor,
                            normalClasspath, depDataCollector, LaunchMode.NORMAL,
                            "quarkus/application-model/quarkus-app-model-build.dat");
                });
        TaskProvider<QuarkusApplicationModelTask> quarkusRunAppModelTask = tasks.register("quarkusRunAppModel",
                QuarkusApplicationModelTask.class, task -> {
                    task.dependsOn(tasks.named(JavaPlugin.CLASSES_TASK_NAME));
                    configureApplicationModelTask(project, task, projectDescriptor,
                            runClasspath, depDataCollector, LaunchMode.RUN,
                            "quarkus/application-model/quarkus-app-model-run.dat");
                });
        TaskProvider<QuarkusShowEffectiveConfig> quarkusShowEffectiveConfig = tasks.register(
                QUARKUS_SHOW_EFFECTIVE_CONFIG_TASK_NAME,
                QuarkusShowEffectiveConfig.class, task -> {
                    configureQuarkusBuildTask(project, task, quarkusBuildAppModelTask,
                            normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
                    task.setDescription("Show effective Quarkus build configuration.");
                });

        TaskProvider<QuarkusBuildDependencies> quarkusBuildDependencies = tasks.register(QUARKUS_BUILD_DEP_TASK_NAME,
                QuarkusBuildDependencies.class,
                task -> {
                    configureQuarkusBuildTask(project, task, quarkusBuildAppModelTask,
                            normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
                    task.getOutputs().doNotCacheIf("Dependencies are never cached", t -> true);
                });

        Property<Boolean> cacheLargeArtifacts = quarkusExt.getCacheLargeArtifacts();

        TaskProvider<QuarkusBuildCacheableAppParts> quarkusBuildCacheableAppParts = tasks.register(
                QUARKUS_BUILD_APP_PARTS_TASK_NAME,
                QuarkusBuildCacheableAppParts.class, task -> {
                    configureQuarkusBuildTask(project, task, quarkusBuildAppModelTask,
                            normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
                    task.dependsOn(quarkusGenerateCode);
                    task.getOutputs().doNotCacheIf(
                            "Not adding uber-jars, native binaries and mutable-jar package type to Gradle " +
                                    "build cache by default. To allow caching of uber-jars, native binaries and mutable-jar " +
                                    "package type, set 'cacheUberAndNativeRunners' in the 'quarkus' Gradle extension to 'true'.",
                            new Spec<Task>() {
                                @Override
                                public boolean isSatisfiedBy(Task t) {
                                    QuarkusBuildCacheableAppParts q = (QuarkusBuildCacheableAppParts) t;
                                    return !q.isCachedByDefault() && !cacheLargeArtifacts.get();
                                }
                            });
                });

        TaskProvider<QuarkusBuild> quarkusBuild = tasks.register(QUARKUS_BUILD_TASK_NAME, QuarkusBuild.class, build -> {
            configureQuarkusBuildTask(project, build, quarkusBuildAppModelTask,
                    normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
            build.dependsOn(quarkusBuildDependencies, quarkusBuildCacheableAppParts);
            build.getApplicationParts().from(quarkusBuildCacheableAppParts, quarkusBuildDependencies);
            build.getOutputs().doNotCacheIf(
                    "Only collects and combines the outputs of " + QUARKUS_BUILD_APP_PARTS_TASK_NAME + " and "
                            + QUARKUS_BUILD_DEP_TASK_NAME + ", see 'cacheLargeArtifacts' in the 'quarkus' Gradle extension " +
                            "for details.",
                    new Spec<Task>() {
                        @Override
                        public boolean isSatisfiedBy(Task t) {
                            return !cacheLargeArtifacts.get();
                        }
                    });
        });

        TaskProvider<ImageCheckRequirementsTask> quarkusRequiredExtension = tasks.register(IMAGE_CHECK_REQUIREMENTS_NAME,
                ImageCheckRequirementsTask.class, task -> {
                    task.getOutputFile().set(project.getLayout().getBuildDirectory().file("quarkus/image-name"));
                    task.getApplicationModel()
                            .set(quarkusGenerateAppModelTask.flatMap(QuarkusApplicationModelTask::getApplicationModel));

                });

        TaskProvider<ImageBuild> imageBuildTask = tasks.register(IMAGE_BUILD_TASK_NAME, ImageBuild.class, task -> {
            task.dependsOn(quarkusRequiredExtension);
            configureQuarkusBuildTask(project, task, quarkusBuildAppModelTask,
                    normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
            task.getBuilderName().set(quarkusRequiredExtension.flatMap(ImageCheckRequirementsTask::getOutputFile));
            task.finalizedBy(quarkusBuild);
        });

        TaskProvider<ImagePush> imagePushTask = tasks.register(IMAGE_PUSH_TASK_NAME, ImagePush.class, task -> {
            task.dependsOn(quarkusRequiredExtension);
            configureQuarkusBuildTask(project, task, quarkusBuildAppModelTask,
                    normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
            task.getBuilderName().set(quarkusRequiredExtension.flatMap(ImageCheckRequirementsTask::getOutputFile));
            task.finalizedBy(quarkusBuild);
        });

        TaskProvider<Deploy> deployTask = tasks.register(DEPLOY_TASK_NAME, Deploy.class, task -> {
            configureQuarkusBuildTask(project, task, quarkusBuildAppModelTask,
                    normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
            task.finalizedBy(quarkusBuild);
        });

        TaskProvider<BuildAotEnhancedImage> buildAotEnhancedImageTask = tasks.register(BUILD_AOT_ENHANCED_IMAGE_TASK_NAME,
                BuildAotEnhancedImage.class, task -> {
                    configureQuarkusBuildTask(project, task, quarkusBuildAppModelTask,
                            normalClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
                });

        TaskProvider<QuarkusDev> quarkusDev = tasks.register(QUARKUS_DEV_TASK_NAME, QuarkusDev.class, devRuntimeDependencies,
                quarkusExt);

        project.afterEvaluate(evaluated -> addDependencyOnJandexIfConfigured(evaluated,
                quarkusShowEffectiveConfig,
                quarkusBuildDependencies,
                quarkusBuildCacheableAppParts,
                imageBuildTask,
                imagePushTask,
                deployTask,
                buildAotEnhancedImageTask,
                quarkusDev));
        TaskProvider<QuarkusRun> quarkusRun = tasks.register(QUARKUS_RUN_TASK_NAME, QuarkusRun.class,
                build -> {
                    configureQuarkusBuildTask(project, build, quarkusRunAppModelTask,
                            runClasspath.getDeploymentConfiguration(), serviceProvider, customFs, quarkusExt);
                    build.dependsOn(quarkusBuild);

                });
        TaskProvider<QuarkusRemoteDev> quarkusRemoteDev = tasks.register(QUARKUS_REMOTE_DEV_TASK_NAME, QuarkusRemoteDev.class,
                devRuntimeDependencies, quarkusExt);
        TaskProvider<QuarkusTest> quarkusTest = tasks.register(QUARKUS_TEST_TASK_NAME, QuarkusTest.class,
                devRuntimeDependencies, quarkusExt);

        configureBuildNativeTask(project);
        project.getPlugins().withType(
                BasePlugin.class,
                basePlugin -> tasks.named(BasePlugin.ASSEMBLE_TASK_NAME, task -> task.dependsOn(quarkusBuild)));
        project.getPlugins().withType(
                JavaPlugin.class,
                javaPlugin -> {

                    project.afterEvaluate(evaluated -> {
                        afterEvaluate(evaluated);
                        // Discover and add annotation processors from extensions after evaluation
                        addAnnotationProcessorsFromExtensions(evaluated);
                    });

                    TaskProvider<Task> classesTask = tasks.named(JavaPlugin.CLASSES_TASK_NAME);
                    TaskProvider<Task> resourcesTask = tasks.named(JavaPlugin.PROCESS_RESOURCES_TASK_NAME);
                    TaskProvider<Task> testClassesTask = tasks.named(JavaPlugin.TEST_CLASSES_TASK_NAME);
                    TaskProvider<Task> testResourcesTask = tasks.named(JavaPlugin.PROCESS_TEST_RESOURCES_TASK_NAME);

                    SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
                    SourceSet mainSourceSet = sourceSets.getByName(SourceSet.MAIN_SOURCE_SET_NAME);
                    SourceSet testSourceSet = sourceSets.getByName(SourceSet.TEST_SOURCE_SET_NAME);

                    // The models only record the output directories that exist, so they run after the tasks creating them
                    quarkusGenerateAppModelTask.configure(task -> task.dependsOn(resourcesTask));
                    quarkusGenerateTestAppModelTask.configure(task -> task.dependsOn(classesTask));

                    quarkusGenerateCode.configure(task -> {
                        Configuration config = project.getConfigurations().getByName(
                                ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.NORMAL));
                        task.dependsOn(resourcesTask, config);
                        task.setCompileClasspath(config);
                        task.setSourcesDirectories(getSourcesParents(mainSourceSet));
                    });
                    quarkusGenerateCodeDev.configure(task -> {
                        Configuration config = project.getConfigurations().getByName(
                                ApplicationDeploymentClasspathBuilder
                                        .getBaseRuntimeConfigName(LaunchMode.DEVELOPMENT));
                        task.dependsOn(resourcesTask, config);
                        task.setCompileClasspath(config);
                        task.setSourcesDirectories(getSourcesParents(mainSourceSet));
                    });
                    quarkusGenerateCodeTests.configure(task -> {
                        Configuration config = project.getConfigurations().getByName(
                                ApplicationDeploymentClasspathBuilder.getBaseRuntimeConfigName(LaunchMode.TEST));
                        task.dependsOn(resourcesTask, config);
                        task.setCompileClasspath(config);
                        task.setSourcesDirectories(getSourcesParents(testSourceSet));
                    });

                    quarkusDev.configure(task -> {
                        task.dependsOn(classesTask, resourcesTask, testClassesTask, testResourcesTask,
                                quarkusGenerateCodeDev,
                                quarkusGenerateCodeTests);
                    });
                    quarkusRemoteDev.configure(task -> {
                        task.dependsOn(classesTask, resourcesTask);
                    });
                    quarkusTest.configure(task -> {
                        task.dependsOn(classesTask, resourcesTask, testClassesTask, testResourcesTask,
                                quarkusGenerateCode,
                                quarkusGenerateCodeTests);
                    });
                    quarkusBuildCacheableAppParts.configure(
                            task -> task.dependsOn(classesTask, resourcesTask, tasks.named(JavaPlugin.JAR_TASK_NAME)));

                    SourceSet intTestSourceSet = sourceSets.getByName(INTEGRATION_TEST_SOURCE_SET_NAME);
                    intTestSourceSet.setCompileClasspath(
                            intTestSourceSet.getCompileClasspath()
                                    .plus(mainSourceSet.getOutput())
                                    .plus(testSourceSet.getOutput()));
                    intTestSourceSet.setRuntimeClasspath(
                            intTestSourceSet.getRuntimeClasspath()
                                    .plus(mainSourceSet.getOutput())
                                    .plus(testSourceSet.getOutput()));

                    TaskProvider<Test> testTask = tasks.named(JavaPlugin.TEST_TASK_NAME, Test.class);
                    FileCollection intTestSourceOutputClasses = intTestSourceSet.getOutput().getClassesDirs();
                    FileCollection intTestClasspath = intTestSourceSet.getRuntimeClasspath();

                    tasks.register(INTEGRATION_TEST_TASK_NAME, Test.class, intTestTask -> {
                        intTestTask.setGroup("verification");
                        intTestTask.setDescription("Runs Quarkus integration tests");
                        intTestTask.dependsOn(quarkusBuild);
                        intTestTask.shouldRunAfter(testTask);
                        intTestTask.setClasspath(intTestClasspath);
                        intTestTask.setTestClassesDirs(intTestSourceOutputClasses);
                    });

                    SourceSet nativeTestSourceSet = sourceSets.getByName(NATIVE_TEST_SOURCE_SET_NAME);
                    nativeTestSourceSet.setCompileClasspath(
                            nativeTestSourceSet.getCompileClasspath()
                                    .plus(mainSourceSet.getOutput())
                                    .plus(intTestSourceSet.getOutput())
                                    .plus(testSourceSet.getOutput()));
                    nativeTestSourceSet.setRuntimeClasspath(
                            nativeTestSourceSet.getRuntimeClasspath()
                                    .plus(mainSourceSet.getOutput())
                                    .plus(intTestSourceSet.getOutput())
                                    .plus(testSourceSet.getOutput()));

                    FileCollection nativeTestClassesDirs = project.files(
                            nativeTestSourceSet.getOutput().getClassesDirs(),
                            intTestSourceOutputClasses);
                    FileCollection nativeTestClasspath = nativeTestSourceSet.getRuntimeClasspath();

                    tasks.register(TEST_NATIVE_TASK_NAME, Test.class, testNative -> {
                        testNative.setDescription("Runs native image tests");
                        testNative.setGroup("verification");
                        testNative.dependsOn(quarkusBuild);
                        testNative.shouldRunAfter(testTask);
                        testNative.setClasspath(nativeTestClasspath);
                        testNative.setTestClassesDirs(nativeTestClassesDirs);
                    });

                    tasks.withType(Test.class).configureEach(t -> {
                        t.setSystemProperties(extractQuarkusTestSystemProperties(project));
                        t.systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager");
                        t.jvmArgs(
                                "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
                                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                                "--add-exports=java.base/jdk.internal.module=ALL-UNNAMED");

                        // The digest of the model and the artifacts the model refers to, rather than the model itself,
                        // which holds absolute paths. Named, since an unnamed input is hashed with its absolute path.
                        t.getInputs()
                                .file(quarkusGenerateTestAppModelTask
                                        .flatMap(QuarkusApplicationModelTask::getApplicationModelDigest))
                                .withPropertyName("quarkusTestAppModelDigest")
                                .withPathSensitivity(PathSensitivity.NONE);
                        t.getInputs().files(testClasspath.getDeploymentConfiguration())
                                .withPropertyName("quarkusTestDeploymentClasspath")
                                .withNormalizer(ClasspathNormalizer.class);
                        // Register matching compose files from project root as inputs
                        t.getInputs().files(composeDevFiles(project))
                                .withPropertyName("quarkusComposeDevFiles")
                                .withPathSensitivity(PathSensitivity.RELATIVE);
                        // Quarkus test configuration action which should be executed before any Quarkus test
                        t.doFirst(new BeforeTestAction(
                                project.getProjectDir(),
                                combinedOutputSourceDirs(project),
                                quarkusGenerateTestAppModelTask.flatMap(QuarkusApplicationModelTask::getApplicationModel),
                                quarkusBuild.map(QuarkusBuild::getNativeRunner),
                                mainSourceSet.getOutput().getClassesDirs(),
                                project.getObjects().newInstance(QuarkusPluginExtensionView.class, quarkusExt),
                                project.getObjects().mapProperty(String.class, Object.class)
                                        .convention(quarkusExt.manifest().getAttributes()),
                                project.getObjects().mapProperty(String.class, Attributes.class)
                                        .convention(quarkusExt.getAttributes())));

                        // also make each task use the JUnit platform since it's the only supported test environment
                        t.useJUnitPlatform();
                    });
                    // quarkusBuild is expected to run after the project has passed the tests
                    quarkusBuildCacheableAppParts.configure(task -> task.shouldRunAfter(tasks.withType(Test.class)));

                    tasks.named(JavaPlugin.COMPILE_JAVA_TASK_NAME, JavaCompile.class,
                            compileJava -> {
                                final SourceSet generatedSourceSet = sourceSets
                                        .getByName(QuarkusGenerateCode.QUARKUS_GENERATED_SOURCES);
                                // add the code gen sources
                                addCodeGenSourceDirs(compileJava, quarkusGenerateCode);
                                // quarkusGenerateCode is a dependency
                                compileJava.dependsOn(quarkusGenerateCode);
                                // quarkusGenerateCodeDev must run before compileJava in case quarkusDev is the target
                                compileJava.mustRunAfter(quarkusGenerateCodeDev);

                                // The code below needs to be reviewed. There is no test coverage for it.
                                // We need to properly configure/use these tasks. For now they aren't actually used
                                // but w/o the code below, in some cases, Gradle may fail on determining task ordering.
                                // https://github.com/quarkusio/quarkus/issues/45057 states that this issue happens with
                                // org.gradle.parallel=true when building from IntelliJ
                                // Similar code is added for compileKotlin (although for Kotlin these task don't seem to exist).
                                if (tasks.contains(new NamedImpl(generatedSourceSet.getCompileJavaTaskName()))) {
                                    compileJava.mustRunAfter(tasks.named(generatedSourceSet.getCompileJavaTaskName()));
                                }
                            });
                    tasks.named(JavaPlugin.COMPILE_TEST_JAVA_TASK_NAME, JavaCompile.class,
                            compileTestJava -> {
                                final SourceSet generatedTestSourceSet = sourceSets
                                        .getByName(QuarkusGenerateCode.QUARKUS_TEST_GENERATED_SOURCES);
                                addCodeGenSourceDirs(compileTestJava, quarkusGenerateCodeTests);
                                compileTestJava.dependsOn(quarkusGenerateCode, quarkusGenerateCodeTests);
                                if (tasks.contains(new NamedImpl(generatedTestSourceSet.getCompileJavaTaskName()))) {
                                    compileTestJava.mustRunAfter(tasks.named(generatedTestSourceSet.getCompileJavaTaskName()));
                                }
                                if (project.getGradle().getStartParameter().getTaskNames().contains(QUARKUS_DEV_TASK_NAME)) {
                                    compileTestJava.getOptions().setFailOnError(false);
                                }
                            });
                });

        project.getPlugins().withId("org.jetbrains.kotlin.jvm", plugin -> {
            quarkusDev.configure(task -> task.shouldPropagateJavaCompilerArgs(false));
            SourceSetContainer ssc = project.getExtensions().getByType(SourceSetContainer.class);
            final SourceSet generatedSourceSet = ssc.getByName(QuarkusGenerateCode.QUARKUS_GENERATED_SOURCES);
            final SourceSet generatedTestSourceSet = ssc.getByName(QuarkusGenerateCode.QUARKUS_TEST_GENERATED_SOURCES);
            tasks.named("compileKotlin", task -> {
                addCodeGenSourceDirs(task, quarkusGenerateCode);
                task.dependsOn(quarkusGenerateCode);
                task.mustRunAfter(quarkusGenerateCodeDev);
                if (tasks.contains(new NamedImpl(generatedSourceSet.getCompileJavaTaskName()))) {
                    task.mustRunAfter(tasks.named(generatedSourceSet.getCompileJavaTaskName()));
                }
                String generatedSourcesCompileTaskName = generatedSourceSet.getCompileTaskName("kotlin");
                if (tasks.contains(new NamedImpl(generatedSourcesCompileTaskName))) {
                    task.mustRunAfter(tasks.named(generatedSourcesCompileTaskName));
                }
            });
            tasks.named("compileTestKotlin", task -> {
                addCodeGenSourceDirs(task, quarkusGenerateCodeTests);
                task.dependsOn(quarkusGenerateCodeTests);
                if (tasks.contains(new NamedImpl(generatedTestSourceSet.getCompileJavaTaskName()))) {
                    task.mustRunAfter(tasks.named(generatedTestSourceSet.getCompileJavaTaskName()));
                }
                final String generatedSourcesCompileTaskName = generatedTestSourceSet.getCompileTaskName("kotlin");
                if (tasks.contains(new NamedImpl(generatedSourcesCompileTaskName))) {
                    task.mustRunAfter(tasks.named(generatedSourcesCompileTaskName));
                }
            });
            // kapt stub tasks don't inherit the source dirs injected into compileKotlin, so wire them explicitly.
            // TODO: perhaps we should prioritize IDE devX and proper wiring into the main SS, and invert
            //  the handling here: kapt should be the base case, and KSP should be the edge-case.
            //  See issues [1] and [2] for full context.
            //  * [1] https://github.com/quarkusio/quarkus/issues/29698
            //  * [2] https://github.com/quarkusio/quarkus/issues/50486
            project.getPlugins().withId("org.jetbrains.kotlin.kapt", kaptPlugin -> {
                tasks.matching(t -> t.getName().equals("kaptGenerateStubsKotlin")).configureEach(task -> {
                    addCodeGenSourceDirs(task, quarkusGenerateCode);
                    task.dependsOn(quarkusGenerateCode);
                });
                tasks.matching(t -> t.getName().equals("kaptGenerateStubsTestKotlin")).configureEach(task -> {
                    addCodeGenSourceDirs(task, quarkusGenerateCodeTests);
                    task.dependsOn(quarkusGenerateCodeTests);
                });
            });
        });
    }

    /**
     * Registers codegen outputs as sources of a compile task.
     * <p>
     * Codegen writes to {@code <generated>/<providerId>/...} (see
     * {@link io.quarkus.deployment.CodeGenProvider#providerId()}). Rather than enumerating provider
     * directories individually, the whole {@link QuarkusGenerateCode} output directory is registered as a
     * single (recursively scanned) source root, so every provider id is picked up automatically — including
     * Quarkiverse ones such as {@code open-api} — without attaching those outputs to the main SourceSet (that
     * reintroduces KSP cycles; see #29698 and #50123).
     * <p>
     * The directory is obtained directly from the task's {@code @OutputDirectory} property, without any
     * further {@code map()}/{@code flatMap()} transformation of its contents: Gradle forbids reading a
     * <em>derived</em> value of a task output before that task has run, which would break Tooling API model
     * builders (e.g. IDE sync) that resolve the compile task's sources before {@code quarkusGenerateCode}
     * executes.
     */
    private static void addCodeGenSourceDirs(JavaCompile compileJava,
            TaskProvider<? extends QuarkusGenerateCode> generateCode) {
        compileJava.source(generateCode.flatMap(QuarkusGenerateCode::getGeneratedOutputDirectory));
    }

    private static void addCodeGenSourceDirs(Task compileKotlin,
            TaskProvider<? extends QuarkusGenerateCode> generateCode) {
        try {
            var sourcesMethod = compileKotlin.getClass().getMethod("source", Object[].class);
            sourcesMethod.invoke(compileKotlin,
                    new Object[] { new Object[] { generateCode.flatMap(QuarkusGenerateCode::getGeneratedOutputDirectory) } });
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private ApplicationDeploymentClasspathBuilder getDeploymentClasspathBuilder(Project project, LaunchMode mode) {
        return new ApplicationDeploymentClasspathBuilder(project, mode);
    }

    private static void configureApplicationModelTask(Project project, QuarkusApplicationModelTask task,
            Provider<DefaultProjectDescriptor> projectDescriptor,
            ApplicationDeploymentClasspathBuilder classpath,
            DependencyDataCollector dependencyDataCollector,
            LaunchMode launchMode, String quarkusModelFile) {
        var declaredDepsProvider = project.getProviders()
                .provider(() -> dependencyDataCollector.collectDeclaredDependencies(
                        project, classpath.getDeploymentConfiguration()));
        task.getProjectDescriptor().set(projectDescriptor);
        task.getDeclaredDependencyCollectorEnabled().set(declaredDependencyCollectorEnabled(project));
        task.getLaunchMode().set(launchMode);
        task.getDeclaredDependencies().set(declaredDepsProvider);
        task.getDeclaredDependenciesSnapshot().set(declaredDepsProvider.map(DependencyDataCollector::toSnapshot));
        task.getTypeModel().set(task.getPath());
        task.getOriginalClasspath().setFrom(classpath.getOriginalRuntimeClasspathAsInput());
        task.getAppClasspath().configureFrom(classpath.getRuntimeConfigurationWithoutResolvingDeployment());
        task.getPlatformConfiguration().configureFrom(classpath.getPlatformConfiguration());
        task.getPlatformInfo().configureFrom(classpath.getPlatformPropertiesConfiguration());
        task.getDeploymentClasspath().configureFrom(classpath.getDeploymentConfiguration());
        task.getCompileOnlyClasspath().configureFrom(classpath.getCompileOnlyWithoutResolvingDeployment());
        task.getDeploymentClasspathFiles().from(classpath.getDeploymentConfiguration());
        File projectDir = project.getLayout().getProjectDirectory().getAsFile();
        // evaluated when the task runs, after the artifacts were built, so the files are not configuration cache inputs
        task.getDeploymentClasspathSnapshot().set(classpath.getDeploymentConfiguration().getIncoming().getArtifacts()
                .getResolvedArtifacts()
                .map(artifacts -> QuarkusApplicationModelTask.deploymentClasspathSnapshot(artifacts, projectDir.toPath())));
        task.getApplicationModel().set(project.getLayout().getBuildDirectory().file(quarkusModelFile));
        task.getApplicationModelDigest().set(project.getLayout().getBuildDirectory()
                .file(quarkusModelFile.substring(0, quarkusModelFile.lastIndexOf('.')) + ".digest"));
    }

    private static void configureQuarkusBuildTask(Project project, QuarkusBuildTask task,
            TaskProvider<QuarkusApplicationModelTask> quarkusGenerateAppModelTask, Object deploymentClasspath,
            Provider<ForcedPropertieBuildService> serviceProvider,
            Provider<CustomFileSystemOperations> customFs,
            QuarkusPluginExtension quarkusExt) {
        task.getApplicationModel().set(quarkusGenerateAppModelTask.flatMap(QuarkusApplicationModelTask::getApplicationModel));
        task.getApplicationModelDigest()
                .set(quarkusGenerateAppModelTask.flatMap(QuarkusApplicationModelTask::getApplicationModelDigest));
        task.getDeploymentClasspath().from(deploymentClasspath);
        SourceSet mainSourceSet = getSourceSet(project, SourceSet.MAIN_SOURCE_SET_NAME);
        task.getAdditionalForcedProperties().set(serviceProvider);
        task.usesService(serviceProvider);
        task.getFileSystemOperationsProvider().set(customFs);
        task.usesService(customFs);
        task.setCompileClasspath(mainSourceSet.getCompileClasspath().plus(mainSourceSet.getRuntimeClasspath())
                .plus(mainSourceSet.getAnnotationProcessorPath())
                .plus(mainSourceSet.getResources()));
        task.getCachingRelevantInput().set(quarkusExt
                .cachingRelevantProperties(quarkusExt.getCachingRelevantProperties().get()));
        task.getJarEnabled().set(quarkusExt.packageConfig().jar().enabled());
        task.getNativeEnabled().set(quarkusExt.nativeConfig().enabled());
        task.getNativeSourcesOnly().set(quarkusExt.nativeConfig().sourcesOnly());
        task.getRunnerSuffix().set(quarkusExt.packageConfig().computedRunnerSuffix());
        task.getRunnerName().set(quarkusExt.packageConfig().outputName());
        task.getOutputDirectory().set(quarkusExt.packageConfig().outputDirectory());
        task.getJarType().set(quarkusExt.packageConfig().jar().type());
        task.getManifestAttributes().set(quarkusExt.manifest().getAttributes());
        task.getManifestSections().set(quarkusExt.manifest().getSections());
    }

    private static void configureGenerateCodeTask(QuarkusGenerateCode task,
            TaskProvider<QuarkusApplicationModelTask> applicationModelTaskTaskProvider, Object deploymentClasspath,
            String generateSourcesDir, QuarkusPluginExtension quarkusExt) {
        SourceSet generatedSources = getSourceSet(task.getProject(), generateSourcesDir);
        Set<File> sourceSetOutput = generatedSources.getOutput().filter(f -> f.getName().equals(generateSourcesDir)).getFiles();
        if (sourceSetOutput.isEmpty()) {
            throw new GradleException("Failed to configure " + task.getPath() + ": sourceSet " + generateSourcesDir
                    + " has no output");
        }
        task.getApplicationModel()
                .set(applicationModelTaskTaskProvider.flatMap(QuarkusApplicationModelTask::getApplicationModel));
        task.getApplicationModelDigest()
                .set(applicationModelTaskTaskProvider.flatMap(QuarkusApplicationModelTask::getApplicationModelDigest));
        task.getDeploymentClasspath().from(deploymentClasspath);
        task.getGeneratedOutputDirectory().set(generatedSources.getJava().getClassesDirectory());
        task.getCachingRelevantInput()
                .set(quarkusExt.cachingRelevantProperties(quarkusExt.getCachingRelevantProperties().get()));
        task.getManifestAttributes().set(quarkusExt.manifest().getAttributes());
        task.getManifestSections().set(quarkusExt.manifest().getSections());
    }

    private void createSourceSets(Project project) {
        SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
        sourceSets.create(INTEGRATION_TEST_SOURCE_SET_NAME);
        sourceSets.create(NATIVE_TEST_SOURCE_SET_NAME);
        sourceSets.create(QuarkusGenerateCode.QUARKUS_GENERATED_SOURCES);
        sourceSets.create(QuarkusGenerateCode.QUARKUS_TEST_GENERATED_SOURCES);
    }

    private void createConfigurations(Project project) {

        final ConfigurationContainer configContainer = project.getConfigurations();

        // Custom configuration to be used for the dependencies of the testNative task
        configContainer.getByName(NATIVE_TEST_IMPLEMENTATION_CONFIGURATION_NAME)
                .extendsFrom(configContainer.findByName(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME));
        configContainer.getByName(NATIVE_TEST_RUNTIME_ONLY_CONFIGURATION_NAME)
                .extendsFrom(configContainer.findByName(JavaPlugin.TEST_RUNTIME_ONLY_CONFIGURATION_NAME));

        // create a custom configuration to be used for the dependencies of the quarkusIntTest task
        configContainer
                .maybeCreate(INTEGRATION_TEST_IMPLEMENTATION_CONFIGURATION_NAME)
                .extendsFrom(configContainer.findByName(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME));
        configContainer.maybeCreate(INTEGRATION_TEST_RUNTIME_ONLY_CONFIGURATION_NAME)
                .extendsFrom(configContainer.findByName(JavaPlugin.TEST_RUNTIME_ONLY_CONFIGURATION_NAME));

        ApplicationDeploymentClasspathBuilder.initConfigurations(project);
    }

    private Set<Path> getSourcesParents(SourceSet mainSourceSet) {
        Set<File> srcDirs = mainSourceSet.getJava().getSrcDirs();
        return srcDirs.stream()
                .map(File::toPath)
                .map(Path::getParent)
                .collect(Collectors.toSet());
    }

    private void registerModel() {
        registry.register(new GradleApplicationModelBuilder());
    }

    private void configureBuildNativeTask(Project project) {
        project.getGradle().getTaskGraph().whenReady(taskGraph -> {
            String prefix = project.getPath().endsWith(":") ? project.getPath() : project.getPath() + ":";
            if (taskGraph.hasTask(prefix + TEST_NATIVE_TASK_NAME)) {
                project.getExtensions().getExtraProperties()
                        .set("quarkus.native.enabled", "true");
            }
        });
    }

    private void afterEvaluate(Project project) {

        visitProjectDependencies(project, new HashSet<>());

        ConfigurationContainer configurations = project.getConfigurations();

        SourceSetExtension sourceSetExtension = project.getExtensions().getByType(QuarkusPluginExtension.class)
                .sourceSetExtension();

        if (sourceSetExtension.extraNativeTest() != null) {
            SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
            SourceSet nativeTestSourceSets = sourceSets.getByName(NATIVE_TEST_SOURCE_SET_NAME);
            nativeTestSourceSets.setCompileClasspath(
                    nativeTestSourceSets.getCompileClasspath()
                            .plus(sourceSets.getByName(INTEGRATION_TEST_SOURCE_SET_NAME).getOutput())
                            .plus(sourceSetExtension.extraNativeTest().getOutput()));
            nativeTestSourceSets.setRuntimeClasspath(
                    nativeTestSourceSets.getRuntimeClasspath()
                            .plus(sourceSets.getByName(INTEGRATION_TEST_SOURCE_SET_NAME).getOutput())
                            .plus(sourceSetExtension.extraNativeTest().getOutput()));

            configurations.getByName(NATIVE_TEST_IMPLEMENTATION_CONFIGURATION_NAME).extendsFrom(
                    configurations.findByName(sourceSetExtension.extraNativeTest().getImplementationConfigurationName()));
            configurations.getByName(NATIVE_TEST_RUNTIME_ONLY_CONFIGURATION_NAME).extendsFrom(
                    configurations.findByName(sourceSetExtension.extraNativeTest().getRuntimeOnlyConfigurationName()));
        }
    }

    private void addAnnotationProcessorsFromExtensions(Project project) {
        // Check each runtime dependency against the hard-coded mappings
        Configuration implementation = project.getConfigurations()
                .getByName(JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME);

        Set<String> discoveredProcessors = new LinkedHashSet<>();
        for (org.gradle.api.artifacts.Dependency dep : implementation.getAllDependencies()) {
            if (dep.getGroup() != null && dep.getName() != null) {
                List<String> requiredProcessors = AnnotationProcessorConfig.getProcessorsFor(
                        dep.getGroup(), dep.getName());

                if (!requiredProcessors.isEmpty()) {
                    discoveredProcessors.addAll(requiredProcessors);
                    project.getLogger().info("Extension {}:{} requires processors: {}",
                            dep.getGroup(), dep.getName(), requiredProcessors);
                }
            }
        }

        if (!discoveredProcessors.isEmpty()) {
            // Get existing annotation processor dependencies
            Configuration annotationProcessorConfig = project.getConfigurations()
                    .getByName(JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME);

            // Make annotationProcessor inherit platform constraints from implementation
            // Only extend if not already extending (to avoid conflicts)
            if (!annotationProcessorConfig.getExtendsFrom().contains(implementation)) {
                annotationProcessorConfig.extendsFrom(implementation);
            }

            Set<String> existing = annotationProcessorConfig.getAllDependencies().stream()
                    .map(dep -> dep.getGroup() + ":" + dep.getName())
                    .collect(Collectors.toSet());

            // Add new processors
            for (String processor : discoveredProcessors) {
                // Normalize to group:artifact for comparison (ignore version)
                String[] parts = processor.split(":");
                String coord = parts.length >= 2 ? parts[0] + ":" + parts[1] : processor;

                if (!existing.contains(coord)) {
                    project.getLogger().info("Auto-configuring annotation processor: {}", coord);
                    // Add as string with just group:name - platform constraints will provide version
                    if (parts.length >= 2) {
                        // Use string notation "group:name:" (with colon but no version) to use platform version
                        project.getDependencies().add(JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME,
                                parts[0] + ":" + parts[1] + ":");
                    } else {
                        // Fallback to original string if parsing fails
                        project.getDependencies().add(JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME,
                                processor);
                    }
                }
            }
        }
    }

    private void visitProjectDep(Project project, Project dep, Set<String> visited) {
        if (dep.getState().getExecuted()) {
            setupQuarkusBuildTaskDeps(project, dep, visited);
        } else {
            dep.afterEvaluate(p -> setupQuarkusBuildTaskDeps(project, p, visited));
        }
    }

    private void setupQuarkusBuildTaskDeps(Project project, Project dep, Set<String> visited) {
        if (!visited.add(dep.getPath())) {
            return;
        }

        project.getLogger().debug("Configuring {} task dependencies on {} tasks", project, dep);

        getLazyTask(project, QUARKUS_BUILD_TASK_NAME)
                .flatMap(quarkusBuild -> getLazyTask(dep, JavaPlugin.JAR_TASK_NAME))
                .ifPresent(jarTask -> {
                    for (String taskName : new String[] { QUARKUS_GENERATE_CODE_TASK_NAME, QUARKUS_GENERATE_CODE_DEV_TASK_NAME,
                            QUARKUS_GENERATE_CODE_TESTS_TASK_NAME }) {
                        getLazyTask(project, taskName)
                                .ifPresent(quarkusTask -> quarkusTask.configure(t -> t.dependsOn(jarTask)));
                    }
                });
        getLazyTask(project, QUARKUS_DEV_TASK_NAME).ifPresent(quarkusDev -> {
            getLazyTask(project, JavaPlugin.PROCESS_RESOURCES_TASK_NAME)
                    .ifPresent(t -> quarkusDev.configure(qd -> qd.dependsOn(t)));
            if (project.getRootProject().equals(dep.getRootProject())) {
                addDependencyOnJandexIfConfigured(dep, quarkusDev);
            }
        });

        visitProjectDependencies(dep, visited);
    }

    private void addDependencyOnJandexIfConfigured(Project project, TaskProvider<?>... quarkusTasks) {
        for (String taskName : new String[] {
                // This is the task of the 'org.kordamp.gradle.jandex' Gradle plugin
                "jandex",
                // This is the task of the 'com.github.vlsi.jandex' Gradle plugin
                "processJandexIndex" }) {
            getLazyTask(project, taskName).ifPresent(t -> {
                for (TaskProvider<?> tp : quarkusTasks) {
                    tp.configure(qd -> qd.mustRunAfter(t));
                }
            });
        }
    }

    protected void visitProjectDependencies(Project dep, Set<String> visited) {
        final Configuration compileConfig = dep.getConfigurations().findByName(JavaPlugin.COMPILE_CLASSPATH_CONFIGURATION_NAME);
        if (compileConfig != null) {
            processDependencyProjectClasspath(dep, compileConfig, visited);
        }
        final Configuration runtimeOnlyConfig = dep.getConfigurations().findByName(JavaPlugin.RUNTIME_ONLY_CONFIGURATION_NAME);
        if (runtimeOnlyConfig != null) {
            processDependencyProjectClasspath(dep, runtimeOnlyConfig, visited);
        }
    }

    private void processDependencyProjectClasspath(Project dependencyProject, Configuration config, Set<String> visited) {
        config.getIncoming().getDependencies()
                .forEach(d -> {
                    Project depProject = null;

                    if (d instanceof ProjectDependency projectDep) {
                        depProject = dependencyProject.project(projectDep.getPath());
                    } else if (d instanceof ExternalModuleDependency externalModuleDep) {
                        depProject = ToolingUtils.findIncludedProject(dependencyProject, externalModuleDep);
                    }

                    if (depProject == null) {
                        return;
                    }

                    if (depProject.getState().getExecuted()) {
                        visitLocalProject(dependencyProject, depProject, visited);
                    } else {
                        depProject.afterEvaluate(p -> visitLocalProject(dependencyProject, p, visited));
                    }
                });
    }

    private void visitLocalProject(Project project, Project localProject, Set<String> visited) {
        // local dependency, so we collect also its dependencies
        visitProjectDep(project, localProject, visited);
        ExtensionDependency<?> extensionDependency = DependencyUtils.getExtensionInfoOrNull(project, localProject);
        if (extensionDependency instanceof ProjectExtensionDependency projectExtDep) {
            visitProjectDep(project, projectExtDep.getDeploymentModule(), visited);
        }
    }

    private Optional<TaskProvider<Task>> getLazyTask(Project project, String name) {
        try {
            return Optional.of(project.getTasks().named(name));
        } catch (UnknownTaskException e) {
            return Optional.empty();
        }
    }

    private static Map<String, Object> extractQuarkusTestSystemProperties(Project project) {
        return new HashMap<>(project.getProviders()
                .systemPropertiesPrefixedBy("quarkus.test.")
                .get());
    }
}
