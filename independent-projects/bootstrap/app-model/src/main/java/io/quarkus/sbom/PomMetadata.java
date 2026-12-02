package io.quarkus.sbom;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Metadata about a software component read from its POM, in a build-tool-neutral form.
 * <p>
 * This exists so that SBOM generation can consume effective POM information without depending on
 * the Maven model API. It deliberately mirrors the POM element names rather than the shape of the
 * SBOM output, because mapping a URL to an SBOM external reference type depends on the target SBOM
 * schema version, which is known only to the generator.
 * <p>
 * Every value is optional and may be null, or empty in the case of the lists. Instances are
 * immutable and constructed via {@link #builder()}.
 */
public final class PomMetadata {

    private final String publisher;
    private final String description;
    private final List<PomLicense> licenses;
    private final String url;
    private final String ciManagementUrl;
    private final String distributionDownloadUrl;
    private final String distributionRepositoryUrl;
    private final String issueManagementUrl;
    private final List<String> mailingListUrls;
    private final String scmUrl;

    private PomMetadata(Builder builder) {
        this.publisher = builder.publisher;
        this.description = builder.description;
        this.licenses = builder.licenses == null || builder.licenses.isEmpty()
                ? List.of()
                : List.copyOf(builder.licenses);
        this.url = builder.url;
        this.ciManagementUrl = builder.ciManagementUrl;
        this.distributionDownloadUrl = builder.distributionDownloadUrl;
        this.distributionRepositoryUrl = builder.distributionRepositoryUrl;
        this.issueManagementUrl = builder.issueManagementUrl;
        this.mailingListUrls = builder.mailingListUrls == null || builder.mailingListUrls.isEmpty()
                ? List.of()
                : List.copyOf(builder.mailingListUrls);
        this.scmUrl = builder.scmUrl;
    }

    /**
     * Creates a new builder for constructing {@link PomMetadata} instances.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return the publishing organization, or null
     */
    public String publisher() {
        return publisher;
    }

    /**
     * @return the component description, or null
     */
    public String description() {
        return description;
    }

    /**
     * @return the declared licenses, never null
     */
    public List<PomLicense> licenses() {
        return licenses;
    }

    /**
     * @return the project URL, or null
     */
    public String url() {
        return url;
    }

    /**
     * @return the continuous integration system URL, or null
     */
    public String ciManagementUrl() {
        return ciManagementUrl;
    }

    /**
     * @return the distribution download URL, or null
     */
    public String distributionDownloadUrl() {
        return distributionDownloadUrl;
    }

    /**
     * @return the distribution repository URL, or null
     */
    public String distributionRepositoryUrl() {
        return distributionRepositoryUrl;
    }

    /**
     * @return the issue tracker URL, or null
     */
    public String issueManagementUrl() {
        return issueManagementUrl;
    }

    /**
     * @return the mailing list URLs, never null
     */
    public List<String> mailingListUrls() {
        return mailingListUrls;
    }

    /**
     * @return the source control URL, or null
     */
    public String scmUrl() {
        return scmUrl;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PomMetadata that)) {
            return false;
        }
        return Objects.equals(publisher, that.publisher)
                && Objects.equals(description, that.description)
                && Objects.equals(licenses, that.licenses)
                && Objects.equals(url, that.url)
                && Objects.equals(ciManagementUrl, that.ciManagementUrl)
                && Objects.equals(distributionDownloadUrl, that.distributionDownloadUrl)
                && Objects.equals(distributionRepositoryUrl, that.distributionRepositoryUrl)
                && Objects.equals(issueManagementUrl, that.issueManagementUrl)
                && Objects.equals(mailingListUrls, that.mailingListUrls)
                && Objects.equals(scmUrl, that.scmUrl);
    }

    @Override
    public int hashCode() {
        return Objects.hash(publisher, description, licenses, url, ciManagementUrl,
                distributionDownloadUrl, distributionRepositoryUrl, issueManagementUrl,
                mailingListUrls, scmUrl);
    }

    @Override
    public String toString() {
        return "PomMetadata{"
                + "publisher='" + publisher + '\''
                + ", description='" + description + '\''
                + ", licenses=" + licenses
                + ", url='" + url + '\''
                + ", ciManagementUrl='" + ciManagementUrl + '\''
                + ", distributionDownloadUrl='" + distributionDownloadUrl + '\''
                + ", distributionRepositoryUrl='" + distributionRepositoryUrl + '\''
                + ", issueManagementUrl='" + issueManagementUrl + '\''
                + ", mailingListUrls=" + mailingListUrls
                + ", scmUrl='" + scmUrl + '\''
                + '}';
    }

    /**
     * Builder for constructing {@link PomMetadata} instances.
     */
    public static final class Builder {

        private String publisher;
        private String description;
        private List<PomLicense> licenses;
        private String url;
        private String ciManagementUrl;
        private String distributionDownloadUrl;
        private String distributionRepositoryUrl;
        private String issueManagementUrl;
        private List<String> mailingListUrls;
        private String scmUrl;

        private Builder() {
        }

        public Builder setPublisher(String publisher) {
            this.publisher = publisher;
            return this;
        }

        public Builder setDescription(String description) {
            this.description = description;
            return this;
        }

        public Builder setLicenses(Collection<PomLicense> licenses) {
            this.licenses = licenses == null ? null : new ArrayList<>(licenses);
            return this;
        }

        public Builder addLicense(PomLicense license) {
            Objects.requireNonNull(license, "license is null");
            if (licenses == null) {
                licenses = new ArrayList<>();
            }
            licenses.add(license);
            return this;
        }

        public Builder addLicense(String name, String url) {
            return addLicense(new PomLicense(name, url));
        }

        public Builder setUrl(String url) {
            this.url = url;
            return this;
        }

        public Builder setCiManagementUrl(String ciManagementUrl) {
            this.ciManagementUrl = ciManagementUrl;
            return this;
        }

        public Builder setDistributionDownloadUrl(String distributionDownloadUrl) {
            this.distributionDownloadUrl = distributionDownloadUrl;
            return this;
        }

        public Builder setDistributionRepositoryUrl(String distributionRepositoryUrl) {
            this.distributionRepositoryUrl = distributionRepositoryUrl;
            return this;
        }

        public Builder setIssueManagementUrl(String issueManagementUrl) {
            this.issueManagementUrl = issueManagementUrl;
            return this;
        }

        public Builder setMailingListUrls(Collection<String> mailingListUrls) {
            this.mailingListUrls = mailingListUrls == null ? null : new ArrayList<>(mailingListUrls);
            return this;
        }

        public Builder addMailingListUrl(String mailingListUrl) {
            Objects.requireNonNull(mailingListUrl, "mailingListUrl is null");
            if (mailingListUrls == null) {
                mailingListUrls = new ArrayList<>();
            }
            mailingListUrls.add(mailingListUrl);
            return this;
        }

        public Builder setScmUrl(String scmUrl) {
            this.scmUrl = scmUrl;
            return this;
        }

        public PomMetadata build() {
            return new PomMetadata(this);
        }
    }

    /**
     * A license as declared in a POM.
     * <p>
     * Unlike {@link LicenseInfo}, the name is allowed to be null, because a POM may declare a
     * license by URL alone.
     *
     * @param name the license name, or null
     * @param url the license URL, or null
     */
    public record PomLicense(String name, String url) {
    }
}
