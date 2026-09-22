package io.quarkus.hibernate.orm.deployment;

import java.nio.charset.Charset;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;

import org.hibernate.id.enhanced.StandardOptimizerDescriptor;

import io.quarkus.runtime.annotations.ConfigDocDefault;
import io.quarkus.runtime.annotations.ConfigDocIgnore;
import io.quarkus.runtime.annotations.ConfigDocMapKey;
import io.quarkus.runtime.annotations.ConfigDocSection;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.quarkus.runtime.configuration.TrimmedStringConverter;
import io.smallrye.config.WithConverter;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;
import io.smallrye.config.WithParentName;

//@deprecated Use {@code TypeContributor}, {@code FunctionContributor}, or {@code AdditionalMappingContributor} instead.
@ConfigGroup
public interface HibernateOrmConfigPersistenceUnit {

    /**
     * The name of the datasource which this persistence unit uses.
     * <p>
     * If undefined, it will use the default datasource.
     */
    Optional<@WithConverter(TrimmedStringConverter.class) String> datasource();

    /**
     * The name of an external client (e.g. a MongoDB client) that this persistence unit connects to.
     * <p>
     * When set, the persistence unit does not use a JDBC datasource but instead relies on
     * an extension (such as {@code quarkus-mongodb-hibernate}) to provide the connection.
     * That extension must produce a
     * {@link io.quarkus.hibernate.orm.deployment.spi.PersistenceUnitClientResolverBuildItem
     * PersistenceUnitClientResolverBuildItem}
     * to configure the dialect and connection properties.
     * <p>
     * Mutually exclusive with {@link #datasource()}.
     */
    Optional<@WithConverter(TrimmedStringConverter.class) String> client();

    /**
     * The packages in which the entities affected to this persistence unit are located.
     */
    Optional<Set<@WithConverter(TrimmedStringConverter.class) String>> packages();

    /**
     * Dialect related configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitDialect dialect();

    /**
     * Schema management configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitSchemaManagement schemaManagement();

    /**
     * Data management configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitDataManagement dataManagement();

    // @formatter:off
    /**
     * Paths to files containing the SQL statements to execute when Hibernate ORM starts.
     *
     * The files are retrieved from the classpath resources,
     * so they must be located in the resources directory (e.g. `src/main/resources`).
     *
     * When set to a script, this property replaces both `quarkus.hibernate-orm.schema-management.init-script`
     * and `quarkus.hibernate-orm.data-management.init-script`,
     * and the scripts are only executed when Hibernate ORM creates the schema, in every launch mode.
     * It cannot be combined with those properties or their default files (`schema.sql`, `data.sql`),
     * nor with `quarkus.hibernate-orm.data-management.strategy`.
     * When set to `no-file`, those properties and their default files apply.
     *
     * In dev and test modes, an `import.sql` file in the classpath has the same effect as setting this property
     * to `import.sql`.
     * To stop using it, move its statements to `data.sql` if they load data and/or to `schema.sql`
     * if they complete the schema, then delete it, or set this property to `no-file`.
     *
     * If you need different SQL statements between dev mode, test (`@QuarkusTest`) and in production, use Quarkus
     * https://quarkus.io/guides/config#configuration-profiles[configuration profiles facility].
     *
     * [source,property]
     * .application.properties
     * ----
     * %dev.quarkus.hibernate-orm.sql-load-script = import-dev.sql
     * %test.quarkus.hibernate-orm.sql-load-script = import-test.sql
     * %prod.quarkus.hibernate-orm.sql-load-script = no-file
     * ----
     *
     * [NOTE]
     * ====
     * Quarkus supports files with SQL statements or comments spread over multiple lines,
     * or `.zip` files containing those files.
     * Each SQL statement must be terminated by a semicolon.
     * ====
     *
     * @deprecated Use `quarkus.hibernate-orm.data-management.init-script` to load data
     *             (executed regardless of how the schema is managed, see `quarkus.hibernate-orm.data-management.strategy`)
     *             or `quarkus.hibernate-orm.schema-management.init-script` to complete the schema
     *             (executed only when Hibernate ORM creates the schema).
     *             Scripts configured with this deprecated property keep their historical behavior:
     *             they are executed only when Hibernate ORM creates the schema.
     * @asciidoclet
     */
    // @formatter:on
    @Deprecated(since = "4.0", forRemoval = true)
    @ConfigDocDefault("import.sql in dev and test modes if it exists in the classpath; no-file otherwise")
    Optional<List<@WithConverter(TrimmedStringConverter.class) String>> sqlLoadScript();

    /**
     * Pluggable strategy contract for applying physical naming rules for database object names.
     *
     * Class name of the Hibernate PhysicalNamingStrategy implementation
     */
    Optional<@WithConverter(TrimmedStringConverter.class) String> physicalNamingStrategy();

    /**
     * Pluggable strategy for applying implicit naming rules when an explicit name is not given.
     *
     * Class name of the Hibernate ImplicitNamingStrategy implementation
     */
    Optional<@WithConverter(TrimmedStringConverter.class) String> implicitNamingStrategy();

    /**
     * XML files to configure the entity mapping, e.g. {@code META-INF/my-orm.xml}.
     * <p>
     * Defaults to `META-INF/orm.xml` if it exists.
     * Pass `no-file` to force Hibernate ORM to ignore `META-INF/orm.xml`.
     */
    @ConfigDocDefault("META-INF/orm.xml if it exists; no-file otherwise")
    Optional<Set<@WithConverter(TrimmedStringConverter.class) String>> mappingFiles();

    /**
     * Mapping configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitMapping mapping();

    /**
     * Query related configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitQuery query();

    /**
     * Database related configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitDatabase database();

    /**
     * JDBC related configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitJdbc jdbc();

    /**
     * Reactive related configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitReactive reactive();

    /**
     * Fetching logic configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitFetch fetch();

    /**
     * Caching configuration
     */
    @ConfigDocSection
    Map<String, HibernateOrmConfigPersistenceUnitCache> cache();

    /**
     * Discriminator related configuration.
     */
    @ConfigDocSection
    HibernateOrmConfigPersistenceUnitDiscriminator discriminator();

    /**
     * Config related to identifier quoting.
     */
    HibernateOrmConfigPersistenceUnitQuoteIdentifiers quoteIdentifiers();

    /**
     * The default in Quarkus is for 2nd level caching to be enabled,
     * and a good implementation is already integrated for you.
     * <p>
     * Just cherry-pick which entities should be using the cache.
     * <p>
     * Set this to false to disable all 2nd level caches.
     */
    @WithDefault("true")
    boolean secondLevelCachingEnabled();

    /**
     * Bean Validation configuration.
     */
    HibernateOrmConfigPersistenceValidation validation();

    /**
     * Defines the method for multi-tenancy (DATABASE, NONE, SCHEMA). The complete list of allowed values is available in the
     * https://javadoc.io/doc/org.hibernate/hibernate-core/5.6.10.Final/org/hibernate/MultiTenancyStrategy.html[Hibernate ORM
     * JavaDoc].
     * The type DISCRIMINATOR is currently not supported. The default value is NONE (no multi-tenancy).
     *
     * @asciidoclet
     */
    Optional<@WithConverter(TrimmedStringConverter.class) String> multitenant();

    /**
     * If hibernate is not auto generating the schema, and Quarkus is running in development mode
     * then Quarkus will attempt to validate the database after startup and print a log message if
     * there are any problems.
     */
    @WithDefault("true")
    boolean validateInDevMode();

    @ConfigDocIgnore
    @ConfigDocMapKey("full-property-key")
    Map<String, String> unsupportedProperties();

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitDialect {

        /**
         * Name of the Hibernate ORM dialect.
         *
         * For xref:datasource.adoc#extensions-and-database-drivers-reference[supported databases],
         * this property does not need to be set explicitly:
         * it is selected automatically based on the datasource,
         * and configured using the xref:datasource.adoc#quarkus-datasource_quarkus-datasource-db-version[DB version set on the
         * datasource]
         * to benefit from the best performance and latest features.
         *
         * If your database does not have a corresponding Quarkus extension,
         * you *will* need to set this property explicitly.
         * In that case, keep in mind that the JDBC driver and Hibernate ORM dialect
         * may not work properly in GraalVM native executables.
         *
         * For built-in dialects, the expected value is one of the names
         * in the link:{hibernate-orm-dialect-docs-url}[official list of dialects],
         * *without* the `Dialect` suffix,
         * for example `Cockroach` for `CockroachDialect`.
         *
         * For third-party dialects, the expected value is the fully-qualified class name,
         * for example `com.acme.hibernate.AcmeDbDialect`.
         *
         * @asciidoclet
         */
        @WithParentName
        @ConfigDocDefault("selected automatically for most popular databases")
        Optional<@WithConverter(TrimmedStringConverter.class) String> dialect();

        /**
         * Configuration specific to Hibernate's Dialect for MariaDB
         */
        MySQLDialectConfig mariadb();

        /**
         * Configuration specific to Hibernate's Dialect for MySQL
         */
        MySQLDialectConfig mysql();

        /**
         * Configuration specific to Hibernate's Dialect for Oracle
         */
        OracleDialectConfig oracle();

        /**
         * Configuration specific to Hibernate's Dialect for Microsoft SQLServer
         */
        SqlServerDialectConfig mssql();
    }

    /**
     * Mapping-related configuration.
     */
    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitMapping {
        /**
         * Timezone configuration.
         */
        Timezone timezone();

        /**
         * Optimizer configuration.
         */
        Id id();

        Duration duration();

        /**
         * Java time configuration.
         */
        JavaTime javaTime();

        /**
         * The preferred JDBC type to use for storing {@link java.time.Instant} values.
         * <p>
         * Can be overridden locally using `@JdbcType`, `@JdbcTypeCode`, and similar annotations.
         * <p>
         * Can also specify the name of the SqlTypes constant field,
         * for example, `quarkus.hibernate-orm.mapping.instant.preferred-jdbc-type=TIMESTAMP`
         * or `quarkus.hibernate-orm.mapping.instant.preferred-jdbc-type=INSTANT`.
         *
         * @asciidoclet
         */
        @WithName("instant.preferred-jdbc-type")
        @ConfigDocDefault("TIMESTAMP")
        Optional<@WithConverter(TrimmedStringConverter.class) String> instantPreferredJdbcType();

        /**
         * The preferred JDBC type to use for storing boolean values.
         * <p>
         * Can be overridden locally using `@JdbcType`, `@JdbcTypeCode`, and similar annotations.
         * <p>
         * Can also specify the name of the SqlTypes constant field,
         * for example, `quarkus.hibernate-orm.mapping.boolean.preferred-jdbc-type=BIT`.
         *
         * @asciidoclet
         */
        @WithName("boolean.preferred-jdbc-type")
        @ConfigDocDefault("BOOLEAN")
        Optional<@WithConverter(TrimmedStringConverter.class) String> booleanPreferredJdbcType();

        /**
         * The preferred JDBC type to use for storing {@link java.util.UUID} values.
         * <p>
         * Can be overridden locally using `@JdbcType`, `@JdbcTypeCode`, and similar annotations.
         * <p>
         * Can also specify the name of the SqlTypes constant field,
         * for example, `quarkus.hibernate-orm.mapping.uuid.preferred-jdbc-type=CHAR`.
         *
         * @asciidoclet
         */
        @WithName("uuid.preferred-jdbc-type")
        @ConfigDocDefault("UUID")
        Optional<@WithConverter(TrimmedStringConverter.class) String> UUIDPreferredJdbcType();

        @ConfigGroup
        interface Timezone {
            /**
             * How to store timezones in the database by default
             * for properties of type `OffsetDateTime` and `ZonedDateTime`.
             *
             * This default may be overridden on a per-property basis using `@TimeZoneStorage`.
             *
             * NOTE: Properties of type `OffsetTime` are https://hibernate.atlassian.net/browse/HHH-16287[not affected by this
             * setting].
             */
            @WithName("default-storage")
            @ConfigDocDefault("default")
            Optional<HibernateTimeZoneStorageType> timeZoneDefaultStorage();
        }

        @ConfigGroup
        interface Id {
            /**
             * Optimizer configuration.
             */
            Optimizer optimizer();

            @ConfigGroup
            interface Optimizer {
                /**
                 * The optimizer to apply to identifier generators
                 * whose optimizer is not configured explicitly.
                 *
                 * Only relevant for table- and sequence-based identifier generators.
                 * Other generators, such as UUID-based generators, will ignore this setting.
                 *
                 * The optimizer is responsible for pooling new identifier values,
                 * in order to reduce the frequency of database calls to retrieve those values
                 * and thereby improve performance.
                 *
                 * @asciidoclet
                 */
                @WithName("default")
                @ConfigDocDefault("pooled-lo")
                // Note this needs to be a build-time property due to
                // org.hibernate.boot.internal.InFlightMetadataCollectorImpl.handleIdentifierValueBinding
                // which may call (indirectly) org.hibernate.id.enhanced.SequenceStructure.buildSequence
                // whose output depends on org.hibernate.id.enhanced.SequenceStructure.applyIncrementSizeToSourceValues
                // which is determined by the optimizer.
                Optional<IdOptimizerType> idOptimizerDefault();
            }
        }

        @ConfigGroup
        interface Duration {

            /**
             * The preferred JDBC type to use for storing {@link java.time.Duration} values.
             * <p>
             * Can be overridden locally using `@JdbcType`, `@JdbcTypeCode`, and similar annotations.
             * <p>
             * Can also specify the name of the SqlTypes constant field,
             * for example, `quarkus.hibernate-orm.mapping.type.preferred_jdbc_type=INTERVAL_SECOND`.
             *
             * @asciidoclet
             */
            @WithName("preferred-jdbc-type")
            @ConfigDocDefault("INTERVAL_SECOND")
            Optional<@WithConverter(TrimmedStringConverter.class) String> durationPreferredJdbcType();
        }

        @ConfigGroup
        interface JavaTime {

            /**
             * Whether to use direct JDBC for `java.time` type handling.
             * <p>
             * When enabled, `java.time` types are passed directly to the JDBC driver
             * via `PreparedStatement.setObject()` / `ResultSet.getObject()`,
             * bypassing conversion to legacy `java.sql` types
             * such as `java.sql.Timestamp`.
             * <p>
             * When disabled (the default), Hibernate converts `java.time` values
             * through `java.sql`/`java.util` types before passing them
             * to the JDBC driver, matching the behavior of Hibernate ORM 7.4 and earlier.
             * <p>
             * *WARNING*: Direct JDBC mode is experimental in Quarkus.
             * Known limitations:
             * * On Oracle, `LocalTime` may shift values on a write/read cycle
             * depending on the JVM timezone.</li>
             * * The `quarkus.hibernate-orm.jdbc.timezone` setting may be ignored
             * for some `java.time` types.</li>
             * * The `quarkus.hibernate-orm.mapping.timezone.default-storage` setting
             * may be ignored for some `java.time` types.</li>
             * </ul>
             *
             * @asciidoclet
             */
            @WithName("use-direct-jdbc")
            @WithDefault("false")
            boolean useDirectJdbc();
        }

    }

    enum HibernateTimeZoneStorageType {
        /**
         * Stores the timestamp and timezone in a column of type `timestamp with time zone`.
         * +
         * Only available on some databases/dialects;
         * if not supported, an exception will be thrown during static initialization.
         *
         * @asciidoclet
         */
        NATIVE,
        /**
         * Does not store the timezone, and loses timezone information upon persisting.
         * +
         * Instead, normalizes the value:
         * * upon persisting to the database, to a timestamp in the JDBC timezone
         * set through `quarkus.hibernate-orm.jdbc.timezone`,
         * or the JVM default timezone if not set.
         * * upon reading back from the database, to the JVM default timezone.
         * +
         * Use this to get the legacy behavior of Quarkus 2 / Hibernate ORM 5 or older.
         *
         * @asciidoclet
         */
        NORMALIZE,
        /**
         * Does not store the timezone, and loses timezone information upon persisting.
         * +
         * Instead, normalizes the value to a timestamp in the UTC timezone.
         *
         * @asciidoclet
         */
        NORMALIZE_UTC,
        /**
         * Stores the timezone in a separate column next to the timestamp column.
         * +
         * Use `@TimeZoneColumn` on the relevant entity property to customize the timezone column.
         *
         * @asciidoclet
         */
        COLUMN,
        /**
         * Equivalent to `native` if supported, `column` otherwise.
         *
         * @asciidoclet
         */
        AUTO,
        /**
         * Equivalent to `native` if supported, `normalize-utc` otherwise.
         *
         * @asciidoclet
         */
        DEFAULT;
    }

    enum IdOptimizerType {
        /**
         * Assumes the value retrieved from the table/sequence is the lower end of the pool.
         *
         * Upon retrieving value `N`, the new pool of identifiers will go from `N` to `N + <allocation size> - 1`, inclusive.
         *
         * @asciidoclet
         */
        POOLED_LO(StandardOptimizerDescriptor.POOLED_LO),
        /**
         * Assumes the value retrieved from the table/sequence is the higher end of the pool.
         *
         * Upon retrieving value `N`, the new pool of identifiers will go from `N - <allocation size>` to `N + <allocation size>
         * - 1`, inclusive.
         *
         * The first value, `1`, is handled differently to avoid negative identifiers.
         *
         * Use this to get the legacy behavior of Quarkus 2 / Hibernate ORM 5 or older.
         *
         * @asciidoclet
         */
        POOLED(StandardOptimizerDescriptor.POOLED),
        /**
         * No optimizer, resulting in a database call each and every time an identifier value is needed from the generator.
         *
         * Not recommended in production environments:
         * may result in degraded performance and/or frequent gaps in identifier values.
         *
         * @asciidoclet
         */
        NONE(StandardOptimizerDescriptor.NONE);

        public final String configName;

        IdOptimizerType(StandardOptimizerDescriptor delegate) {
            configName = delegate.getExternalName();
        }
    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitQuery {

        int DEFAULT_QUERY_PLAN_CACHE_MAX_SIZE = 2048;

        enum NullOrdering {
            /**
             * Null precedence not specified.
             *
             * @asciidoclet
             */
            NONE,
            /**
             * Null values occur at the beginning of the ORDER BY clause.
             *
             * @asciidoclet
             */
            FIRST,
            /**
             * Null values occur at the end of the ORDER BY clause.
             *
             * @asciidoclet
             */
            LAST
        }

        /**
         * The maximum size of the query plan cache.
         * see #{@value org.hibernate.cfg.AvailableSettings#QUERY_PLAN_CACHE_MAX_SIZE}
         */
        @WithDefault("2048")
        int queryPlanCacheMaxSize();

        /**
         * Default precedence of null values in `ORDER BY` clauses.
         *
         * Valid values are: `none`, `first`, `last`.
         *
         * @asciidoclet
         */
        @WithDefault("none")
        NullOrdering defaultNullOrdering();

        /**
         * Enables IN clause parameter padding which improves statement caching.
         */
        @WithDefault("true")
        boolean inClauseParameterPadding();

        /**
         * When limits cannot be applied on the database side,
         * trigger an exception instead of attempting badly-performing in-memory result set limits.
         *
         * When pagination is used in combination with a fetch join applied to a collection or many-valued association,
         * the limit must be applied in-memory instead of on the database.
         * This should be avoided as it typically has terrible performance characteristics.
         *
         * @asciidoclet
         */
        @WithDefault("false")
        boolean failOnPaginationOverCollectionFetch();

    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitDatabase {

        String DEFAULT_CHARSET = "UTF-8";

        /**
         * The charset of the database.
         * <p>
         * Used for DDL generation and also for the SQL import scripts.
         */
        @WithDefault(DEFAULT_CHARSET)
        Charset charset();

    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitJdbc {

        /**
         * Whether to bootstrap a blocking (JDBC) Hibernate ORM instance for this persistence unit.
         * <p>
         * Use {@code quarkus.hibernate-orm.jdbc.enabled} for the default persistence unit
         * and {@code quarkus.hibernate-orm."<persistence-unit-name>".jdbc.enabled} for named persistence units.
         * This is the per-persistence-unit replacement for the deprecated {@code quarkus.hibernate-orm.blocking}.
         * <p>
         * If not set, this is inferred from whether a JDBC datasource is available for this persistence unit,
         * as well as the global (deprecated) `quarkus.hibernate-orm.blocking` setting.
         *
         * @asciidoclet
         */
        Optional<Boolean> enabled();

        /**
         * The time zone pushed to the JDBC driver.
         *
         * See `quarkus.hibernate-orm.mapping.timezone.default-storage`.
         */
        Optional<@WithConverter(TrimmedStringConverter.class) String> timezone();

        /**
         * How many rows are fetched at a time by the JDBC driver.
         */
        OptionalInt statementFetchSize();

        /**
         * The number of updates (inserts, updates and deletes) that are sent by the JDBC driver at one time for execution.
         */
        OptionalInt statementBatchSize();

    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitReactive {

        /**
         * Whether to bootstrap a reactive Hibernate Reactive instance for this persistence unit.
         * <p>
         * Use {@code quarkus.hibernate-orm.reactive.enabled} for the default persistence unit
         * and {@code quarkus.hibernate-orm."<persistence-unit-name>".reactive.enabled} for named persistence units.
         * <p>
         * If not set, this is inferred from whether a reactive datasource is available for this persistence unit.
         *
         * @asciidoclet
         */
        Optional<Boolean> enabled();

    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitCache {
        /**
         * The cache expiration configuration.
         */
        HibernateOrmConfigPersistenceUnitCacheExpiration expiration();

        /**
         * The cache memory storage configuration.
         */
        HibernateOrmConfigPersistenceUnitCacheMemory memory();
    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitCacheExpiration {
        /**
         * The maximum time before an object of the cache is considered expired.
         */
        @ConfigDocDefault("100s")
        Optional<Duration> maxIdle();
    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitCacheMemory {
        /**
         * The maximum number of objects kept in memory in the cache.
         * <p>
         * Mutually exclusive with {@code maximum-weight}.
         */
        @ConfigDocDefault("10000")
        OptionalLong objectCount();

        /**
         * The maximum total weight of objects kept in memory in the cache.
         * <p>
         * When set, eviction is based on the total weight of cached entries rather than their count.
         * This is useful for entities with highly variable sizes (e.g., JSON blobs).
         * <p>
         * Mutually exclusive with {@code object-count}. Requires a {@code weigher-class} to assign
         * weights to entries.
         */
        OptionalLong maximumWeight();

        /**
         * The fully qualified class name of a {@code com.github.benmanes.caffeine.cache.Weigher}
         * implementation used to assign weights to cache entries.
         * <p>
         * Required when {@code maximum-weight} is set. The class must have a public no-arg constructor.
         */
        Optional<String> weigherClass();
    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitFetch {
        /**
         * The size of the batches used when loading entities and collections.
         *
         * `-1` means batch loading is disabled.
         *
         * @asciidoclet
         */
        @ConfigDocDefault("16")
        OptionalInt batchSize();

        /**
         * The maximum depth of outer join fetch tree for single-ended associations (one-to-one, many-to-one).
         *
         * A `0` disables default outer join fetching.
         *
         * @asciidoclet
         */
        OptionalInt maxDepth();

    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitQuoteIdentifiers {

        /**
         * Identifiers can be quoted using one of the available strategies.
         * <p>
         * Set to {@code none} by default, meaning no identifiers will be quoted. If set to {@code all}, all identifiers and
         * column
         * definitions will be quoted. Additionally, setting it to {@code all-except-column-definitions} will skip the column
         * definitions, which can usually be required when they exist, or else use the option {@code only-keywords} to quote
         * only
         * identifiers deemed SQL keywords by the Hibernate ORM dialect.
         */
        @WithDefault("none")
        IdentifierQuotingStrategy strategy();

    }

    /**
     * Discriminator configuration.
     *
     * Separated in a group configuration, in case it is necessary to add the another existing hibernate discriminator property.
     */
    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitDiscriminator {
        /**
         * Existing applications rely (implicitly or explicitly) on Hibernate ignoring any DiscriminatorColumn declarations on
         * joined inheritance hierarchies. This setting allows these applications to maintain the legacy behavior of
         * DiscriminatorColumn annotations being ignored when paired with joined inheritance.
         */
        @WithDefault("false")
        boolean ignoreExplicitForJoined();

    }

    enum IdentifierQuotingStrategy {
        /**
         * Identifiers are not quoted.
         *
         * @asciidoclet
         */
        NONE,
        /**
         * All identifiers are quoted.
         *
         * @asciidoclet
         */
        ALL,
        /**
         * All identifiers, except column definitions, are quoted.
         *
         * @asciidoclet
         */
        ALL_EXCEPT_COLUMN_DEFINITIONS,
        /**
         * Only keywords will be quoted.
         *
         * @asciidoclet
         */
        ONLY_KEYWORDS
    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceValidation {

        /**
         * Defines how the Bean Validation integration behaves.
         */
        @WithDefault("auto")
        Set<ValidationMode> mode();

        /**
         * Controls whether Jakarta Validation constraints (such as `@NotNull`, `@Size`, `@Digits` and others)
         * influence the generated DDL schema.
         *
         * When not set, the behavior depends on the validation mode:
         * if validation mode includes `auto`, DDL influence defaults to `auto`;
         * otherwise it defaults to `disabled`, preserving backward compatibility.
         *
         * @asciidoclet
         */
        @ConfigDocDefault("auto when validation mode is auto; disabled otherwise")
        Optional<DdlInfluence> ddlInfluence();

        enum ValidationMode {
            /**
             * If a Bean Validation provider is present then behaves as if `ValidationMode#CALLBACK` is configured
             * and DDL influence is enabled. Otherwise, same as `ValidationMode#NONE`.
             *
             * @asciidoclet
             */
            AUTO,
            /**
             * Bean Validation will perform the lifecycle event validation.
             *
             * @asciidoclet
             */
            CALLBACK,
            /**
             * Bean Validation constraints will be considered for the DDL operations.
             *
             * @deprecated Use `ddl-influence` instead. This value is deprecated following the deprecation
             *             of `org.hibernate.boot.beanvalidation.ValidationMode.DDL` in Hibernate ORM 8.
             * @asciidoclet
             */
            @Deprecated(since = "3.22", forRemoval = true)
            DDL,
            /**
             * Bean Validation integration will be disabled.
             *
             * @asciidoclet
             */
            NONE
        }

        enum DdlInfluence {
            /**
             * Apply validation constraints to the DDL schema if the application uses quarkus-hibernate-validator;
             * silently skip otherwise.
             *
             * @asciidoclet
             */
            AUTO,
            /**
             * Apply validation constraints to the DDL schema, failing with an error
             * if no Jakarta Validation provider is available.
             *
             * @asciidoclet
             */
            REQUIRED,
            /**
             * Do not apply validation constraints to the DDL schema.
             *
             * @asciidoclet
             */
            DISABLED
        }
    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitSchemaManagement {

        // @formatter:off
        /**
         * Paths to files containing SQL statements to execute right after Hibernate ORM created the database schema,
         * typically to complete the schema with objects Hibernate ORM cannot generate (constraints, views, ...).
         *
         * The scripts are only executed when Hibernate ORM creates the schema,
         * i.e. when `quarkus.hibernate-orm.schema-management.strategy` is `create` or `drop-and-create`.
         * To load data regardless of how the schema is managed, use `quarkus.hibernate-orm.data-management.init-script` instead.
         *
         * The files are retrieved from the classpath resources,
         * so they must be located in the resources directory (e.g. `src/main/resources`).
         *
         * By default, a `schema.sql` file in the root of your resources directory is picked up
         * without having to set this property, in every launch mode:
         * whether the script is executed only depends on `quarkus.hibernate-orm.schema-management.strategy`.
         * Pass `no-file` to force Hibernate ORM to ignore the file.
         * An `import.sql` file is not picked up: in dev and test modes, it enables a deprecated behavior instead.
         *
         * [NOTE]
         * ====
         * Quarkus supports files with SQL statements or comments spread over multiple lines,
         * or `.zip` files containing those files.
         * Each SQL statement must be terminated by a semicolon.
         * ====
         *
         * @asciidoclet
         */
        // @formatter:on
        @ConfigDocDefault("`schema.sql` if it exists in the classpath; `no-file` otherwise")
        Optional<List<@WithConverter(TrimmedStringConverter.class) String>> initScript();

    }

    @ConfigGroup
    interface HibernateOrmConfigPersistenceUnitDataManagement {

        // @formatter:off
        /**
         * Paths to files containing SQL statements to execute when Hibernate ORM starts, to load data into the database
         * (reference data, test data, ...).
         *
         * The scripts are executed regardless of whether the schema is created by Hibernate ORM
         * or managed by another tool such as Flyway or Liquibase,
         * as long as `quarkus.hibernate-orm.data-management.strategy` is `create`
         * (the default in dev and test modes only).
         *
         * The files are retrieved from the classpath resources,
         * so they must be located in the resources directory (e.g. `src/main/resources`).
         *
         * By default, a `data.sql` file in the root of your resources directory is picked up
         * without having to set this property, in every launch mode:
         * whether the script is executed only depends on `quarkus.hibernate-orm.data-management.strategy`.
         * Pass `no-file` to force Hibernate ORM to ignore the file.
         * Don't name your data init script `import.sql`: that file enables a deprecated behavior.
         *
         * If you need different SQL statements between dev mode, test (`@QuarkusTest`) and in production, use Quarkus
         * https://quarkus.io/guides/config#configuration-profiles[configuration profiles facility].
         *
         * [source,property]
         * .application.properties
         * ----
         * %dev.quarkus.hibernate-orm.data-management.init-script = data-dev.sql
         * %test.quarkus.hibernate-orm.data-management.init-script = data-test.sql
         * %prod.quarkus.hibernate-orm.data-management.init-script = no-file
         * ----
         *
         * [NOTE]
         * ====
         * Quarkus supports files with SQL statements or comments spread over multiple lines,
         * or `.zip` files containing those files.
         * Each SQL statement must be terminated by a semicolon.
         * ====
         *
         * @asciidoclet
         */
        // @formatter:on
        @ConfigDocDefault("`data.sql` if it exists in the classpath; `no-file` otherwise")
        Optional<List<@WithConverter(TrimmedStringConverter.class) String>> initScript();

    }

}
