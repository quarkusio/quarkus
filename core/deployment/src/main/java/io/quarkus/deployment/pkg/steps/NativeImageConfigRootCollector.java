package io.quarkus.deployment.pkg.steps;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.json.stream.JsonParser;

import org.jboss.logging.Logger;

import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.pkg.builditem.JarTreeShakeRootBytecodeBuildItem;
import io.quarkus.deployment.pkg.builditem.JarTreeShakeRootClassBuildItem;
import io.quarkus.maven.dependency.ArtifactKey;
import io.quarkus.paths.OpenPathTree;
import io.quarkus.paths.PathTree;
import io.smallrye.classfile.ClassFile;

/**
 * Collects tree-shake roots from {@code META-INF/native-image/} configuration files.
 * <p>
 * Classes referenced in {@code reflect-config.json} and {@code jni-config.json} are roots in all modes,
 * since they describe dynamic access performed by the library at runtime.
 * Each root records the dependency the file belongs to as its declaring dependency: the file describes what
 * the code of that dependency does, so the root applies only if a class of the dependency is reachable.
 * Classes referenced in {@code native-image.properties} ({@code --initialize-at-run-time},
 * {@code --initialize-at-build-time} and {@code --features}) are only meaningful to {@code native-image},
 * so these files are read only when building a native executable. Their roots have no declaring dependency:
 * {@code native-image} fails if a listed feature class is missing, and runs the feature whether or not
 * the dependency is otherwise used. The same applies to
 * {@code predefined-classes-config.json}, which lists classes defined at runtime from bytecode stored next to it:
 * their bytecode is reported as root bytecode, so the classes they reference are kept.
 */
final class NativeImageConfigRootCollector {

    private static final Logger log = Logger.getLogger(NativeImageConfigRootCollector.class);

    private static final String META_INF_NATIVE_IMAGE = "META-INF/native-image/";

    private static final String PREDEFINED_CLASSES_CONFIG = "predefined-classes-config.json";
    private static final String PREDEFINED_CLASSES_DIR = "agent-extracted-predefined-classes";
    private static final String PREDEFINED_CLASS_SUFFIX = ".classdata";

    private static final String[] CLASS_LIST_ARGS = {
            "--initialize-at-run-time=",
            "--initialize-at-build-time=",
            "--features="
    };

    private NativeImageConfigRootCollector() {
    }

    /**
     * Collects roots from the native-image configuration files found in the given tree.
     *
     * @param tree content tree to scan
     * @param dependency the dependency the tree belongs to, recorded as the declaring dependency of the roots
     *        from {@code reflect-config.json} and {@code jni-config.json}
     * @param nativeTarget whether a native executable is being built
     * @param roots receives the root classes, possibly more than once
     * @param rootBytecode receives the bytecode of predefined classes
     */
    static void collect(PathTree tree, ArtifactKey dependency, boolean nativeTarget,
            BuildProducer<JarTreeShakeRootClassBuildItem> roots,
            BuildProducer<JarTreeShakeRootBytecodeBuildItem> rootBytecode) {
        try (OpenPathTree openTree = tree.open()) {
            openTree.walkIfContains(META_INF_NATIVE_IMAGE, visit -> {
                String path = visit.getResourceName();
                if (path.endsWith("native-image.properties")) {
                    if (nativeTarget) {
                        parseNativeImageProperties(visit.getPath(), roots);
                    }
                } else if (path.endsWith("reflect-config.json") || path.endsWith("jni-config.json")) {
                    parseJsonClassConfig(visit.getPath(), dependency, roots);
                } else if (nativeTarget && path.endsWith(PREDEFINED_CLASSES_CONFIG)) {
                    parsePredefinedClassesConfig(visit.getPath(), rootBytecode);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read content of " + tree.getRoots(), e);
        }
    }

    /**
     * Parses a {@code native-image.properties} file and extracts class names from
     * {@code --initialize-at-run-time}, {@code --initialize-at-build-time}, and
     * {@code --features} arguments.
     * Lines starting with {@code #} are comments. A trailing {@code \} continues a line,
     * so an argument value never spans lines.
     */
    private static void parseNativeImageProperties(Path file, BuildProducer<JarTreeShakeRootClassBuildItem> roots) {
        final String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.debugf(e, "Failed to read native-image.properties: %s", file);
            return;
        }
        int lineStart = 0;
        while (lineStart < content.length()) {
            int lineEnd = content.indexOf('\n', lineStart);
            if (lineEnd < 0) {
                lineEnd = content.length();
            }
            parseNativeImagePropertiesLine(content, lineStart, lineEnd, roots);
            lineStart = lineEnd + 1;
        }
    }

    private static void parseNativeImagePropertiesLine(String content, int start, int end,
            BuildProducer<JarTreeShakeRootClassBuildItem> roots) {
        start = skipWhitespace(content, start, end);
        if (start == end || content.charAt(start) == '#') {
            return;
        }
        while (end > start && Character.isWhitespace(content.charAt(end - 1))) {
            end--;
        }
        if (start == end) {
            return;
        }
        // handle line continuations
        if (content.charAt(end - 1) == '\\') {
            end--;
        }
        for (String arg : CLASS_LIST_ARGS) {
            int idx = start;
            while ((idx = content.indexOf(arg, idx)) >= 0 && idx < end) {
                idx += arg.length();
                int valueEnd = idx;
                while (valueEnd < end && !Character.isWhitespace(content.charAt(valueEnd))) {
                    valueEnd++;
                }
                addCommaSeparatedNames(content, idx, valueEnd, roots);
                idx = valueEnd;
            }
        }
    }

    /**
     * Adds the comma-separated names in the given range, which contains no whitespace.
     */
    private static void addCommaSeparatedNames(String content, int start, int end,
            BuildProducer<JarTreeShakeRootClassBuildItem> roots) {
        while (start < end) {
            int comma = content.indexOf(',', start);
            int nameEnd = comma < 0 || comma > end ? end : comma;
            if (nameEnd > start) {
                roots.produce(new JarTreeShakeRootClassBuildItem(content.substring(start, nameEnd)));
            }
            start = nameEnd + 1;
        }
    }

    private static int skipWhitespace(String content, int start, int end) {
        while (start < end && Character.isWhitespace(content.charAt(start))) {
            start++;
        }
        return start;
    }

    /**
     * Parses a {@code reflect-config.json} or {@code jni-config.json} file and
     * extracts the {@code name} of each entry of the top-level array.
     * Files whose top level is not an array are ignored.
     *
     * @param file the configuration file
     * @param dependency the dependency bundling the file, recorded as the declaring dependency of the roots
     * @param roots receives the root classes
     */
    private static void parseJsonClassConfig(Path file, ArtifactKey dependency,
            BuildProducer<JarTreeShakeRootClassBuildItem> roots) {
        try (InputStream is = Files.newInputStream(file);
                JsonParser parser = Json.createParser(is)) {
            if (!parser.hasNext() || parser.next() != JsonParser.Event.START_ARRAY) {
                return;
            }
            // depth 1 is the top-level array, depth 2 an entry object
            int depth = 1;
            while (depth > 0 && parser.hasNext()) {
                switch (parser.next()) {
                    case START_ARRAY, START_OBJECT -> depth++;
                    case END_ARRAY, END_OBJECT -> depth--;
                    case KEY_NAME -> {
                        if (depth == 2 && "name".equals(parser.getString())) {
                            JsonParser.Event value = parser.next();
                            if (value == JsonParser.Event.VALUE_STRING) {
                                String name = parser.getString();
                                if (!name.isEmpty()) {
                                    roots.produce(new JarTreeShakeRootClassBuildItem(name, dependency));
                                }
                            } else if (value == JsonParser.Event.START_ARRAY || value == JsonParser.Event.START_OBJECT) {
                                depth++;
                            }
                        }
                    }
                    default -> {
                    }
                }
            }
        } catch (IOException | JsonException e) {
            log.debugf(e, "Failed to read native-image config: %s", file);
        }
    }

    /**
     * Parses a {@code predefined-classes-config.json} file and reports the bytecode of each listed class,
     * read from {@code agent-extracted-predefined-classes/<hash>.classdata} next to the config file.
     * The only class origin type {@code native-image} supports is {@code agent-extracted}, so the type isn't checked.
     */
    private static void parsePredefinedClassesConfig(Path file,
            BuildProducer<JarTreeShakeRootBytecodeBuildItem> rootBytecode) {
        final Path classesDir = file.resolveSibling(PREDEFINED_CLASSES_DIR);
        try (InputStream is = Files.newInputStream(file);
                JsonParser parser = Json.createParser(is)) {
            // depth 1 is the top-level array of class origins, depth 2 an origin,
            // depth 3 its "classes" array and depth 4 a class descriptor
            int depth = 0;
            String hash = null;
            String nameInfo = null;
            while (parser.hasNext()) {
                switch (parser.next()) {
                    case START_ARRAY, START_OBJECT -> depth++;
                    case END_ARRAY -> depth--;
                    case END_OBJECT -> {
                        if (depth == 4 && hash != null) {
                            addPredefinedClass(classesDir, hash, nameInfo, rootBytecode);
                        }
                        hash = null;
                        nameInfo = null;
                        depth--;
                    }
                    case KEY_NAME -> {
                        if (depth == 4) {
                            String key = parser.getString();
                            if (parser.next() == JsonParser.Event.VALUE_STRING) {
                                if (key.equals("hash")) {
                                    hash = parser.getString();
                                } else if (key.equals("nameInfo")) {
                                    nameInfo = parser.getString();
                                }
                            }
                        }
                    }
                    default -> {
                    }
                }
            }
        } catch (IOException | JsonException e) {
            log.debugf(e, "Failed to read native-image config: %s", file);
        }
    }

    private static void addPredefinedClass(Path classesDir, String hash, String nameInfo,
            BuildProducer<JarTreeShakeRootBytecodeBuildItem> rootBytecode) {
        final Path classFile = classesDir.resolve(hash + PREDEFINED_CLASS_SUFFIX);
        final byte[] bytecode;
        try {
            bytecode = Files.readAllBytes(classFile);
        } catch (IOException e) {
            log.debugf(e, "Failed to read predefined class: %s", classFile);
            return;
        }
        String className = nameInfo;
        if (className == null) {
            try {
                className = ClassFile.of().parse(bytecode).thisClass().asInternalName();
            } catch (IllegalArgumentException e) {
                log.debugf(e, "Failed to parse predefined class: %s", classFile);
                return;
            }
        }
        rootBytecode.produce(new JarTreeShakeRootBytecodeBuildItem(className.replace('/', '.'), bytecode));
    }
}
