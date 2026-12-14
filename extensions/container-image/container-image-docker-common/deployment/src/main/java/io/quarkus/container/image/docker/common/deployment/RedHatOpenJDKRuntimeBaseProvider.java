package io.quarkus.container.image.docker.common.deployment;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Can extract information from Dockerfile that uses
 * {@code registry.access.redhat.com/ubi([8-9]|[1-9][0-9]+)/openjdk-$d-runtime:$d.$d} as the
 * base image
 */
class RedHatOpenJDKRuntimeBaseProvider implements DockerFileBaseInformationProvider {
    private static final Pattern PATTERN = Pattern
            .compile(".*ubi([8-9]|[1-9][0-9]+)/openjdk-(\\d{1,9})-runtime.*");

    @Override
    public Optional<DockerFileBaseInformation> determine(Path dockerFile, Map<String, String> buildArgs) {
        Optional<DockerfileRuntimeStage> stage = DockerfileRuntimeStage.read(dockerFile);
        if (stage.isPresent()) {
            String baseImage = stage.get().baseImage();
            Matcher matcher = PATTERN.matcher(baseImage);
            if (matcher.find()) {
                return Optional.of(new DockerFileBaseInformationProvider.DockerFileBaseInformation(baseImage,
                        Integer.parseInt(matcher.group(2))));
            }
        }
        return Optional.empty();
    }
}
