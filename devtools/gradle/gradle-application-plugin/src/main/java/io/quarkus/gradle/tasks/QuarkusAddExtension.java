package io.quarkus.gradle.tasks;

import static java.util.Arrays.stream;
import static java.util.stream.Collectors.toSet;

import java.util.List;
import java.util.Set;

import org.gradle.api.GradleException;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;
import org.gradle.work.DisableCachingByDefault;

import io.quarkus.devtools.commands.AddExtensions;
import io.quarkus.devtools.project.extensions.ExtensionScope;

@DisableCachingByDefault(because = "Not cacheable")
public abstract class QuarkusAddExtension extends QuarkusPlatformTask {

    public QuarkusAddExtension() {
        super("Adds Quarkus extensions specified by the user to the project.");
    }

    private List<String> extensionsToAdd;

    private String scope;

    @Option(option = "extensions", description = "Configures the extensions to be added.")
    public void setExtensionsToAdd(List<String> extensionsToAdd) {
        this.extensionsToAdd = extensionsToAdd;
    }

    @Input
    public List<String> getExtensionsToAdd() {
        return extensionsToAdd;
    }

    @Option(option = "scope", description = "Configures the scope of the extensions to be added: all (default) or test.")
    public void setScope(String scope) {
        this.scope = scope;
    }

    @Input
    @Optional
    public String getScope() {
        return scope;
    }

    @TaskAction
    public void addExtension() {
        Set<String> extensionsSet = getExtensionsToAdd()
                .stream()
                .flatMap(ext -> stream(ext.split(",")))
                .map(String::trim)
                .collect(toSet());

        final ExtensionScope extensionScope;
        try {
            extensionScope = getScope() == null || getScope().isBlank()
                    ? ExtensionScope.ALL
                    : ExtensionScope.fromString(getScope());
        } catch (IllegalArgumentException e) {
            throw new GradleException(e.getMessage(), e);
        }

        try {
            AddExtensions addExtensions = new AddExtensions(getQuarkusProject(false))
                    .extensions(extensionsSet)
                    .scope(extensionScope);
            addExtensions.execute();
        } catch (Exception e) {
            throw new GradleException("Failed to add extensions " + getExtensionsToAdd(), e);
        }
    }
}
