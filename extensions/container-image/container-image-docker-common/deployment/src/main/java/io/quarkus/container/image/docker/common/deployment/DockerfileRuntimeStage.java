package io.quarkus.container.image.docker.common.deployment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The last stage of a Dockerfile. The last {@code FROM} instruction selects the image that the build produces.
 *
 * @param baseImage the image of the last {@code FROM} instruction
 * @param globalArgs the {@code ARG} instructions before the first {@code FROM}, mapped to their default values (or
 *        {@code null})
 * @param stageArgs the {@code ARG} instructions of the last stage, mapped to their default values (or {@code null})
 */
record DockerfileRuntimeStage(String baseImage, Map<String, String> globalArgs, Map<String, String> stageArgs) {

    /**
     * Reads the last stage of a Dockerfile.
     *
     * @return the last stage, or empty if the file cannot be read, has no {@code FROM} instruction or the base image
     *         of the last stage uses a variable
     */
    static Optional<DockerfileRuntimeStage> read(Path dockerFile) {
        List<String> lines;
        try {
            lines = Files.readAllLines(dockerFile);
        } catch (IOException e) {
            return Optional.empty();
        }

        boolean fromFound = false;
        String baseImage = null;
        Map<String, String> globalArgs = new HashMap<>();
        Map<String, String> stageArgs = new HashMap<>();
        for (String instruction : instructions(lines)) {
            String[] tokens = instruction.split("\\s+");
            String keyword = tokens[0].toUpperCase(Locale.ROOT);
            if (keyword.equals("FROM")) {
                fromFound = true;
                baseImage = image(tokens);
                stageArgs = new HashMap<>();
            } else if (keyword.equals("ARG")) {
                Map<String, String> args = fromFound ? stageArgs : globalArgs;
                for (int i = 1; i < tokens.length; i++) {
                    int separator = tokens[i].indexOf('=');
                    if (separator < 0) {
                        args.put(tokens[i], null);
                    } else {
                        args.put(tokens[i].substring(0, separator), tokens[i].substring(separator + 1));
                    }
                }
            }
        }

        if (baseImage == null || baseImage.contains("$")) {
            return Optional.empty();
        }
        return Optional.of(new DockerfileRuntimeStage(baseImage, globalArgs, stageArgs));
    }

    /**
     * Returns the value of an {@code ARG} of this stage, as {@code docker build} resolves it: the build argument first,
     * then the default value in the stage, then the default value of the global {@code ARG}.
     *
     * @return the value, or empty if the stage does not declare the {@code ARG} or no value is set
     */
    Optional<String> argValue(String name, Map<String, String> buildArgs) {
        if (!stageArgs.containsKey(name)) {
            return Optional.empty();
        }
        if (buildArgs.containsKey(name)) {
            return Optional.ofNullable(buildArgs.get(name));
        }
        String value = stageArgs.get(name);
        return Optional.ofNullable(value != null ? value : globalArgs.get(name));
    }

    private static List<String> instructions(List<String> lines) {
        List<String> instructions = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.strip();
            if (trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.endsWith("\\")) {
                current.append(trimmed, 0, trimmed.length() - 1).append(' ');
                continue;
            }
            current.append(trimmed);
            if (!current.isEmpty()) {
                instructions.add(current.toString().strip());
                current.setLength(0);
            }
        }
        if (!current.isEmpty()) {
            instructions.add(current.toString().strip());
        }
        return instructions;
    }

    private static String image(String[] tokens) {
        for (int i = 1; i < tokens.length; i++) {
            if (!tokens[i].startsWith("--")) {
                return tokens[i];
            }
        }
        return null;
    }
}
