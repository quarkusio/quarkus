package io.quarkus.hibernate.orm.runtime.boot;

import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

import jakarta.persistence.FetchType;
import jakarta.persistence.PersistenceUnitTransactionType;
import jakarta.persistence.SharedCacheMode;
import jakarta.persistence.ValidationMode;

import org.hibernate.bytecode.enhance.spi.EnhancementModel;
import org.hibernate.bytecode.enhance.spi.EnhancementOptions;
import org.hibernate.bytecode.spi.BytecodeProvider;
import org.hibernate.bytecode.spi.ClassTransformer;
import org.hibernate.jpa.boot.spi.PersistenceUnitDescriptor;

import io.quarkus.hibernate.orm.runtime.HibernateOrmPersistenceUnitProviderHelper;
import io.quarkus.hibernate.orm.runtime.QuarkusPersistenceUnitProviderHelper;
import io.quarkus.runtime.annotations.RecordableConstructor;

public final class QuarkusPersistenceUnitDescriptor implements PersistenceUnitDescriptor {

    private final String name;
    private final QuarkusPersistenceUnitProviderHelper providerHelper;
    private final String providerClassName;
    private final boolean useQuotedIdentifiers;
    private final PersistenceUnitTransactionType persistenceUnitTransactionType;
    private final ValidationMode validationMode;
    private final SharedCacheMode sharedCacheMode;
    private final List<String> managedClassNames;
    private final List<String> managedPackageNames;
    private final List<String> managedModuleDescriptors;
    private final Properties properties;
    private final boolean reactive;

    public QuarkusPersistenceUnitDescriptor(String name,
            QuarkusPersistenceUnitProviderHelper providerHelper,
            PersistenceUnitTransactionType persistenceUnitTransactionType,
            List<String> managedClassNames,
            List<String> managedPackageNames,
            Properties properties, boolean reactive) {
        this(name, providerHelper, persistenceUnitTransactionType, managedClassNames, managedPackageNames,
                List.of(), properties, reactive);
    }

    public QuarkusPersistenceUnitDescriptor(String name, QuarkusPersistenceUnitProviderHelper providerHelper,
            PersistenceUnitTransactionType persistenceUnitTransactionType, List<String> managedClassNames,
            List<String> managedPackageNames, List<String> managedModuleDescriptors, Properties properties, boolean reactive) {
        this(name, providerHelper, null, false, persistenceUnitTransactionType, null, null,
                managedClassNames, managedPackageNames, managedModuleDescriptors, properties, reactive);
    }

    /** @deprecated Internal constructor for recorded bytecode. */
    @Deprecated
    public QuarkusPersistenceUnitDescriptor(String name, QuarkusPersistenceUnitProviderHelper providerHelper,
            String providerClassName, boolean useQuotedIdentifiers,
            PersistenceUnitTransactionType persistenceUnitTransactionType,
            ValidationMode validationMode, SharedCacheMode sharedCacheMode, List<String> managedClassNames,
            List<String> managedPackageNames, Properties properties, boolean reactive) {
        this(name, providerHelper, providerClassName, useQuotedIdentifiers, persistenceUnitTransactionType, validationMode,
                sharedCacheMode, managedClassNames, managedPackageNames, List.of(), properties, reactive);
    }

    /**
     * @deprecated Do not use directly: this should be considered an internal constructor,
     *             as we're trusting all parameters.
     *             Useful for serialization to bytecode (which requires the constructor to be public).
     */
    @Deprecated
    @RecordableConstructor
    public QuarkusPersistenceUnitDescriptor(String name,
            QuarkusPersistenceUnitProviderHelper providerHelper,
            String providerClassName, boolean useQuotedIdentifiers,
            PersistenceUnitTransactionType persistenceUnitTransactionType,
            ValidationMode validationMode, SharedCacheMode sharedCacheMode, List<String> managedClassNames,
            List<String> managedPackageNames, List<String> managedModuleDescriptors,
            Properties properties, boolean reactive) {
        this.name = name;
        this.providerHelper = providerHelper;
        this.providerClassName = providerClassName;
        this.useQuotedIdentifiers = useQuotedIdentifiers;
        this.persistenceUnitTransactionType = persistenceUnitTransactionType;
        this.validationMode = validationMode;
        this.sharedCacheMode = sharedCacheMode;
        this.managedClassNames = managedClassNames;
        this.managedPackageNames = managedPackageNames;
        this.managedModuleDescriptors = managedModuleDescriptors;
        this.properties = properties;
        this.reactive = reactive;
    }

    /**
     * Converts a generic PersistenceUnitDescriptor into one of this specific type, and validates that
     * several options that Quarkus does not support are not set.
     *
     * @param toClone the descriptor to clone
     * @return a new instance of LightPersistenceXmlDescriptor
     * @throws UnsupportedOperationException on unsupported configurations
     */
    @SuppressWarnings("deprecated")
    public static QuarkusPersistenceUnitDescriptor validateAndReadFrom(PersistenceUnitDescriptor toClone) {
        if (toClone instanceof QuarkusPersistenceUnitDescriptor) {
            return (QuarkusPersistenceUnitDescriptor) toClone;
        }
        return validateAndReadFrom(toClone,
                toClone.getAllClassNames(), toClone.getAllPackageDescriptors(), toClone.getAllModuleDescriptors());
    }

    public static QuarkusPersistenceUnitDescriptor validateAndReadFrom(PersistenceUnitDescriptor toClone,
            List<String> managedClassNames, List<String> managedPackageNames) {
        return validateAndReadFrom(toClone, managedClassNames, managedPackageNames, toClone.getAllModuleDescriptors());
    }

    @SuppressWarnings("deprecated")
    public static QuarkusPersistenceUnitDescriptor validateAndReadFrom(PersistenceUnitDescriptor toClone,
            List<String> managedClassNames, List<String> managedPackageNames, List<String> managedModuleDescriptors) {
        Objects.requireNonNull(toClone);
        verifyIgnoredFields(toClone);
        return new QuarkusPersistenceUnitDescriptor(toClone.getName(),
                new HibernateOrmPersistenceUnitProviderHelper(),
                toClone.getProviderClassName(),
                toClone.isUseQuotedIdentifiers(),
                toClone.getPersistenceUnitTransactionType(), toClone.getValidationMode(), toClone.getSharedCacheMode(),
                Collections.unmodifiableList(managedClassNames),
                Collections.unmodifiableList(managedPackageNames),
                Collections.unmodifiableList(managedModuleDescriptors),
                toClone.getProperties(), false);
    }

    @Override
    public URL getPersistenceUnitRootUrl() {
        return null;
    }

    @Override
    public String getName() {
        return name;
    }

    public QuarkusPersistenceUnitProviderHelper getProviderHelper() {
        return providerHelper;
    }

    @Override
    public String getProviderClassName() {
        return providerClassName;
    }

    @Override
    public boolean isUseQuotedIdentifiers() {
        return useQuotedIdentifiers;
    }

    @Override
    public boolean isExcludeUnlistedClasses() {
        // enforced
        return true;
    }

    @Override
    public FetchType getDefaultToOneFetchType() {
        return null;
    }

    @Override
    public PersistenceUnitTransactionType getPersistenceUnitTransactionType() {
        return persistenceUnitTransactionType;
    }

    @Override
    public ValidationMode getValidationMode() {
        return validationMode;
    }

    @Override
    public SharedCacheMode getSharedCacheMode() {
        return sharedCacheMode;
    }

    @Override
    public List<String> getManagedClassNames() {
        return managedClassNames;
    }

    public List<String> getManagedPackageNames() {
        return managedPackageNames;
    }

    @Override
    public List<String> getManagedPackageDescriptors() {
        return managedPackageNames;
    }

    @Override
    public List<String> getManagedModuleDescriptors() {
        return managedModuleDescriptors;
    }

    @Override
    public List<String> getAllClassNames() {
        return managedClassNames;
    }

    @Override
    public List<String> getMappingFileNames() {
        // Mapping files can safely be ignored, see verifyIgnoredFields().
        return Collections.emptyList();
    }

    @Override
    public List<URL> getJarFileUrls() {
        return Collections.emptyList();
    }

    @Override
    public Object getNonJtaDataSource() {
        return null;
    }

    @Override
    public Object getJtaDataSource() {
        // TODO: we should include the name of the datasource
        return null;
    }

    @Override
    public Properties getProperties() {
        return properties;
    }

    @Override
    public ClassLoader getClassLoader() {
        // enforced
        return null;
    }

    @Override
    public ClassLoader getTempClassLoader() {
        // enforced
        return null;
    }

    @Override
    public boolean isClassTransformerRegistrationDisabled() {
        return true;
    }

    public boolean isReactive() {
        return reactive;
    }

    @Override
    public ClassTransformer pushClassTransformer(final EnhancementModel enhancementModel,
            final EnhancementOptions enhancementOptions, final BytecodeProvider bytecodeProvider) {
        throw new UnsupportedOperationException("has never been supported");
    }

    private static void verifyIgnoredFields(final PersistenceUnitDescriptor toClone) {
        // This one needs to be ignored:
        // if ( toClone.getPersistenceUnitRootUrl() != null ) {
        // throw new UnsupportedOperationException( "Value found for
        // #getPersistenceUnitRootUrl : not supported yet" );
        // }

        // getMappingFiles() is ignored and replaced with an empty list,
        // because we don't need Hibernate ORM to parse the mappings files:
        // they are parsed at compile time and side-loaded during static init.

        if (toClone.getJarFileUrls() != null && !toClone.getJarFileUrls().isEmpty()) {
            throw new UnsupportedOperationException("Value found for #getJarFileUrls : not supported yet");
        }
        if (toClone.getJtaDataSource() != null) {
            throw new UnsupportedOperationException("Value found for #getJtaDataSource : not supported yet");
        }
        if (toClone.getNonJtaDataSource() != null) {
            throw new UnsupportedOperationException("Value found for #getNonJtaDataSource : not supported");
        }
    }

    @Override
    public String toString() {
        return "QuarkusPersistenceUnitDescriptor{" +
                "name='" + name + '\'' +
                ", providerClassName='" + providerClassName + '\'' +
                ", useQuotedIdentifiers=" + useQuotedIdentifiers +
                ", transactionType=" + persistenceUnitTransactionType +
                ", validationMode=" + validationMode +
                ", sharedCacheMode=" + sharedCacheMode +
                ", managedClassNames=" + managedClassNames +
                ", managedPackageNames=" + managedPackageNames +
                ", properties=" + properties +
                ", isReactive=" + reactive +
                '}';
    }
}
