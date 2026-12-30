package io.quarkus.kubernetes.deployment;

import java.util.List;
import java.util.Map;

import io.dekorate.kubernetes.decorator.AbstractAddProbeDecorator;
import io.dekorate.kubernetes.decorator.Decorator;
import io.dekorate.kubernetes.decorator.ResourceProvidingDecorator;
import io.fabric8.kubernetes.api.model.ContainerBuilder;
import io.fabric8.kubernetes.api.model.GRPCActionFluent;

/**
 * Sets the port of the gRPC action of a probe of the application container.
 */
public class ApplyGrpcActionPortDecorator extends Decorator<GRPCActionFluent<?>> {

    private final String container;
    private final int port;
    private final String probeKind;

    public ApplyGrpcActionPortDecorator(String container, int port, String probeKind) {
        this.container = container;
        this.port = port;
        this.probeKind = probeKind;
    }

    @Override
    public void visit(List<Map.Entry<String, Object>> path, GRPCActionFluent<?> action) {
        boolean inMatchingProbe = path.stream().map(Map.Entry::getKey).anyMatch(probeKind::equals);
        if (!inMatchingProbe) {
            return;
        }

        boolean inMatchingContainer = path.stream()
                .map(Map.Entry::getValue)
                .filter(v -> v instanceof ContainerBuilder)
                .map(v -> (ContainerBuilder) v)
                .anyMatch(c -> container.equals(c.getName()));
        if (!inMatchingContainer) {
            return;
        }

        visit(action);
    }

    @Override
    public void visit(GRPCActionFluent<?> action) {
        action.withPort(port);
    }

    @Override
    public Class<? extends Decorator>[] after() {
        return new Class[] { ResourceProvidingDecorator.class, AbstractAddProbeDecorator.class };
    }
}
