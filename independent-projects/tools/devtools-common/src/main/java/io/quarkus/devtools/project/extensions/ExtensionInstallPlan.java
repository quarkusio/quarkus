package io.quarkus.devtools.project.extensions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import io.quarkus.maven.dependency.ArtifactCoords;
import io.quarkus.maven.dependency.ArtifactKey;

public class ExtensionInstallPlan {

    public static final ExtensionInstallPlan EMPTY = new ExtensionInstallPlan(
            Collections.emptySet(),
            Collections.emptySet(),
            Collections.emptySet(),
            Collections.emptySet(),
            Collections.emptySet(),
            Collections.emptyMap());

    private final Set<ArtifactCoords> platforms;
    private final Set<ArtifactCoords> managedExtensions;
    private final Set<ArtifactCoords> independentExtensions;
    private final Collection<String> unmatchedKeywords;
    private final Collection<String> invalidKeywords;
    private final Map<ArtifactKey, ExtensionScope> scopes;

    private ExtensionInstallPlan(Set<ArtifactCoords> platforms,
            Set<ArtifactCoords> managedExtensions,
            Set<ArtifactCoords> independentExtensions,
            Collection<String> unmatchedKeywords,
            Collection<String> invalidKeywords,
            Map<ArtifactKey, ExtensionScope> scopes) {
        this.platforms = platforms;
        this.managedExtensions = managedExtensions;
        this.independentExtensions = independentExtensions;
        this.unmatchedKeywords = unmatchedKeywords;
        this.invalidKeywords = invalidKeywords;
        this.scopes = scopes;
    }

    public boolean isNotEmpty() {
        return !this.platforms.isEmpty() || !this.managedExtensions.isEmpty()
                || !this.independentExtensions.isEmpty();
    }

    public boolean isInstallable() {
        return isNotEmpty() && unmatchedKeywords.isEmpty();
    }

    /**
     * @return a {@link Collection} of all extensions contained in this object
     */
    public Collection<ArtifactCoords> toCollection() {
        Set<ArtifactCoords> result = new LinkedHashSet<>();
        result.addAll(getPlatforms());
        result.addAll(getManagedExtensions());
        result.addAll(getIndependentExtensions());
        return result;
    }

    /**
     * @return Platforms (BOMs) to be added to the build descriptor
     */
    public Collection<ArtifactCoords> getPlatforms() {
        return platforms;
    }

    /**
     * @return Extensions that are included in the platforms returned in {@link #getPlatforms()},
     *         therefore setting the version is not required.
     */
    public Collection<ArtifactCoords> getManagedExtensions() {
        return managedExtensions;
    }

    /**
     * @return Extensions that do not exist in any platform, the version MUST be set in the build descriptor
     */
    public Collection<ArtifactCoords> getIndependentExtensions() {
        return independentExtensions;
    }

    /**
     * @param extension an extension contained in this plan
     * @return the scope the extension should be added with, {@link ExtensionScope#ALL} unless another scope was requested
     */
    public ExtensionScope getScope(ArtifactCoords extension) {
        return scopes.getOrDefault(extension.getKey(), ExtensionScope.ALL);
    }

    public Collection<String> getUnmatchedKeywords() {
        return unmatchedKeywords;
    }

    public Collection<String> getInvalidKeywords() {
        return invalidKeywords;
    }

    @Override
    public String toString() {
        return "InstallRequest{" +
                "platforms=" + platforms +
                ", managedExtensions=" + managedExtensions +
                ", independentExtensions=" + independentExtensions +
                ", unmatchedKeywords=" + unmatchedKeywords +
                ", invalidKeywords=" + invalidKeywords +
                ", scopes=" + scopes +
                '}';
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {

        private final Set<ArtifactCoords> platforms = new LinkedHashSet<>();
        private final Set<ArtifactCoords> extensionsInPlatforms = new LinkedHashSet<>();
        private final Set<ArtifactCoords> independentExtensions = new LinkedHashSet<>();
        private final Collection<String> unmatchedKeywords = new ArrayList<>();
        private final Collection<String> invalidKeywords = new ArrayList<>();
        private final Map<ArtifactKey, ExtensionScope> scopes = new HashMap<>();

        public ExtensionInstallPlan build() {
            return new ExtensionInstallPlan(platforms, extensionsInPlatforms, independentExtensions, unmatchedKeywords,
                    invalidKeywords, scopes);
        }

        public Builder addIndependentExtension(ArtifactCoords artifactCoords) {
            return addIndependentExtension(artifactCoords, ExtensionScope.ALL);
        }

        public Builder addIndependentExtension(ArtifactCoords artifactCoords, ExtensionScope scope) {
            this.independentExtensions.add(artifactCoords);
            setScope(artifactCoords, scope);
            return this;
        }

        public Builder addManagedExtension(ArtifactCoords artifactCoords) {
            return addManagedExtension(artifactCoords, ExtensionScope.ALL);
        }

        public Builder addManagedExtension(ArtifactCoords artifactCoords, ExtensionScope scope) {
            this.extensionsInPlatforms.add(artifactCoords);
            setScope(artifactCoords, scope);
            return this;
        }

        private void setScope(ArtifactCoords artifactCoords, ExtensionScope scope) {
            if (scope == null || scope == ExtensionScope.ALL) {
                this.scopes.remove(artifactCoords.getKey());
            } else {
                this.scopes.put(artifactCoords.getKey(), scope);
            }
        }

        public Builder addPlatform(ArtifactCoords artifactCoords) {
            this.platforms.add(artifactCoords);
            return this;
        }

        public Builder addUnmatchedKeyword(String unmatchedKeyword) {
            this.unmatchedKeywords.add(unmatchedKeyword);
            return this;
        }

        public Builder addInvalidKeyword(String invalidKeyword) {
            this.invalidKeywords.add(invalidKeyword);
            return this;
        }

        public boolean hasExtensionInPlatform() {
            return !this.extensionsInPlatforms.isEmpty();
        }
    }
}
