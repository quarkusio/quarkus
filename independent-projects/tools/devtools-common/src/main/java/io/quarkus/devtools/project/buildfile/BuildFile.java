package io.quarkus.devtools.project.buildfile;

import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toList;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import io.quarkus.devtools.project.extensions.ExtensionInstallPlan;
import io.quarkus.devtools.project.extensions.ExtensionManager;
import io.quarkus.devtools.project.extensions.ExtensionScope;
import io.quarkus.devtools.project.extensions.Extensions;
import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.platform.catalog.processor.ExtensionProcessor;
import io.quarkus.registry.catalog.Extension;
import io.quarkus.registry.catalog.ExtensionCatalog;

public abstract class BuildFile implements ExtensionManager {

    private final Path projectDirPath;
    private final ExtensionCatalog catalog;

    public BuildFile(final Path projectDirPath, ExtensionCatalog catalog) {
        this.projectDirPath = requireNonNull(projectDirPath, "projectPath is required");
        this.catalog = requireNonNull(catalog, "catalog is required");
    }

    @Override
    public final InstallResult install(Collection<ArtifactCoords> coords) throws IOException {
        final ExtensionInstallPlan.Builder builder = ExtensionInstallPlan.builder();
        for (ArtifactCoords coord : coords) {
            if ("pom".equals(coord.getType())) {
                builder.addPlatform(coord);
            } else if (coord.getVersion() == null) {
                builder.addManagedExtension(coord);
            } else {
                builder.addIndependentExtension(coord);
            }
        }
        return install(builder.build());
    }

    @Override
    public InstallResult install(ExtensionInstallPlan plan) throws IOException {
        this.refreshData();
        List<ArtifactCoords> installedManagedExtensions = new ArrayList<>();
        List<ArtifactCoords> installedIndependentExtensions = new ArrayList<>();
        List<ArtifactCoords> installedPlatforms = new ArrayList<>();
        final Set<ArtifactKey> alreadyInstalled = alreadyInstalled(plan.toCollection());
        for (ArtifactCoords platform : withoutAlreadyInstalled(alreadyInstalled, plan.getPlatforms())) {
            if (importBom(platform)) {
                installedPlatforms.add(platform);
            }
        }
        for (ArtifactCoords managedExtension : withoutAlreadyInstalled(alreadyInstalled, plan.getManagedExtensions())) {
            if (addDependency(managedExtension, true, plan.getScope(managedExtension))) {
                installedManagedExtensions.add(managedExtension);
            }
        }
        for (ArtifactCoords independentExtension : withoutAlreadyInstalled(alreadyInstalled, plan.getIndependentExtensions())) {
            if (addDependency(independentExtension, false, plan.getScope(independentExtension))) {
                installedIndependentExtensions.add(independentExtension);
            }
        }
        configureAnnotationProcessors(plan, installedManagedExtensions);
        writeToDisk();
        return new InstallResult(installedPlatforms, installedManagedExtensions, installedIndependentExtensions,
                alreadyInstalled);
    }

    private void configureAnnotationProcessors(ExtensionInstallPlan plan, List<ArtifactCoords> installed) throws IOException {
        Set<ArtifactCoords> processors = new LinkedHashSet<>();
        Set<ArtifactCoords> platforms = new LinkedHashSet<>();
        for (ArtifactCoords coords : installed) {
            if (plan.getScope(coords) == ExtensionScope.TEST) {
                continue;
            }
            Extension extension = Extensions.findInList(catalog.getExtensions(), coords.getKey()).orElse(null);
            if (extension == null) {
                continue;
            }
            List<ArtifactCoords> required = ExtensionProcessor.getAnnotationProcessors(extension);
            if (required.isEmpty()) {
                continue;
            }
            for (var origin : extension.getOrigins()) {
                if (origin.isPlatform() && (plan.getPlatforms().contains(origin.getBom())
                        || getInstalledPlatforms().contains(origin.getBom()))) {
                    processors.addAll(required);
                    platforms.add(origin.getBom());
                    break;
                }
            }
        }
        if (!processors.isEmpty()) {
            addAnnotationProcessors(processors, platforms);
        }
    }

    protected void addAnnotationProcessors(Collection<ArtifactCoords> processors, Collection<ArtifactCoords> platforms) {
    }

    @Override
    public final Collection<ArtifactCoords> getInstalled() throws IOException {
        if (catalog == null) {
            return Collections.emptyList();
        }
        this.refreshData();
        final Set<ArtifactKey> catalogKeys = catalog.getExtensions().stream().map(e -> e.getArtifact().getKey())
                .collect(Collectors.toSet());
        return getDependencies().stream()
                .filter(d -> catalogKeys.contains(d.getKey()))
                .collect(toList());
    }

    @Override
    public final UninstallResult uninstall(Collection<ArtifactKey> keys) throws IOException {
        this.refreshData();
        final Set<ArtifactKey> existingKeys = getDependenciesKeys();
        final List<ArtifactKey> uninstalled = keys.stream()
                .distinct()
                .filter(existingKeys::contains)
                .filter(k -> {
                    try {
                        removeDependency(k);
                        return true;
                    } catch (IOException ex) {
                        throw new UncheckedIOException(ex);
                    }
                }).collect(toList());
        this.writeToDisk();
        return new UninstallResult(uninstalled);
    }

    private Set<ArtifactKey> alreadyInstalled(Collection<ArtifactCoords> extensions) throws IOException {
        final Set<ArtifactKey> existingKeys = getDependenciesKeys();
        return extensions.stream()
                .distinct()
                .filter(a -> existingKeys.contains(a.getKey()))
                .map(ArtifactCoords::getKey)
                .collect(Collectors.toSet());
    }

    private Collection<ArtifactCoords> withoutAlreadyInstalled(Set<ArtifactKey> existingKeys,
            Collection<ArtifactCoords> extensions) {
        return extensions.stream()
                .distinct()
                .filter(a -> !existingKeys.contains(a.getKey()))
                .collect(toList());
    }

    protected abstract boolean importBom(ArtifactCoords coords);

    /**
     * Adds a dependency available in the launch modes described by {@code scope}.
     *
     * @param coords the dependency to add
     * @param managed whether the dependency version is managed by an imported platform
     * @param scope the launch modes the dependency should be available in
     * @return true if the dependency was added, false if it was already present
     */
    protected abstract boolean addDependency(ArtifactCoords coords, boolean managed, ExtensionScope scope);

    protected abstract void removeDependency(ArtifactKey key) throws IOException;

    protected abstract List<ArtifactCoords> getDependencies() throws IOException;

    protected abstract void writeToDisk() throws IOException;

    protected abstract String getProperty(String propertyName) throws IOException;

    protected abstract void refreshData();

    protected Path getProjectDirPath() {
        return projectDirPath;
    }

    protected boolean hasProjectFile(final String fileName) throws IOException {
        final Path filePath = projectDirPath.resolve(fileName);
        return Files.exists(filePath);
    }

    protected byte[] readProjectFile(final String fileName) throws IOException {
        final Path filePath = projectDirPath.resolve(fileName);
        return Files.readAllBytes(filePath);
    }

    protected void writeToProjectFile(final String fileName, final byte[] content) throws IOException {
        Files.write(projectDirPath.resolve(fileName), content);
    }

    protected void writeToProjectFile(final String fileName, final String content) throws IOException {
        Files.writeString(projectDirPath.resolve(fileName), content);
    }

    private Set<ArtifactKey> getDependenciesKeys() throws IOException {
        return getDependencies().stream().map(ArtifactCoords::getKey).collect(Collectors.toSet());
    }

    public static boolean isDefinedInRegistry(Collection<Extension> registry, final ArtifactKey key) {
        return Extensions.findInList(registry, key).isPresent();
    }
}
