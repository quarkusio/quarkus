package io.quarkus.aesh.websocket.deployment;

import java.util.List;

import jakarta.enterprise.inject.Vetoed;
import jakarta.inject.Singleton;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTransformation;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.DotName;
import org.jboss.logging.Logger;

import io.quarkus.aesh.deployment.AeshRemoteTransportBuildItem;
import io.quarkus.aesh.websocket.runtime.AeshWebSocketConfig;
import io.quarkus.aesh.websocket.runtime.AeshWebSocketEndpoint;
import io.quarkus.aesh.websocket.runtime.AeshWebSocketPath;
import io.quarkus.aesh.websocket.runtime.AeshWebSocketSecurityCheck;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.AnnotationsTransformerBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.Feature;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.pkg.builditem.ArtifactResultBuildItem;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.smallrye.health.deployment.spi.HealthBuildItem;
import io.quarkus.websockets.next.HttpUpgradeCheck;
import io.quarkus.websockets.next.WebSocket;

class AeshWebSocketProcessor {

    private static final Logger LOG = Logger.getLogger(AeshWebSocketProcessor.class);

    private static final DotName ENDPOINT_CLASS = DotName.createSimple(AeshWebSocketEndpoint.class);
    private static final DotName HEALTH_CHECK_CLASS = DotName
            .createSimple("io.quarkus.aesh.websocket.runtime.health.AeshWebSocketHealthCheck");
    private static final DotName WEB_SOCKET = DotName.createSimple(WebSocket.class);

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(Feature.AESH_WEBSOCKET);
    }

    @BuildStep
    void registerBeans(AeshWebSocketConfig config,
            BuildProducer<AdditionalBeanBuildItem> additionalBean) {
        if (config.enabled()) {
            additionalBean.produce(AdditionalBeanBuildItem.unremovableOf(AeshWebSocketEndpoint.class));
        }
    }

    @BuildStep
    void remoteTransport(AeshWebSocketConfig config,
            BuildProducer<AeshRemoteTransportBuildItem> producer) {
        if (config.enabled()) {
            producer.produce(new AeshRemoteTransportBuildItem("websocket", config.path()));
        }
    }

    @BuildStep
    void disableEndpointIfNotEnabled(AeshWebSocketConfig config,
            Capabilities capabilities,
            BuildProducer<AnnotationsTransformerBuildItem> transformers) {
        if (!config.enabled()) {
            transformers.produce(new AnnotationsTransformerBuildItem(
                    AnnotationTransformation.forClasses()
                            .whenClass(c -> c.name().equals(ENDPOINT_CLASS)
                                    || c.name().equals(HEALTH_CHECK_CLASS))
                            .transform(ctx -> ctx.add(Vetoed.class))));
        } else if (!config.healthEnabled() || !capabilities.isPresent(Capability.SMALLRYE_HEALTH)) {
            transformers.produce(new AnnotationsTransformerBuildItem(
                    AnnotationTransformation.forClasses()
                            .whenClass(c -> c.name().equals(HEALTH_CHECK_CLASS))
                            .transform(ctx -> ctx.add(Vetoed.class))));
        }
    }

    @BuildStep
    void configureWebSocketPath(AeshWebSocketConfig config,
            BuildProducer<AnnotationsTransformerBuildItem> transformers) {
        if (!config.enabled()) {
            return;
        }
        String path = config.path();
        transformers.produce(new AnnotationsTransformerBuildItem(
                AnnotationTransformation.forClasses()
                        .whenClass(c -> c.name().equals(ENDPOINT_CLASS))
                        .transform(ctx -> {
                            // Remove the existing @WebSocket and re-add it with the
                            // configured path while preserving all other annotation values.
                            for (AnnotationInstance ai : ctx.annotations()) {
                                if (ai.name().equals(WEB_SOCKET)) {
                                    ctx.remove(a -> a.name().equals(WEB_SOCKET));
                                    java.util.List<AnnotationValue> values = new java.util.ArrayList<>();
                                    for (AnnotationValue v : ai.values()) {
                                        if (!"path".equals(v.name())) {
                                            values.add(v);
                                        }
                                    }
                                    values.add(AnnotationValue.createStringValue("path", path));
                                    ctx.add(AnnotationInstance.create(WEB_SOCKET, ctx.declaration(),
                                            values.toArray(new AnnotationValue[0])));
                                    break;
                                }
                            }
                        })));
    }

    @BuildStep
    void registerWebSocketPath(AeshWebSocketConfig config, ServiceRegistrar serviceRegistrar) {
        if (config.enabled()) {
            String path = config.path();
            serviceRegistrar.forService("io.quarkus.aesh-websocket.path")
                    .atPhase(Phase.STATIC_INIT)
                    .onStart(ctx -> AeshWebSocketPath.setPath(path));
        }
    }

    @BuildStep
    void addSecurityCheck(AeshWebSocketConfig config,
            Capabilities capabilities,
            ServiceRegistrar serviceRegistrar,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeans) {
        if (!config.enabled()) {
            return;
        }
        boolean hasRolesAllowed = config.rolesAllowed().isPresent() && !config.rolesAllowed().get().isEmpty();
        if (!hasRolesAllowed && !config.authenticated()) {
            return;
        }
        if (!capabilities.isPresent(Capability.SECURITY)) {
            // The user explicitly asked for authentication: starting the
            // terminal without it would silently expose the application CLI.
            // Fail the build instead of degrading to a warning.
            throw new IllegalStateException(
                    "Aesh WebSocket security is configured (quarkus.aesh.websocket.roles-allowed or "
                            + "quarkus.aesh.websocket.authenticated) but no Quarkus Security extension is present. "
                            + "The WebSocket terminal would otherwise start without authentication. "
                            + "Add a security extension (e.g. quarkus-elytron-security-properties-file) "
                            + "or remove the security configuration.");
        }

        List<String> rolesAllowed = hasRolesAllowed ? List.copyOf(config.rolesAllowed().get()) : null;
        serviceRegistrar.forService(AeshWebSocketSecurityCheck.class)
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> new AeshWebSocketSecurityCheck(rolesAllowed));

        syntheticBeans.produce(SyntheticBeanBuildItem
                .configure(AeshWebSocketSecurityCheck.class)
                .types(HttpUpgradeCheck.class)
                .scope(Singleton.class)
                .defaultBean()
                .unremovable()
                .serviceValue(AeshWebSocketSecurityCheck.class)
                .done());
    }

    @BuildStep
    HealthBuildItem addHealthCheck(AeshWebSocketConfig config, Capabilities capabilities) {
        if (!capabilities.isPresent(Capability.SMALLRYE_HEALTH)) {
            return null;
        }
        return new HealthBuildItem(
                "io.quarkus.aesh.websocket.runtime.health.AeshWebSocketHealthCheck",
                config.enabled() && config.healthEnabled());
    }

    @BuildStep
    @Produce(ArtifactResultBuildItem.class)
    void warnIfInsecureInProduction(AeshWebSocketConfig config,
            LaunchModeBuildItem launchMode) {
        if (config.enabled() && launchMode.getLaunchMode() == LaunchMode.NORMAL) {
            if (config.rolesAllowed().isEmpty() && !config.authenticated()) {
                LOG.warn("Aesh WebSocket terminal is enabled in production without " +
                        "authentication. Set 'quarkus.aesh.websocket.roles-allowed' or " +
                        "'quarkus.aesh.websocket.authenticated=true' to secure the endpoint.");
            }
        }
    }
}
