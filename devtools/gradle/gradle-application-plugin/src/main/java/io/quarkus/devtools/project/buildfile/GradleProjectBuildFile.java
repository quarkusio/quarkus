package io.quarkus.devtools.project.buildfile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ModuleDependency;
import org.gradle.api.attributes.Category;
import org.gradle.api.plugins.JavaPlugin;

import io.quarkus.bootstrap.BootstrapConstants;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.registry.catalog.ExtensionCatalog;
import io.quarkus.registry.util.PlatformArtifacts;

public abstract class GradleProjectBuildFile extends AbstractGradleBuildFile {

    private final Project project;

    public GradleProjectBuildFile(Project project, ExtensionCatalog catalog) {
        super(project.getProjectDir().toPath(), catalog,
                project.getParent() != null ? project.getRootProject().getProjectDir().toPath()
                        : project.getProjectDir().toPath());
        this.project = project;
    }

    @Override
    protected List<ArtifactCoords> getDependencies() throws IOException {

        final List<Dependency> boms = boms();

        final List<ArtifactCoords> coords = new ArrayList<>();
        boms.forEach(d -> {
            coords.add(ArtifactCoords.pom(d.getGroup(), d.getName(), d.getVersion()));
        });
        // testImplementation extends implementation (and api), so its full dependency set covers
        // extensions declared for main code as well as those declared for tests only, without duplicates
        project.getConfigurations()
                .getByName(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME).getAllDependencies().forEach(d -> {
                    if (!(d instanceof ModuleDependency)) {
                        return;
                    }
                    final ModuleDependency module = (ModuleDependency) d;
                    coords.add(ArtifactCoords.jar(module.getGroup(), module.getName(), module.getVersion()));
                    // why is the following code does not return any artifact?
                    //module.getArtifacts().forEach(a -> {
                    //    coords.add(new ArtifactCoords(module.getGroup(), module.getName(), a.getClassifier(),
                    //            a.getExtension(), module.getVersion()));
                    //});
                });
        return coords;
    }

    @Override
    protected void addAnnotationProcessors(Collection<ArtifactCoords> processors, Collection<ArtifactCoords> platforms) {
        Set<ArtifactKey> declared = new HashSet<>();
        project.getConfigurations().getByName(JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME).getAllDependencies()
                .forEach(d -> declared.add(ArtifactKey.ga(d.getGroup(), d.getName())));

        StringBuilder additions = new StringBuilder();
        for (ArtifactCoords platform : platforms) {
            if (declared.add(ArtifactKey.ga(platform.getGroupId(), platform.getArtifactId()))) {
                appendAnnotationProcessor(additions, toBomImportCoords(platform));
            }
        }
        for (ArtifactCoords processor : processors) {
            if (declared.add(ArtifactKey.ga(processor.getGroupId(), processor.getArtifactId()))) {
                appendAnnotationProcessor(additions, processor);
            }
        }
        if (!additions.isEmpty()) {
            addDependencyInModel(getModel(), additions.toString());
        }
    }

    private void appendAnnotationProcessor(StringBuilder additions, ArtifactCoords coords) {
        boolean kotlin = getBuildTool() == BuildTool.GRADLE_KOTLIN_DSL;
        String dependency = createDependencyCoordinatesString(coords, false, kotlin || containsProperty(coords) ? '"' : '\'');
        additions.append(String.format(kotlin ? "    annotationProcessor(%s)%n" : "    annotationProcessor %s%n", dependency));
    }

    @Override
    public String getProperty(String name) {
        final Object o = project.getProperties().get(name);
        return o == null ? null : o.toString();
    }

    protected ArtifactCoords toBomImportCoords(ArtifactCoords rawBomCoords) {
        if (rawBomCoords.getGroupId().equals(getProperty("quarkusPlatformGroupId"))
                && rawBomCoords.getVersion().equals(getProperty("quarkusPlatformVersion"))) {
            return ArtifactCoords.pom("${quarkusPlatformGroupId}",
                    rawBomCoords.getArtifactId().equals(getProperty("quarkusPlatformArtifactId"))
                            ? "${quarkusPlatformArtifactId}"
                            : rawBomCoords.getArtifactId(),
                    "${quarkusPlatformVersion}");
        }
        return rawBomCoords;
    }

    private List<Dependency> boms() {
        final List<Dependency> boms = new ArrayList<>();
        // collect enforced platforms
        final Configuration impl = project.getConfigurations()
                .getByName(JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME);
        for (Dependency d : impl.getAllDependencies()) {
            if (!(d instanceof ModuleDependency)) {
                continue;
            }
            final ModuleDependency module = (ModuleDependency) d;
            final Category category = module.getAttributes().getAttribute(Category.CATEGORY_ATTRIBUTE);
            if (category != null && (Category.ENFORCED_PLATFORM.equals(category.getName())
                    || Category.REGULAR_PLATFORM.equals(category.getName()))) {
                boms.add(d);
            }
        }
        return boms;
    }

    @Override
    public List<ArtifactCoords> getInstalledPlatforms() throws IOException {
        final List<Dependency> bomDeps = boms();
        if (bomDeps.isEmpty()) {
            return Collections.emptyList();
        }
        final Configuration boms = project.getConfigurations()
                .detachedConfiguration(bomDeps.toArray(new org.gradle.api.artifacts.Dependency[0]));
        final List<ArtifactCoords> platforms = new ArrayList<>();
        boms.getResolutionStrategy().eachDependency(d -> {
            if (!d.getTarget().getName().endsWith(BootstrapConstants.PLATFORM_DESCRIPTOR_ARTIFACT_ID_SUFFIX)) {
                return;
            }
            final ArtifactCoords platform = ArtifactCoords.pom(d.getTarget().getGroup(),
                    PlatformArtifacts.ensureBomArtifactId(d.getTarget().getName()), d.getTarget().getVersion());
            platforms.add(platform);
        });
        boms.getResolvedConfiguration();
        return platforms;
    }
}
