package io.quarkus.devui.deployment.menu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A minimal applier for the git style unified diff that OpenRewrite produces in dry-run mode.
 * <p>
 * The Dev UI applies the patch the user reviewed, instead of running OpenRewrite a second time, for two reasons: what
 * gets applied is exactly what was previewed, and the changes are written in-process in a fraction of a second. The
 * latter matters because dev mode restarts as soon as a build file changes, which would otherwise kill a rewrite that
 * runs as a child of the application.
 * <p>
 * Applying is all-or-nothing: every hunk of every file is verified against the current content before anything is
 * written. Build files are written last so that a restart triggered by a build file change sees the updated sources.
 * Files are read and written as ISO-8859-1, which maps bytes one to one, so the content is preserved whatever its
 * encoding and line separators are.
 */
final class UnifiedDiff {

    private static final Pattern HUNK_HEADER = Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*");
    private static final String DEV_NULL = "/dev/null";
    private static final Set<String> BUILD_FILES = Set.of("pom.xml", "build.gradle", "build.gradle.kts",
            "settings.gradle", "settings.gradle.kts", "gradle.properties");

    private UnifiedDiff() {
    }

    static final class PatchException extends Exception {
        PatchException(String message) {
            super(message);
        }
    }

    private static final class FilePatch {
        String oldPath;
        String newPath;
        String renameFrom;
        String renameTo;
        boolean executable;
        final List<Hunk> hunks = new ArrayList<>();

        String targetPath() {
            if (renameTo != null) {
                return renameTo;
            }
            return DEV_NULL.equals(newPath) ? oldPath : newPath;
        }

        String sourcePath() {
            if (renameFrom != null) {
                return renameFrom;
            }
            return oldPath;
        }
    }

    private static final class Hunk {
        int oldStart;
        int oldCount;
        int newCount;
        final List<String> oldLines = new ArrayList<>();
        final List<String> newLines = new ArrayList<>();
        boolean oldNoNewlineAtEnd;
        boolean newNoNewlineAtEnd;
    }

    /**
     * Applies the patch to the files of the project.
     *
     * @return the paths, relative to the project directory, of the files that were changed, created or deleted
     */
    static List<String> apply(Path projectDir, String patch) throws PatchException, IOException {
        final List<FilePatch> filePatches = parse(patch);
        if (filePatches.isEmpty()) {
            throw new PatchException("The patch does not contain any change");
        }

        // Compute the new content of every file before writing anything; null means the file has to be deleted
        final Map<Path, String> newContents = new LinkedHashMap<>();
        final Set<Path> executables = new HashSet<>();
        final List<Path> toDelete = new ArrayList<>();
        final List<String> changed = new ArrayList<>();
        for (FilePatch fp : filePatches) {
            final boolean created = DEV_NULL.equals(fp.oldPath) && fp.renameFrom == null;
            final boolean deleted = DEV_NULL.equals(fp.newPath);
            final Path source = created ? null : resolve(projectDir, fp.sourcePath());
            final Path target = resolve(projectDir, fp.targetPath());

            final String original;
            if (created) {
                if (Files.exists(target)) {
                    throw new PatchException(fp.targetPath() + " is created by the patch but it already exists");
                }
                original = "";
            } else {
                if (!Files.isRegularFile(source)) {
                    throw new PatchException(fp.sourcePath() + " does not exist anymore");
                }
                original = Files.readString(source, StandardCharsets.ISO_8859_1);
            }
            final String updated = applyHunks(fp.sourcePath(), original, fp.hunks, created);
            if (deleted) {
                toDelete.add(source);
            } else {
                newContents.put(target, updated);
                if (fp.executable) {
                    executables.add(target);
                }
                if (source != null && !source.equals(target)) {
                    toDelete.add(source);
                }
            }
            changed.add(fp.targetPath());
        }

        // Everything applies cleanly, write the build files last
        final List<Map.Entry<Path, String>> writes = new ArrayList<>(newContents.entrySet());
        writes.sort(Comparator.comparing(e -> isBuildFile(e.getKey())));
        for (Path p : toDelete) {
            if (!newContents.containsKey(p)) {
                Files.deleteIfExists(p);
            }
        }
        for (Map.Entry<Path, String> e : writes) {
            if (e.getKey().getParent() != null) {
                Files.createDirectories(e.getKey().getParent());
            }
            Files.writeString(e.getKey(), e.getValue(), StandardCharsets.ISO_8859_1);
            if (executables.contains(e.getKey())) {
                // e.g. a build tool wrapper script created by the update
                e.getKey().toFile().setExecutable(true, false);
            }
        }
        return changed;
    }

    private static boolean isBuildFile(Path p) {
        return BUILD_FILES.contains(p.getFileName().toString());
    }

    private static Path resolve(Path projectDir, String relative) throws PatchException {
        final Path root = projectDir.toAbsolutePath().normalize();
        final Path p = root.resolve(relative).normalize();
        if (!p.startsWith(root)) {
            throw new PatchException(relative + " is outside of the project directory");
        }
        return p;
    }

    private static String applyHunks(String path, String original, List<Hunk> hunks, boolean created)
            throws PatchException {
        final List<String> lines = new ArrayList<>(List.of(original.split("\n", -1)));
        boolean endsWithNewline = original.endsWith("\n");
        if (endsWithNewline || original.isEmpty()) {
            // split() leaves an empty element after the last separator (or for an empty file)
            lines.remove(lines.size() - 1);
        }
        if (created) {
            endsWithNewline = true;
        }

        final List<String> result = new ArrayList<>(lines.size());
        int cursor = 0;
        for (Hunk h : hunks) {
            // A hunk that removes or keeps no line starts after the line it refers to
            final int start = h.oldCount == 0 ? h.oldStart : h.oldStart - 1;
            if (start < cursor || start + h.oldLines.size() > lines.size()
                    || !lines.subList(start, start + h.oldLines.size()).equals(h.oldLines)) {
                throw new PatchException(path + " has changed since the update was previewed");
            }
            result.addAll(lines.subList(cursor, start));
            result.addAll(h.newLines);
            cursor = start + h.oldLines.size();
            if (cursor == lines.size()) {
                // the hunk reaches the end of the file, it decides whether the file ends with a newline
                if (h.newNoNewlineAtEnd) {
                    endsWithNewline = false;
                } else if (h.oldNoNewlineAtEnd || !h.newLines.isEmpty()) {
                    endsWithNewline = true;
                }
            }
        }
        result.addAll(lines.subList(cursor, lines.size()));
        if (result.isEmpty()) {
            return "";
        }
        return String.join("\n", result) + (endsWithNewline ? "\n" : "");
    }

    private static List<FilePatch> parse(String patch) throws PatchException {
        final List<FilePatch> result = new ArrayList<>();
        final String[] lines = patch.split("\n", -1);
        FilePatch current = null;
        int i = 0;
        while (i < lines.length) {
            final String line = lines[i];
            if (line.startsWith("diff --git ")) {
                current = new FilePatch();
                result.add(current);
            } else if (current == null) {
                // preamble
            } else if (line.startsWith("GIT binary patch") || line.startsWith("Binary files ")) {
                throw new PatchException("Binary changes are not supported, apply the update with `quarkus update`");
            } else if (line.startsWith("new file mode ") || line.startsWith("new mode ")) {
                current.executable = line.endsWith("755");
            } else if (line.startsWith("rename from ")) {
                current.renameFrom = line.substring("rename from ".length());
            } else if (line.startsWith("rename to ")) {
                current.renameTo = line.substring("rename to ".length());
            } else if (line.startsWith("--- ")) {
                current.oldPath = stripPrefix(line.substring(4), "a/");
            } else if (line.startsWith("+++ ")) {
                current.newPath = stripPrefix(line.substring(4), "b/");
            } else if (line.startsWith("@@ ")) {
                i = parseHunk(lines, i, current);
                continue;
            }
            i++;
        }
        for (FilePatch fp : result) {
            if (fp.oldPath == null && fp.renameFrom != null) {
                // a pure rename has no ---/+++ lines
                fp.oldPath = fp.renameFrom;
                fp.newPath = fp.renameTo;
            }
            if (fp.oldPath == null || fp.newPath == null) {
                throw new PatchException("Unsupported patch format, a file header is incomplete");
            }
        }
        return result;
    }

    private static int parseHunk(String[] lines, int i, FilePatch current) throws PatchException {
        final Matcher m = HUNK_HEADER.matcher(lines[i]);
        if (!m.matches()) {
            throw new PatchException("Unsupported hunk header: " + lines[i]);
        }
        final Hunk h = new Hunk();
        h.oldStart = Integer.parseInt(m.group(1));
        h.oldCount = m.group(2) == null ? 1 : Integer.parseInt(m.group(2));
        h.newCount = m.group(4) == null ? 1 : Integer.parseInt(m.group(4));
        i++;
        char last = ' ';
        while (i < lines.length && (h.oldLines.size() < h.oldCount || h.newLines.size() < h.newCount
                || (lines[i].startsWith("\\")))) {
            final String line = lines[i];
            if (line.startsWith("\\")) {
                // "\ No newline at end of file" applies to the previous line
                if (last == '-' || last == ' ') {
                    h.oldNoNewlineAtEnd = true;
                }
                if (last == '+' || last == ' ') {
                    h.newNoNewlineAtEnd = true;
                }
            } else {
                // an empty line is a context line whose leading space was stripped
                final char op = line.isEmpty() ? ' ' : line.charAt(0);
                final String text = line.isEmpty() ? "" : line.substring(1);
                switch (op) {
                    case ' ' -> {
                        h.oldLines.add(text);
                        h.newLines.add(text);
                    }
                    case '-' -> h.oldLines.add(text);
                    case '+' -> h.newLines.add(text);
                    default -> throw new PatchException("Unexpected line in hunk: " + line);
                }
                last = op;
            }
            i++;
        }
        if (h.oldLines.size() != h.oldCount || h.newLines.size() != h.newCount) {
            throw new PatchException("Truncated hunk in the patch of " + current.oldPath);
        }
        current.hunks.add(h);
        return i;
    }

    private static String stripPrefix(String path, String prefix) {
        // git may append a tab and a timestamp
        final int tab = path.indexOf('\t');
        if (tab >= 0) {
            path = path.substring(0, tab);
        }
        return path.startsWith(prefix) ? path.substring(prefix.length()) : path;
    }
}
