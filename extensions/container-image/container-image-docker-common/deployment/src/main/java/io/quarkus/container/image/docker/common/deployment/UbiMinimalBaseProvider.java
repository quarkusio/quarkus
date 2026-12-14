package io.quarkus.container.image.docker.common.deployment;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Can extract information from Dockerfile that uses {@code registry.access.redhat.com/ubi([8-9]|[1-9][0-9]+)/ubi-minimal:$d.$d}
 * as the
 * base image
 */
class UbiMinimalBaseProvider implements DockerFileBaseInformationProvider {
    private static final Pattern BASE_IMAGE_PATTERN = Pattern.compile(".*/ubi([8-9]|[1-9][0-9]+)/ubi-minimal");
    private static final String JAVA_PACKAGE_ARG = "JAVA_PACKAGE";
    private static final Pattern JAVA_PACKAGE_PATTERN = Pattern.compile("java-(\\d{1,9})-openjdk-headless");

    @Override
    public Optional<DockerFileBaseInformation> determine(Path dockerFile, Map<String, String> buildArgs) {
        Optional<DockerfileRuntimeStage> stage = DockerfileRuntimeStage.read(dockerFile);
        if (stage.isEmpty() || !BASE_IMAGE_PATTERN.matcher(stage.get().baseImage()).find()) {
            return Optional.empty();
        }
        Optional<String> javaPackage = stage.get().argValue(JAVA_PACKAGE_ARG, buildArgs);
        if (javaPackage.isEmpty()) {
            return Optional.empty();
        }
        Matcher matcher = JAVA_PACKAGE_PATTERN.matcher(javaPackage.get());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new DockerFileBaseInformation(stage.get().baseImage(), Integer.parseInt(matcher.group(1))));
    }
}
