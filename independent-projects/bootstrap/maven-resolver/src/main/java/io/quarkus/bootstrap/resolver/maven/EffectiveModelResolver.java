package io.quarkus.bootstrap.resolver.maven;

import java.util.List;

import org.apache.maven.model.License;
import org.apache.maven.model.MailingList;
import org.apache.maven.model.Model;
import org.eclipse.aether.repository.RemoteRepository;

import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.sbom.PomMetadata;
import io.quarkus.sbom.PomMetadataResolver;

public interface EffectiveModelResolver {

    static EffectiveModelResolver of(MavenArtifactResolver resolver) {
        return new DefaultEffectiveModelResolver(resolver);
    }

    default Model resolveEffectiveModel(ArtifactCoords coords) {
        return resolveEffectiveModel(coords, List.of());
    }

    Model resolveEffectiveModel(ArtifactCoords coords, List<RemoteRepository> repos);

    /**
     * Adapts this resolver to the build-tool-neutral {@link PomMetadataResolver} consumed by SBOM
     * generation, which must not depend on the Maven model API.
     *
     * @return a resolver returning {@link PomMetadata} instead of a Maven {@code Model}
     */
    default PomMetadataResolver asPomMetadataResolver() {
        return coords -> toPomMetadata(resolveEffectiveModel(coords));
    }

    /**
     * Maps a Maven model to build-tool-neutral POM metadata.
     *
     * @param model the Maven model, possibly null
     * @return the mapped metadata, or null if {@code model} is null
     */
    static PomMetadata toPomMetadata(Model model) {
        if (model == null) {
            return null;
        }
        var builder = PomMetadata.builder()
                .setDescription(model.getDescription())
                .setUrl(model.getUrl());
        if (model.getOrganization() != null) {
            builder.setPublisher(model.getOrganization().getName());
        }
        if (model.getLicenses() != null) {
            for (License license : model.getLicenses()) {
                builder.addLicense(license.getName(), license.getUrl());
            }
        }
        if (model.getCiManagement() != null) {
            builder.setCiManagementUrl(model.getCiManagement().getUrl());
        }
        var distribution = model.getDistributionManagement();
        if (distribution != null) {
            builder.setDistributionDownloadUrl(distribution.getDownloadUrl());
            if (distribution.getRepository() != null) {
                builder.setDistributionRepositoryUrl(distribution.getRepository().getUrl());
            }
        }
        if (model.getIssueManagement() != null) {
            builder.setIssueManagementUrl(model.getIssueManagement().getUrl());
        }
        if (model.getMailingLists() != null) {
            for (MailingList list : model.getMailingLists()) {
                var url = list.getArchive();
                if (url == null) {
                    url = list.getSubscribe();
                }
                // a mailing list may declare neither; the consumer only ever used a non-null URL
                if (url != null) {
                    builder.addMailingListUrl(url);
                }
            }
        }
        if (model.getScm() != null) {
            builder.setScmUrl(model.getScm().getUrl());
        }
        return builder.build();
    }
}
