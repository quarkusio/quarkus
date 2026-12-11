package io.quarkus.devtools.codestarts.extension;

import static io.quarkus.devtools.codestarts.CodestartResourceLoader.loadCodestartsFromResources;
import static io.quarkus.devtools.project.CodestartResourceLoadersBuilder.codestartLoadersBuilder;
import static io.quarkus.devtools.project.CodestartResourceLoadersBuilder.getCodestartResourceLoaders;
import static io.quarkus.devtools.project.CodestartResourceLoadersBuilder.getDefaultBaseCodestartsArtifactCoords;
import static io.quarkus.platform.catalog.processor.CatalogProcessor.getCodestartArtifacts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.eclipse.aether.artifact.Artifact;

import io.quarkus.bootstrap.resolver.maven.BootstrapMavenException;
import io.quarkus.bootstrap.resolver.maven.MavenArtifactResolver;
import io.quarkus.bootstrap.util.DependencyUtils;
import io.quarkus.devtools.codestarts.Codestart;
import io.quarkus.devtools.codestarts.DataKey;
import io.quarkus.devtools.codestarts.core.GenericCodestartCatalog;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.QuarkusProjectHelper;
import io.quarkus.platform.descriptor.loader.json.ResourceLoader;
import io.quarkus.registry.catalog.ExtensionCatalog;

public final class QuarkusExtensionCodestartCatalog extends GenericCodestartCatalog<QuarkusExtensionCodestartProjectInput> {

    public static final String QUARKUS_EXTENSION_CODESTARTS_DIR = "codestarts/quarkus-extension";

    private QuarkusExtensionCodestartCatalog(Collection<Codestart> codestarts) {
        super(codestarts);
    }

    public enum QuarkusExtensionData implements DataKey {
        NAMESPACE_ID("namespace.id"),
        NAMESPACE_NAME("namespace.name"),
        EXTENSION_ID("extension.id"),
        EXTENSION_NAME("extension.name"),
        EXTENSION_FULL_NAME("extension.full-name"),
        EXTENSION_DESCRIPTION("extension.description"),
        EXTENSION_GUIDE("extension.guide"),
        GROUP_ID("group-id"),
        VERSION("version"),
        PACKAGE_NAME("package-name"),
        CLASS_NAME_BASE("class-name-base"),
        MAVEN_SUREFIRE_PLUGIN_VERSION("maven.surefire-plugin.version"),
        QUARKUS_VERSION("quarkus.version"),
        QUARKUS_BOM_GROUP_ID("quarkus.bom.group-id"),
        QUARKUS_BOM_ARTIFACT_ID("quarkus.bom.artifact-id"),
        QUARKUS_BOM_VERSION("quarkus.bom.version"),
        JAVA_VERSION("java.version"),
        PROPERTIES_FROM_PARENT("properties.from-parent"),
        IN_QUARKUS_CORE("in-quarkus-core"),
        PARENT_GROUP_ID("parent.group-id"),
        PARENT_ARTIFACT_ID("parent.artifact-id"),
        PARENT_VERSION("parent.version"),
        PARENT_RELATIVE_PATH("parent.relative-path"),
        IT_PARENT_GROUP_ID("it-parent.group-id"),
        IT_PARENT_ARTIFACT_ID("it-parent.artifact-id"),
        IT_PARENT_VERSION("it-parent.version"),
        IT_PARENT_RELATIVE_PATH("it-parent.relative-path"),
        MAVEN_QUARKUS_EXTENSION_PLUGIN("maven.quarkus-extension-plugin"),
        MAVEN_COMPILER_PLUGIN_VERSION("maven.compiler-plugin-version"),
        HAS_DOCS_MODULE("has-docs-module"),
        HAS_INTEGRATION_TESTS_MODULE("has-integration-tests-module");

        private final String key;

        QuarkusExtensionData(String key) {
            this.key = key;
        }

        @Override
        public String key() {
            return key;
        }
    }

    public enum Code implements DataKey {
        EXTENSION_BASE,
        QUARKIVERSE,
        DEVMODE_TEST,
        INTEGRATION_TESTS,
        UNIT_TEST,
        EXTENSION_CODESTART
    }

    public enum Tooling implements DataKey {
        GIT
    }

    public static QuarkusExtensionCodestartCatalog fromBaseCodestartsResources(MessageWriter log)
            throws IOException {
        final Map<String, Codestart> codestarts = loadCodestartsFromResources(getCodestartResourceLoaders(log),
                QUARKUS_EXTENSION_CODESTARTS_DIR);
        return new QuarkusExtensionCodestartCatalog(codestarts.values());
    }

    /**
     * Creates a catalog using the extension codestarts of the target platform, like {@code create app} does.
     * <p>
     * The extension templates are loaded from the base codestarts artifact matching the Quarkus core version of the
     * given catalog, so that the generated project matches the targeted stream even when these tools are older.
     * If that artifact can't be resolved, the bundled base codestarts are used instead.
     *
     * @param catalog the extension catalog of the target platform
     * @param log the message writer
     * @return the extension codestart catalog
     * @throws IOException if the codestarts can't be loaded
     */
    public static QuarkusExtensionCodestartCatalog fromExtensionsCatalog(ExtensionCatalog catalog, MessageWriter log)
            throws IOException {
        return fromExtensionsCatalog(catalog, QuarkusProjectHelper.artifactResolver(), log);
    }

    /**
     * Creates a catalog using the extension codestarts of the target platform, like {@code create app} does.
     *
     * @param catalog the extension catalog of the target platform
     * @param artifactResolver the artifact resolver used to resolve the codestart artifacts
     * @param log the message writer
     * @return the extension codestart catalog
     * @throws IOException if the codestarts can't be loaded
     * @see #fromExtensionsCatalog(ExtensionCatalog, MessageWriter)
     */
    public static QuarkusExtensionCodestartCatalog fromExtensionsCatalog(ExtensionCatalog catalog,
            MavenArtifactResolver artifactResolver, MessageWriter log) throws IOException {
        final String baseCodestartsArtifactCoords = selectBaseCodestartsArtifactCoords(
                getDefaultBaseCodestartsArtifactCoords(),
                catalog.getQuarkusCoreVersion(),
                coords -> isResolvable(artifactResolver, coords),
                log);
        final List<ResourceLoader> loaders = codestartLoadersBuilder(log)
                .artifactResolver(artifactResolver)
                .baseCodestartsArtifactCoords(baseCodestartsArtifactCoords)
                .addExtraCodestartsArtifactCoords(getCodestartArtifacts(catalog))
                .build();
        final Map<String, Codestart> codestarts = loadCodestartsFromResources(loaders, QUARKUS_EXTENSION_CODESTARTS_DIR);
        return new QuarkusExtensionCodestartCatalog(codestarts.values());
    }

    /**
     * Selects the base codestarts artifact providing the extension templates for the target Quarkus version.
     *
     * @param bundledCoords the coordinates of the base codestarts artifact bundled with these tools
     * @param targetQuarkusVersion the Quarkus core version targeted by the new extension, may be null
     * @param resolvable tests whether the given artifact coordinates can be resolved
     * @param log the message writer
     * @return the coordinates of the base codestarts artifact to use
     */
    static String selectBaseCodestartsArtifactCoords(String bundledCoords, String targetQuarkusVersion,
            Predicate<String> resolvable, MessageWriter log) {
        final Artifact bundled = DependencyUtils.toArtifact(bundledCoords);
        if (targetQuarkusVersion == null || targetQuarkusVersion.isBlank()
                || targetQuarkusVersion.equals(bundled.getVersion())) {
            return bundledCoords;
        }
        final String targetCoords = bundled.getGroupId() + ":" + bundled.getArtifactId() + ":" + targetQuarkusVersion;
        if (resolvable.test(targetCoords)) {
            log.debug("Using the extension codestarts from %s", targetCoords);
            return targetCoords;
        }
        final Integer targetMajor = getMajorVersion(targetQuarkusVersion);
        final Integer bundledMajor = getMajorVersion(bundled.getVersion());
        if (targetMajor != null && bundledMajor != null && targetMajor > bundledMajor) {
            log.warn("Unable to resolve the extension codestarts for Quarkus %s (%s), falling back to the ones bundled "
                    + "with these tools (Quarkus %s). The generated project may not build: please update your tools "
                    + "to Quarkus %s or newer.",
                    targetQuarkusVersion, targetCoords, bundled.getVersion(), targetMajor);
        } else {
            log.debug("Unable to resolve %s, falling back to the bundled extension codestarts from %s", targetCoords,
                    bundledCoords);
        }
        return bundledCoords;
    }

    private static boolean isResolvable(MavenArtifactResolver artifactResolver, String coords) {
        try {
            artifactResolver.resolve(DependencyUtils.toArtifact(coords));
            return true;
        } catch (BootstrapMavenException e) {
            return false;
        }
    }

    private static Integer getMajorVersion(String version) {
        int i = 0;
        while (i < version.length() && Character.isDigit(version.charAt(i))) {
            i++;
        }
        if (i == 0) {
            return null;
        }
        try {
            return Integer.parseInt(version.substring(0, i));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    protected Collection<Codestart> select(QuarkusExtensionCodestartProjectInput projectInput) {
        projectInput.getSelection().addNames(getCodestarts(projectInput));
        return super.select(projectInput);
    }

    private List<String> getCodestarts(QuarkusExtensionCodestartProjectInput projectInput) {
        final List<String> codestarts = new ArrayList<>();
        codestarts.add(Code.EXTENSION_BASE.key());
        if (!projectInput.withoutDevModeTest()) {
            codestarts.add(Code.DEVMODE_TEST.key());
        }
        if (!projectInput.withoutIntegrationTests()) {
            codestarts.add(Code.INTEGRATION_TESTS.key());
        }
        if (!projectInput.withoutUnitTest()) {
            codestarts.add(Code.UNIT_TEST.key());
        }
        return codestarts;
    }

}
