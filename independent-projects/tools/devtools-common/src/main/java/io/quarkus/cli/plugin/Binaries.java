package io.quarkus.cli.plugin;

import java.io.File;
import java.io.FileFilter;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class Binaries {

    public static Predicate<File> WITH_QUARKUS_PREFIX = f -> f.getName().startsWith("quarkus-");

    private Binaries() {
        //Utility class
    }

    public static Stream<File> streamCommands() {
        return streamCommands(null);
    }

    private static Stream<File> streamCommands(FileFilter nameFilter) {
        return Arrays.stream(System.getenv().getOrDefault("PATH", "").split(File.pathSeparator))
                .map(String::trim)
                .filter(p -> !p.isEmpty())
                .map(p -> new File(p).listFiles(nameFilter))
                .filter(Objects::nonNull)
                .flatMap(Arrays::stream)
                .filter(File::isFile)
                .filter(File::canExecute);
    }

    public static Set<File> findCommands(Predicate<File> filter) {
        return streamCommands()
                .filter(filter)
                .collect(Collectors.toSet());
    }

    public static Set<File> findCommands() {
        return findCommands(f -> true);
    }

    /**
     * Finds executable Quarkus plugins on the PATH. Filter names before checking file attributes,
     * as each check can require a round trip to a mounted filesystem.
     */
    public static Set<File> findQuarkusPrefixedCommands() {
        return streamCommands(WITH_QUARKUS_PREFIX::test).collect(Collectors.toSet());
    }

    public static Optional<File> pathOfComamnd(String name) {
        return streamCommands().filter(f -> f.getName().equals(name)).findFirst();
    }
}
