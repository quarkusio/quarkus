package io.quarkus.devui.deployment.menu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import org.jboss.logging.Logger;

import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.builder.Version;
import io.quarkus.deployment.IsLocalDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.dev.spi.DevModeType;
import io.quarkus.devmcp.spi.deployment.DevMcpBuildTimeTool;
import io.quarkus.devtools.commands.UpdateProject;
import io.quarkus.devtools.commands.data.QuarkusCommandOutcome;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.QuarkusProject;
import io.quarkus.devtools.project.QuarkusProjectHelper;
import io.quarkus.devtools.project.update.ExtensionUpdateInfo;
import io.quarkus.devtools.project.update.PlatformInfo;
import io.quarkus.devtools.project.update.ProjectPlatformUpdateInfo;
import io.quarkus.devtools.project.update.ProjectUpdateCheck;
import io.quarkus.devtools.project.update.rewrite.QuarkusUpdateCommand;
import io.quarkus.devui.deployment.DevUIConfig;
import io.quarkus.devui.spi.buildtime.BuildTimeActionBuildItem;
import io.quarkus.registry.catalog.ExtensionCatalog;

/**
 * This provides the actions behind the update callout of the Dev UI menu, which reports whether a newer Quarkus platform
 * (or newer extensions) is available for the project and lets the user preview and apply the update, using the same
 * backend as {@code quarkus update}.
 */
@DevMcpBuildTimeTool(name = "checkForUpdates", description = "Check if a newer Quarkus platform version or newer extension versions are available for the current project")
@DevMcpBuildTimeTool(name = "previewUpdate", description = "Generate, without applying it, the patch that updates the current project to the recommended Quarkus version")
public class ProjectUpdateProcessor {

    private static final Logger log = Logger.getLogger(ProjectUpdateProcessor.class);

    private static final String NAMESPACE = "devui-project-update";
    private static final String DEVELOPMENT_VERSION = "999-SNAPSHOT";
    private static final Duration CHECK_TTL = Duration.ofHours(1);
    /**
     * Failures are typically caused by being offline, they are retried sooner, but not on every live reload
     */
    private static final Duration FAILED_CHECK_TTL = Duration.ofMinutes(5);
    private static final int MAX_LOG_LINES = 300;
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[;\\d]*m");

    /**
     * The result of the last check. Resolving the recommended catalog involves the extension registry, so the result
     * is kept across live reloads instead of being recomputed every time the page is opened.
     */
    private static volatile CachedCheck lastCheck;

    private record CachedCheck(String key, long timestamp, ProjectUpdateCheck check, ExtensionCatalog targetCatalog,
            Map<String, Object> report, Duration ttl) {

        boolean isValid(String key) {
            return this.key.equals(key) && System.currentTimeMillis() - timestamp < ttl.toMillis();
        }
    }

    @BuildStep(onlyIf = IsLocalDevelopment.class)
    void createBuildTimeActions(BuildProducer<BuildTimeActionBuildItem> buildTimeActionProducer,
            LaunchModeBuildItem launchMode, CurateOutcomeBuildItem curateOutcome, DevUIConfig config) {
        if (!isLocal(launchMode)) {
            return;
        }
        final ApplicationModel appModel = curateOutcome.getApplicationModel();
        BuildTimeActionBuildItem actions = new BuildTimeActionBuildItem(NAMESPACE);

        actions.actionBuilder()
                .methodName("checkForUpdates")
                .description("Check if a newer Quarkus platform version or newer extension versions are available "
                        + "for the current project. Returns the current and recommended platform versions and the "
                        + "suggested BOM and extension updates.")
                .parameter("refresh", "true to ignore the cached result of a previous check", false)
                .function(params -> CompletableFuture.supplyAsync(() -> {
                    Map<String, Object> report = new LinkedHashMap<>(
                            check(appModel, Boolean.parseBoolean(params.get("refresh"))).report());
                    report.put("canApply", config.allowExtensionManagement());
                    return report;
                }))
                .enableMcpFunctionByDefault()
                .build();

        if (config.allowExtensionManagement()) {
            actions.actionBuilder()
                    .methodName("previewUpdate")
                    .description("Generate the update recipe for the recommended Quarkus version and run it with "
                            + "OpenRewrite in dry-run mode. Returns the resulting patch, nothing is changed in the project.")
                    .function(ignored -> CompletableFuture.supplyAsync(() -> previewUpdate(appModel)))
                    .enableMcpFunctionByDefault()
                    .build();

            actions.actionBuilder()
                    .methodName("applyUpdate")
                    .description("Apply the patch produced by the last update preview to the project. "
                            + "Dev mode restarts when build files change.")
                    .parameter("patchId", "the patchId returned by the preview whose patch is applied", false)
                    .function(params -> CompletableFuture.supplyAsync(() -> applyUpdate(params.get("patchId"))))
                    .build();
        }
        buildTimeActionProducer.produce(actions);
    }

    private static boolean isLocal(LaunchModeBuildItem launchMode) {
        return launchMode.getDevModeType().isPresent() && launchMode.getDevModeType().get() == DevModeType.LOCAL;
    }

    private CachedCheck check(ApplicationModel appModel, boolean refresh) {
        final String key = cacheKey(appModel);
        final CachedCheck cached = lastCheck;
        if (!refresh && cached != null && cached.isValid(key)) {
            return cached;
        }
        Map<String, Object> report = new LinkedHashMap<>();
        if (DEVELOPMENT_VERSION.equals(Version.getVersion())) {
            // A Quarkus development build is never "outdated", it must not be updated to the latest release
            report.put("status", "DEVELOPMENT_VERSION");
            report.put("updateAvailable", false);
            report.put("currentPlatformVersion", DEVELOPMENT_VERSION);
            final CachedCheck result = new CachedCheck(key, System.currentTimeMillis(), null, null, report,
                    CHECK_TTL);
            lastCheck = result;
            return result;
        }
        try {
            final QuarkusProject project = getQuarkusProject();
            final ExtensionCatalog targetCatalog = QuarkusProjectHelper.getCatalogResolver().resolveExtensionCatalog();
            final QuarkusCommandOutcome<ProjectUpdateCheck> outcome = new UpdateProject(project, silent())
                    .appModel(appModel)
                    .targetCatalog(targetCatalog)
                    .checkOnly(true)
                    .execute();
            final ProjectUpdateCheck check = outcome.getResult();
            toReport(check, project, report);
            final CachedCheck result = new CachedCheck(key, System.currentTimeMillis(), check, targetCatalog, report,
                    CHECK_TTL);
            lastCheck = result;
            return result;
        } catch (Exception e) {
            log.debug("Unable to check for project updates", e);
            report.put("status", "UNAVAILABLE");
            report.put("message", "Unable to check for updates: " + rootMessage(e));
            final CachedCheck result = new CachedCheck(key, System.currentTimeMillis(), null, null, report,
                    FAILED_CHECK_TTL);
            lastCheck = result;
            return result;
        }
    }

    private static String cacheKey(ApplicationModel appModel) {
        return appModel.getAppArtifact().toCompactCoords() + appModel.getPlatforms().getImportedPlatformBoms();
    }

    private static void toReport(ProjectUpdateCheck check, QuarkusProject project, Map<String, Object> report) {
        report.put("status", check.getStatus().name());
        report.put("updateAvailable", check.isUpdateAvailable());
        if (check.getCurrentQuarkusPlatformBom() != null) {
            report.put("currentPlatformBom", check.getCurrentQuarkusPlatformBom().toCompactCoords());
            report.put("currentPlatformVersion", check.getCurrentQuarkusPlatformBom().getVersion());
        }
        if (check.getRecommendedQuarkusPlatformBom() != null) {
            report.put("recommendedPlatformVersion", check.getRecommendedQuarkusPlatformBom().getVersion());
        }
        if (project.getJavaVersion().isPresent()) {
            report.put("projectJavaVersion", project.getJavaVersion().getAsInt());
        }
        final ProjectPlatformUpdateInfo platform = check.getPlatformUpdateInfo();
        if (platform == null) {
            return;
        }
        List<Map<String, String>> bomUpdates = new ArrayList<>();
        for (PlatformInfo i : platform.getImportVersionUpdates()) {
            bomUpdates.add(change("~", i.getImported().getKey().toGacString(), i.getImported().getVersion(),
                    i.getRecommendedVersion()));
        }
        if (platform.isImportsToBeRemoved()) {
            for (PlatformInfo i : platform.getPlatformImports().values()) {
                if (i.getRecommended() == null) {
                    bomUpdates.add(change("-", i.getImported().getKey().toGacString(), i.getImported().getVersion(), null));
                }
            }
        }
        for (PlatformInfo i : platform.getNewImports()) {
            bomUpdates.add(change("+", i.getRecommended().getKey().toGacString(), null, i.getRecommendedVersion()));
        }
        report.put("bomUpdates", bomUpdates);

        List<Map<String, String>> extensionUpdates = new ArrayList<>();
        for (ExtensionUpdateInfo e : check.getRecommendedExtensionUpdates()) {
            final String current = e.getCurrentDep().getArtifact().getKey().toGacString();
            Map<String, String> u;
            if (e.hasKeyChanged()) {
                u = change("~", current, e.getCurrentDep().getVersion(), e.getRecommendedDependency().getVersion());
                u.put("newArtifact", e.getRecommendedDependency().getArtifact().getKey().toGacString());
            } else {
                switch (e.getVersionUpdateType()) {
                    case PLATFORM_MANAGED -> u = change("=", current, null, null);
                    case RECOMMEND_PLATFORM_MANAGED -> u = change("-", current, e.getCurrentDep().getVersion(), "managed");
                    case ADD_VERSION -> u = change("+", current, "managed", e.getRecommendedDependency().getVersion());
                    default -> u = change("~", current, e.getCurrentDep().getVersion(),
                            e.getRecommendedDependency().getVersion());
                }
            }
            u.put("type", e.getVersionUpdateType().name());
            u.put("provider", e.getCurrentDep().getProviderKey());
            extensionUpdates.add(u);
        }
        report.put("extensionUpdates", extensionUpdates);
        check.getExtensionsUpdateInfo().getMinJavaVersion().ifPresent(v -> report.put("minJavaVersion", v));
    }

    private static Map<String, String> change(String op, String artifact, String from, String to) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("op", op);
        m.put("artifact", artifact);
        if (from != null) {
            m.put("from", from);
        }
        if (to != null) {
            m.put("to", to);
        }
        return m;
    }

    private Map<String, Object> previewUpdate(ApplicationModel appModel) {
        Map<String, Object> result = new LinkedHashMap<>();
        final CachedCheck checked = check(appModel, false);
        if (checked.check() == null || !checked.check().isUpdateAvailable()) {
            result.put("success", false);
            result.put("message", "There is no update to preview");
            return result;
        }
        final StringBuilder output = new StringBuilder();
        try {
            final QuarkusProject project = getQuarkusProject();
            final Path patchFile = patchFile(project);
            Files.deleteIfExists(patchFile);
            Files.deleteIfExists(rewriteDir(project).resolve("rewrite.log"));
            final QuarkusCommandOutcome<?> outcome = new UpdateProject(project, capturing(output))
                    .appModel(appModel)
                    .targetCatalog(checked.targetCatalog())
                    .rewrite(true)
                    .rewriteDryRun(true)
                    .execute();
            final boolean hasPatch = Files.isRegularFile(patchFile);
            result.put("success", outcome.isSuccess());
            if (!outcome.isSuccess()) {
                result.put("message", outcome.getMessage());
            } else if (!hasPatch) {
                result.put("message", "OpenRewrite did not produce any change");
            }
            if (hasPatch) {
                final byte[] patch = Files.readAllBytes(patchFile);
                result.put("patch", new String(patch, StandardCharsets.UTF_8));
                result.put("patchId", patchId(patch));
            }
        } catch (Exception e) {
            log.debug("Unable to preview the project update", e);
            result.put("success", false);
            result.put("message", rootMessage(e));
        }
        result.put("output", ANSI.matcher(output).replaceAll(""));
        result.put("rewriteLog", tail(rewriteLogOrNull()));
        return result;
    }

    private Map<String, Object> applyUpdate(String expectedPatchId) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            final QuarkusProject project = getQuarkusProject();
            final Path patchFile = patchFile(project);
            if (expectedPatchId == null || expectedPatchId.isBlank() || !Files.isRegularFile(patchFile)) {
                result.put("success", false);
                result.put("message", "Preview the update first");
                return result;
            }
            final byte[] patchBytes = Files.readAllBytes(patchFile);
            if (!expectedPatchId.equals(patchId(patchBytes))) {
                // e.g. left over from a `quarkus update --dry-run`, or replaced by another preview in the meantime
                result.put("success", false);
                result.put("message",
                        "The patch is not the one that was previewed. Nothing was changed, preview the update again.");
                return result;
            }
            final String patch = new String(patchBytes, StandardCharsets.ISO_8859_1);
            final List<String> changed = UnifiedDiff.apply(project.getProjectDirPath(), patch);
            // the patch is applied, it must not be applied twice
            Files.move(patchFile, patchFile.resolveSibling("rewrite.patch.applied"),
                    StandardCopyOption.REPLACE_EXISTING);
            lastCheck = null;
            log.infof("Applied the Quarkus update to %d file(s): %s", changed.size(), changed);
            result.put("success", true);
            result.put("changedFiles", changed);
        } catch (UnifiedDiff.PatchException e) {
            result.put("success", false);
            result.put("message", e.getMessage() + ". Nothing was changed, preview the update again.");
        } catch (Exception e) {
            log.warn("Unable to apply the project update", e);
            result.put("success", false);
            result.put("message", rootMessage(e));
        }
        return result;
    }

    private String rewriteLogOrNull() {
        try {
            final Path logFile = rewriteDir(getQuarkusProject()).resolve("rewrite.log");
            return Files.isRegularFile(logFile) ? ANSI.matcher(Files.readString(logFile)).replaceAll("") : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String tail(String text) {
        if (text == null) {
            return null;
        }
        final String[] lines = text.split("\n");
        if (lines.length <= MAX_LOG_LINES) {
            return text;
        }
        return "[...]\n" + String.join("\n", List.of(lines).subList(lines.length - MAX_LOG_LINES, lines.length));
    }

    private static Path patchFile(QuarkusProject project) {
        return QuarkusUpdateCommand.getDryRunPatchFile(project.getBuildTool(), project.getProjectDirPath());
    }

    private static String patchId(byte[] patch) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(patch));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path rewriteDir(QuarkusProject project) {
        return project.getProjectDirPath().resolve(project.getBuildTool().getBuildDirectory()).resolve("rewrite");
    }

    private static QuarkusProject getQuarkusProject() {
        Path projectRoot;
        String gradlePath = System.getProperty("gradle.project.path");
        if (gradlePath != null) {
            projectRoot = Path.of(gradlePath);
        } else {
            projectRoot = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        }
        return QuarkusProjectHelper.getCachedProject(projectRoot);
    }

    private static MessageWriter silent() {
        return capturing(new StringBuilder());
    }

    private static MessageWriter capturing(StringBuilder sb) {
        return new MessageWriter() {
            @Override
            public void info(String msg) {
                sb.append(msg).append('\n');
            }

            @Override
            public void error(String msg) {
                sb.append("[ERROR] ").append(msg).append('\n');
            }

            @Override
            public boolean isDebugEnabled() {
                return false;
            }

            @Override
            public void debug(String msg) {
            }

            @Override
            public void warn(String msg) {
                sb.append("[WARN] ").append(msg).append('\n');
            }
        };
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getMessage() != null ? root.getMessage() : root.toString();
    }
}
