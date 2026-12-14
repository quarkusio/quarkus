package io.quarkus.container.image.docker.common.deployment;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface DockerFileBaseInformationProvider {

    /**
     * Determines the base image and Java version of the last stage of a Dockerfile.
     *
     * @param dockerFile the Dockerfile
     * @param buildArgs the build arguments passed to the container build
     * @return the information, or empty if it cannot be determined without doubt
     */
    Optional<DockerFileBaseInformation> determine(Path dockerFile, Map<String, String> buildArgs);

    static DockerFileBaseInformationProvider impl() {
        return new DockerFileBaseInformationProvider() {

            private final List<DockerFileBaseInformationProvider> delegates = List.of(new UbiMinimalBaseProvider(),
                    new RedHatOpenJDKRuntimeBaseProvider());

            @Override
            public Optional<DockerFileBaseInformation> determine(Path dockerFile, Map<String, String> buildArgs) {
                for (var delegate : delegates) {
                    var result = delegate.determine(dockerFile, buildArgs);

                    if (result.isPresent()) {
                        return result;
                    }
                }

                return Optional.empty();
            }
        };
    }

    record DockerFileBaseInformation(String baseImage, int javaVersion) {
    }
}
