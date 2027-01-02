package io.quarkus.cli;

import io.quarkus.devtools.project.extensions.ExtensionScope;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.TypeConversionException;

public class ExtensionScopeConverter implements ITypeConverter<ExtensionScope> {

    @Override
    public ExtensionScope convert(String value) {
        try {
            return ExtensionScope.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new TypeConversionException(e.getMessage());
        }
    }
}
