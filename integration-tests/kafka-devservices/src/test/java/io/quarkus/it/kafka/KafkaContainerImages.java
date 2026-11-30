package io.quarkus.it.kafka;

import java.util.Arrays;

import org.testcontainers.DockerClientFactory;

import com.github.dockerjava.api.model.ContainerPort;

public final class KafkaContainerImages {

    private KafkaContainerImages() {
    }

    /**
     * @return the image of the running container publishing the given host port
     */
    public static String imageOnPort(int port) {
        return DockerClientFactory.lazyClient().listContainersCmd().exec().stream()
                .filter(c -> Arrays.stream(c.getPorts()).map(ContainerPort::getPublicPort)
                        .anyMatch(p -> p != null && p == port))
                .map(c -> c.getImage())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No container publishing port " + port));
    }
}
