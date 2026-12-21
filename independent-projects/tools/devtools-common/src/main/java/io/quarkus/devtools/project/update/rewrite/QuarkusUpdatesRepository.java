package io.quarkus.devtools.project.update.rewrite;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.maven.artifact.versioning.ComparableVersion;
import org.eclipse.aether.artifact.Artifact;

import io.quarkus.bootstrap.resolver.maven.BootstrapMavenException;
import io.quarkus.bootstrap.resolver.maven.MavenArtifactResolver;
import io.quarkus.bootstrap.util.DependencyUtils;
import io.quarkus.devtools.messagewriter.MessageFormatter;
import io.quarkus.devtools.messagewriter.MessageWriter;
import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.update.ExtensionUpdateInfo;
import io.quarkus.platform.descriptor.loader.json.ResourceLoader;
import io.quarkus.platform.descriptor.loader.json.ResourceLoaders;

public final class QuarkusUpdatesRepository {

    private QuarkusUpdatesRepository() {
    }

    private static final String QUARKUS_UPDATE_RECIPES_GA = "io.quarkus:quarkus-update-recipes";
    private static final Pattern VERSION_EXTRACTION_PATTERN = Pattern.compile("[.][^.]+$");

    public static final String DEFAULT_UPDATE_RECIPES_VERSION = "LATEST";

    /**
     * Directory of the update recipes artifact containing the recipes applied automatically when updating a project,
     * selected by the versions the project is updated from and to.
     */
    private static final String UPDATES_LOCATION = "quarkus-updates";

    /**
     * Directory of the update recipes artifact containing the optional migrations, that are only applied when explicitly
     * requested. Migrations are organized per dependency, like the update recipes:
     * {@code quarkus-migrations/<groupId>/<artifactId>/<migration-id>.yaml}. They are in a separate directory so that
     * they are never picked up by the version based selection of the update recipes.
     */
    static final String MIGRATIONS_LOCATION = "quarkus-migrations";

    public static final String DEFAULT_MAVEN_REWRITE_PLUGIN_VERSION = "4.46.0";
    public static final String DEFAULT_GRADLE_REWRITE_PLUGIN_VERSION = "5.38.0";
    public static final String PROP_REWRITE_MAVEN_PLUGIN_VERSION = "rewrite-maven-plugin-version";
    public static final String PROP_REWRITE_GRADLE_PLUGIN_VERSION = "rewrite-gradle-plugin-version";

    public static FetchResult fetchRecipes(MessageWriter log, MavenArtifactResolver artifactResolver,
            BuildTool buildTool, String quarkusUpdateRecipes, String additionalUpdateRecipes, String currentVersion,
            String targetVersion, List<ExtensionUpdateInfo> topExtensionDependency) {

        List<String> gavs = recipeArtifactGavs(quarkusUpdateRecipes, additionalUpdateRecipes);

        List<String> artifacts = new ArrayList<>();
        List<String> recipes = new ArrayList<>();
        String propRewritePluginVersion = null;
        log.info("");

        for (String gav : gavs) {
            log.info("Resolving recipes from '%s':", gav.replace(":LATEST", ""));
            Map<String, VersionUpdate> recipeDirectoryNames = new LinkedHashMap<>();
            recipeDirectoryNames.put("core", new VersionUpdate(currentVersion, targetVersion));
            for (ExtensionUpdateInfo dep : topExtensionDependency) {
                recipeDirectoryNames.put(
                        toKey(dep),
                        new VersionUpdate(dep.getCurrentDep().getVersion(), dep.getRecommendedDependency().getVersion()));
            }

            try {
                final Artifact artifact = artifactResolver.resolve(DependencyUtils.toArtifact(gav)).getArtifact();
                String resolvedGAV = artifact.getGroupId() + ":" + artifact.getArtifactId() + ":" + artifact.getVersion();
                artifacts.add(resolvedGAV);
                final ResourceLoader resourceLoader = ResourceLoaders.resolveFileResourceLoader(
                        artifact.getFile());
                List<String> newRecipes = fetchUpdateRecipes(log, resourceLoader, UPDATES_LOCATION,
                        recipeDirectoryNames);
                recipes.addAll(newRecipes);
                final String pluginVersion = loadRewritePluginVersion(resourceLoader, buildTool);
                if (propRewritePluginVersion == null) {
                    propRewritePluginVersion = pluginVersion;
                } else if (!propRewritePluginVersion.equals(pluginVersion)) {
                    throw new RuntimeException(
                            "quarkus update artifacts require multiple rewrite plugin versions: " + propRewritePluginVersion
                                    + " and " + pluginVersion);
                }
                if (log.isDebugEnabled()) {
                    log.debug(String.format(
                            "=> %d specific recipe" + (recipes.size() != 1 ? "s" : "")
                                    + " found (compatible with OpenRewrite %s plugin version: %s)",
                            recipes.size(),
                            buildTool,
                            propRewritePluginVersion));
                } else {
                    log.info(String.format(
                            "=> %s specific recipe" + (recipes.size() != 1 ? "s" : "") + " found",
                            MessageFormatter.green(String.valueOf(recipes.size()))));
                }

            } catch (BootstrapMavenException e) {
                throw new RuntimeException("Failed to resolve artifact: " + gav, e);
            } catch (IOException e) {
                throw new RuntimeException("Failed to load recipes in artifact: " + gav, e);
            }
        }

        return new FetchResult(String.join(",", artifacts),
                recipes, propRewritePluginVersion);
    }

    private static List<String> recipeArtifactGavs(String quarkusUpdateRecipes, String additionalUpdateRecipes) {
        List<String> gavs = new ArrayList<>();

        gavs.add(quarkusUpdateRecipes.contains(":") ? quarkusUpdateRecipes
                : QUARKUS_UPDATE_RECIPES_GA + ":" + quarkusUpdateRecipes);

        if (additionalUpdateRecipes != null) {
            gavs.addAll(Arrays.stream(additionalUpdateRecipes.split(",")).map(String::strip).toList());
        }
        return gavs;
    }

    private static String loadRewritePluginVersion(ResourceLoader resourceLoader, BuildTool buildTool) throws IOException {
        final Properties props = resourceLoader.loadResourceAsPath(UPDATES_LOCATION + "/", p -> {
            final Properties properties = new Properties();
            final Path propPath = p.resolve("recipes.properties");
            if (Files.isRegularFile(propPath)) {
                try (final InputStream inStream = Files.newInputStream(propPath)) {
                    properties.load(inStream);
                }
            }
            return properties;
        });
        return getPropRewritePluginVersion(props, buildTool);
    }

    private static String getPropRewritePluginVersion(Properties props, BuildTool buildTool) {
        switch (buildTool) {
            case MAVEN:
                return Optional.ofNullable(props.getProperty(PROP_REWRITE_MAVEN_PLUGIN_VERSION))
                        .orElse(DEFAULT_MAVEN_REWRITE_PLUGIN_VERSION);
            case GRADLE:
            case GRADLE_KOTLIN_DSL:
                return Optional.ofNullable(props.getProperty(PROP_REWRITE_GRADLE_PLUGIN_VERSION))
                        .orElse(DEFAULT_GRADLE_REWRITE_PLUGIN_VERSION);
            default:
                throw new IllegalStateException("This build tool does not support update " + buildTool);
        }
    }

    /**
     * An optional migration: a set of recipes that is only applied when the user explicitly asks for it.
     *
     * @param id the id of the migration, which is the name of its file without the extension
     * @param displayName the display name of the entry point recipe of the migration, may be {@code null}
     * @param description the description of the entry point recipe of the migration, may be {@code null}
     * @param dependency the {@code groupId:artifactId} directory the migration is defined in: the migration is relevant
     *        to projects using a dependency that starts with it
     * @param recipeYaml the content of the migration file
     */
    public record Migration(String id, String displayName, String description, String dependency, String recipeYaml) {
    }

    /**
     * Lists the migrations available for a project, in all the recipe artifacts.
     *
     * @param projectDependencies the {@code groupId:artifactId} of the dependencies of the project
     */
    public static List<Migration> listMigrations(MavenArtifactResolver artifactResolver,
            String quarkusUpdateRecipes, String additionalUpdateRecipes, Collection<String> projectDependencies) {
        return resolveMigrations(artifactResolver, BuildTool.MAVEN, quarkusUpdateRecipes, additionalUpdateRecipes,
                projectDependencies).migrations();
    }

    /**
     * Fetches the requested migrations from the recipe artifacts.
     *
     * @param projectDependencies the {@code groupId:artifactId} of the dependencies of the project, only the migrations
     *        relevant to them can be requested
     * @param migrationIds the ids of the migrations to apply
     * @throws IllegalArgumentException if a requested migration does not exist or is not relevant to the project
     */
    public static FetchResult fetchMigrations(MessageWriter log, MavenArtifactResolver artifactResolver,
            BuildTool buildTool, String quarkusUpdateRecipes, String additionalUpdateRecipes,
            Collection<String> projectDependencies, List<String> migrationIds) {
        final MigrationsFetchResult available = resolveMigrations(artifactResolver, buildTool, quarkusUpdateRecipes,
                additionalUpdateRecipes, projectDependencies);
        final Map<String, Migration> byId = new LinkedHashMap<>();
        available.migrations().forEach(m -> byId.put(m.id(), m));

        final List<String> recipes = new ArrayList<>();
        for (String id : migrationIds) {
            final Migration migration = byId.get(id);
            if (migration == null) {
                throw new IllegalArgumentException("Unknown migration '" + id + "' for this project. "
                        + (byId.isEmpty() ? "No migration is available for this project."
                                : "Available migrations: " + String.join(", ", byId.keySet())));
            }
            if (!recipes.contains(migration.recipeYaml())) {
                log.info("* migration '%s' (%s)", migration.id(), migration.dependency().replace(':', '/'));
                recipes.add(migration.recipeYaml());
            }
        }
        return new FetchResult(available.recipesGavs(), recipes, available.rewritePluginVersion());
    }

    private record MigrationsFetchResult(List<Migration> migrations, String recipesGavs, String rewritePluginVersion) {
    }

    private static MigrationsFetchResult resolveMigrations(MavenArtifactResolver artifactResolver,
            BuildTool buildTool, String quarkusUpdateRecipes, String additionalUpdateRecipes,
            Collection<String> projectDependencies) {
        final List<String> artifacts = new ArrayList<>();
        final List<Migration> migrations = new ArrayList<>();
        String propRewritePluginVersion = null;
        for (String gav : recipeArtifactGavs(quarkusUpdateRecipes, additionalUpdateRecipes)) {
            try {
                final Artifact artifact = artifactResolver.resolve(DependencyUtils.toArtifact(gav)).getArtifact();
                artifacts.add(artifact.getGroupId() + ":" + artifact.getArtifactId() + ":" + artifact.getVersion());
                final ResourceLoader resourceLoader = ResourceLoaders.resolveFileResourceLoader(artifact.getFile());
                migrations.addAll(resourceLoader.loadResourceAsPath("",
                        root -> findMigrations(root.resolve(MIGRATIONS_LOCATION), projectDependencies)));
                final String pluginVersion = loadRewritePluginVersion(resourceLoader, buildTool);
                if (propRewritePluginVersion == null) {
                    propRewritePluginVersion = pluginVersion;
                } else if (!propRewritePluginVersion.equals(pluginVersion)) {
                    throw new RuntimeException(
                            "quarkus update artifacts require multiple rewrite plugin versions: " + propRewritePluginVersion
                                    + " and " + pluginVersion);
                }
            } catch (BootstrapMavenException e) {
                throw new RuntimeException("Failed to resolve artifact: " + gav, e);
            } catch (IOException e) {
                throw new RuntimeException("Failed to load migrations in artifact: " + gav, e);
            }
        }
        checkUniqueIds(migrations);
        return new MigrationsFetchResult(migrations, String.join(",", artifacts), propRewritePluginVersion);
    }

    static void checkUniqueIds(List<Migration> migrations) {
        final Map<String, Migration> ids = new HashMap<>();
        for (Migration m : migrations) {
            final Migration other = ids.put(m.id(), m);
            if (other != null) {
                throw new IllegalStateException("Migration '" + m.id() + "' is defined more than once: in "
                        + other.dependency() + " and " + m.dependency());
            }
        }
    }

    /**
     * Finds the migrations relevant to a project in a migrations directory. Returns an empty list if the directory
     * does not exist, which is the case in recipe artifacts that do not provide migrations.
     */
    static List<Migration> findMigrations(Path migrationsDir, Collection<String> projectDependencies) {
        if (!Files.isDirectory(migrationsDir)) {
            return List.of();
        }
        final List<Migration> migrations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(migrationsDir)) {
            final List<Path> migrationFiles = files.filter(Files::isRegularFile)
                    .filter(QuarkusUpdatesRepository::isMigrationFile)
                    .sorted()
                    .toList();
            for (Path file : migrationFiles) {
                final String dependency = toKey(migrationsDir.relativize(file.getParent()).toString());
                if (dependency.isEmpty()) {
                    throw new IllegalStateException("Migration " + file.getFileName()
                            + " must be in a <groupId>/<artifactId> directory of " + MIGRATIONS_LOCATION);
                }
                if (projectDependencies.stream().noneMatch(d -> d.startsWith(dependency))) {
                    continue;
                }
                migrations.add(readMigration(file, dependency));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Error while searching for migrations in " + migrationsDir, e);
        }
        return migrations;
    }

    private static boolean isMigrationFile(Path p) {
        return p.getFileName().toString().matches("^.+\\.ya?ml$");
    }

    private static Migration readMigration(Path file, String dependency) throws IOException {
        final String fileName = file.getFileName().toString();
        final String id = fileName.substring(0, fileName.lastIndexOf('.'));
        final String yaml = Files.readString(file);
        String displayName = null;
        String description = null;
        // the first recipe of the file is the entry point of the migration
        for (Object doc : QuarkusUpdateRecipeIO.readRecipesYaml(yaml)) {
            if (doc instanceof Map<?, ?> recipe && String.valueOf(recipe.get("type")).endsWith("/recipe")) {
                displayName = recipe.get("displayName") instanceof String s ? s : null;
                description = recipe.get("description") instanceof String s ? s.strip() : null;
                break;
            }
        }
        return new Migration(id, displayName, description, dependency, yaml);
    }

    private static boolean isRecipeFile(Path p) {
        return p.getFileName().toString()
                .matches("^\\d\\H+.ya?ml$");
    }

    public static class FetchResult {

        private final String recipesGAV;
        private final List<String> recipes;
        private final String rewritePluginVersion;

        public FetchResult(String recipesGAV, List<String> recipes, String rewritePluginVersion) {
            this.recipesGAV = recipesGAV;
            this.rewritePluginVersion = rewritePluginVersion;
            this.recipes = recipes;
        }

        public String getRecipesGAV() {
            return recipesGAV;
        }

        public List<String> getRecipes() {
            return recipes;
        }

        public String getRewritePluginVersion() {
            return rewritePluginVersion;
        }
    }

    static boolean shouldApplyRecipe(String recipeFileName, String currentVersion, String targetVersion) {
        String recipeVersion = VERSION_EXTRACTION_PATTERN.matcher(recipeFileName).replaceFirst("");
        final ComparableVersion recipeAVersion = new ComparableVersion(recipeVersion);
        final ComparableVersion currentAVersion = new ComparableVersion(currentVersion);
        final ComparableVersion targetAVersion = new ComparableVersion(targetVersion);
        return currentAVersion.compareTo(recipeAVersion) < 0 && targetAVersion.compareTo(recipeAVersion) >= 0;
    }

    static boolean shouldApplyRecipe(String recipeFileName, Set<VersionUpdate> versions) {
        return versions.stream().anyMatch(version -> shouldApplyRecipe(recipeFileName, version.from(), version.to()));
    }

    static List<String> fetchUpdateRecipes(MessageWriter log, ResourceLoader resourceLoader, String location,
            Map<String, VersionUpdate> recipeDirectoryNames) throws IOException {
        return resourceLoader.loadResourceAsPath(location,
                path -> findRecipeDirectories(path, recipeDirectoryNames)
                        .flatMap(d -> {
                            log.info("* matching recipes directory '%s' found:", d.relativeDir);
                            Set<VersionUpdate> versions = d.versions();
                            try (Stream<Path> recipePath = Files.list(path.resolve(d.relativeDir()))) {
                                final List<String> recipes = recipePath
                                        .filter(QuarkusUpdatesRepository::isRecipeFile)
                                        .filter(p -> shouldApplyRecipe(p.getFileName().toString(),
                                                versions))
                                        .sorted(RecipeVersionComparator.INSTANCE)
                                        .map(p -> {
                                            try {
                                                log.info("    - '%s' (%s)",
                                                        p.getFileName().toString(),
                                                        versions.stream().map(v -> v.from() + " -> " + v.to())
                                                                .collect(Collectors.joining(", ")));
                                                return new String(Files.readAllBytes(p));
                                            } catch (IOException e) {
                                                throw new RuntimeException("Error reading file: " + p,
                                                        e);
                                            }
                                        }).toList();
                                if (recipes.isEmpty()) {
                                    log.info("\t\t- no matching recipes.");
                                }
                                return recipes.stream();
                            } catch (IOException e) {
                                throw new RuntimeException("Error listing files in directory: " + d.relativeDir(), e);
                            }
                        }).toList());
    }

    record RecipeDirectory(String relativeDir, Set<VersionUpdate> versions) {
    }

    record VersionUpdate(String from, String to) {
    }

    private static Stream<RecipeDirectory> findRecipeDirectories(Path rootDir,
            Map<String, VersionUpdate> recipeDirectoryNames) {
        return findDirsWithRecipes(rootDir).stream()
                .map(d -> {
                    String relativeDir = rootDir.relativize(d).toString();
                    return resolveVersionsForRecipesDir(relativeDir, toKey(relativeDir), recipeDirectoryNames);
                })
                .filter(Optional::isPresent)
                .map(Optional::get);
    }

    public static Set<Path> findDirsWithRecipes(Path startDir) {
        try (var stream = Files.walk(startDir)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(QuarkusUpdatesRepository::isRecipeFile)
                    .map(Path::getParent)
                    .collect(Collectors.toSet()); // Ensures no duplicates
        } catch (IOException e) {
            throw new UncheckedIOException("Error while searching for recipe directories in " + startDir, e);
        }
    }

    private static String toKey(ExtensionUpdateInfo dep) {
        return String.format("%s:%s", dep.getCurrentDep().getArtifact().getGroupId(),
                dep.getCurrentDep().getArtifact().getArtifactId());
    }

    static String toKey(String relativeDir) {
        return relativeDir
                .replaceAll("(^[/\\\\])|([/\\\\]$)", "")
                .replaceAll("[/\\\\]", ":");
    }

    static Optional<RecipeDirectory> resolveVersionsForRecipesDir(String dir, String key,
            Map<String, VersionUpdate> recipeDirectoryNames) {
        final Set<VersionUpdate> matches = recipeDirectoryNames.entrySet().stream()
                .filter(e -> e.getKey().startsWith(key))
                .map(Map.Entry::getValue)
                .collect(Collectors.toSet());
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new RecipeDirectory(dir, matches));
    }

    private static class RecipeVersionComparator implements Comparator<Path> {

        private static final RecipeVersionComparator INSTANCE = new RecipeVersionComparator();

        @Override
        public int compare(Path recipePath1, Path recipePath2) {
            ComparableVersion recipeVersion1 = new ComparableVersion(
                    VERSION_EXTRACTION_PATTERN.matcher(recipePath1.getFileName().toString()).replaceFirst(""));
            ComparableVersion recipeVersion2 = new ComparableVersion(
                    VERSION_EXTRACTION_PATTERN.matcher(recipePath2.getFileName().toString()).replaceFirst(""));

            return recipeVersion1.compareTo(recipeVersion2);
        }
    }
}
