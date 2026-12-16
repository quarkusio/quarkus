package io.quarkus.bootstrap.resolver.maven;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.apache.maven.model.CiManagement;
import org.apache.maven.model.DeploymentRepository;
import org.apache.maven.model.DistributionManagement;
import org.apache.maven.model.IssueManagement;
import org.apache.maven.model.License;
import org.apache.maven.model.MailingList;
import org.apache.maven.model.Model;
import org.apache.maven.model.Organization;
import org.apache.maven.model.Scm;
import org.junit.jupiter.api.Test;

import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.sbom.PomMetadata;
import io.quarkus.sbom.PomMetadataResolver;

class EffectiveModelResolverTest {

    @Test
    void toPomMetadataReturnsNullForNullModel() {
        assertThat(EffectiveModelResolver.toPomMetadata(null)).isNull();
    }

    @Test
    void toPomMetadataHandlesEmptyModel() {
        PomMetadata metadata = EffectiveModelResolver.toPomMetadata(new Model());

        assertThat(metadata).isNotNull();
        assertThat(metadata.publisher()).isNull();
        assertThat(metadata.description()).isNull();
        assertThat(metadata.licenses()).isEmpty();
        assertThat(metadata.url()).isNull();
        assertThat(metadata.ciManagementUrl()).isNull();
        assertThat(metadata.distributionDownloadUrl()).isNull();
        assertThat(metadata.distributionRepositoryUrl()).isNull();
        assertThat(metadata.issueManagementUrl()).isNull();
        assertThat(metadata.mailingListUrls()).isEmpty();
        assertThat(metadata.scmUrl()).isNull();
    }

    @Test
    void toPomMetadataMapsAllFields() {
        Model model = new Model();
        Organization org = new Organization();
        org.setName("Acme Corp");
        model.setOrganization(org);
        model.setDescription("Acme library");
        model.setUrl("https://acme.example.com");

        License apache = new License();
        apache.setName("Apache-2.0");
        apache.setUrl("https://www.apache.org/licenses/LICENSE-2.0");
        License urlOnly = new License();
        urlOnly.setUrl("https://opensource.org/licenses/MIT");
        model.setLicenses(List.of(apache, urlOnly));

        CiManagement ci = new CiManagement();
        ci.setUrl("https://ci.acme.example.com");
        model.setCiManagement(ci);

        DistributionManagement dist = new DistributionManagement();
        dist.setDownloadUrl("https://downloads.acme.example.com");
        DeploymentRepository repo = new DeploymentRepository();
        repo.setUrl("https://repo.acme.example.com/releases");
        dist.setRepository(repo);
        model.setDistributionManagement(dist);

        IssueManagement issues = new IssueManagement();
        issues.setUrl("https://issues.acme.example.com");
        model.setIssueManagement(issues);

        MailingList withArchiveAndSubscribe = new MailingList();
        withArchiveAndSubscribe.setArchive("https://lists.acme.example.com/dev");
        withArchiveAndSubscribe.setSubscribe("mailto:dev-subscribe@acme.example.com");

        MailingList withSubscribeOnly = new MailingList();
        withSubscribeOnly.setSubscribe("mailto:users-subscribe@acme.example.com");

        MailingList withNeither = new MailingList();
        withNeither.setName("Empty list");

        model.setMailingLists(List.of(withArchiveAndSubscribe, withSubscribeOnly, withNeither));

        Scm scm = new Scm();
        scm.setUrl("https://github.com/acme/acme-lib");
        model.setScm(scm);

        PomMetadata metadata = EffectiveModelResolver.toPomMetadata(model);

        assertThat(metadata.publisher()).isEqualTo("Acme Corp");
        assertThat(metadata.description()).isEqualTo("Acme library");
        assertThat(metadata.licenses()).containsExactly(
                new PomMetadata.PomLicense("Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0"),
                new PomMetadata.PomLicense(null, "https://opensource.org/licenses/MIT"));
        assertThat(metadata.url()).isEqualTo("https://acme.example.com");
        assertThat(metadata.ciManagementUrl()).isEqualTo("https://ci.acme.example.com");
        assertThat(metadata.distributionDownloadUrl()).isEqualTo("https://downloads.acme.example.com");
        assertThat(metadata.distributionRepositoryUrl()).isEqualTo("https://repo.acme.example.com/releases");
        assertThat(metadata.issueManagementUrl()).isEqualTo("https://issues.acme.example.com");
        assertThat(metadata.mailingListUrls()).containsExactly(
                "https://lists.acme.example.com/dev",
                "mailto:users-subscribe@acme.example.com");
        assertThat(metadata.scmUrl()).isEqualTo("https://github.com/acme/acme-lib");
    }

    @Test
    void toPomMetadataHandlesDistributionManagementWithoutRepository() {
        Model model = new Model();
        DistributionManagement dist = new DistributionManagement();
        dist.setDownloadUrl("https://downloads.acme.example.com");
        model.setDistributionManagement(dist);

        PomMetadata metadata = EffectiveModelResolver.toPomMetadata(model);

        assertThat(metadata.distributionDownloadUrl()).isEqualTo("https://downloads.acme.example.com");
        assertThat(metadata.distributionRepositoryUrl()).isNull();
    }

    @Test
    void asPomMetadataResolverDelegatesAndMapsResult() {
        Model model = new Model();
        model.setDescription("Resolved description");

        EffectiveModelResolver effectiveModelResolver = (coords, repos) -> {
            assertThat(repos).isEmpty();
            return "acme-lib".equals(coords.getArtifactId()) ? model : null;
        };

        PomMetadataResolver adapter = effectiveModelResolver.asPomMetadataResolver();

        PomMetadata resolved = adapter.resolvePomMetadata(ArtifactCoords.jar("org.acme", "acme-lib", "1.0.0"));
        assertThat(resolved).isNotNull();
        assertThat(resolved.description()).isEqualTo("Resolved description");

        assertThat(adapter.resolvePomMetadata(ArtifactCoords.jar("org.acme", "missing", "1.0.0"))).isNull();
    }
}
