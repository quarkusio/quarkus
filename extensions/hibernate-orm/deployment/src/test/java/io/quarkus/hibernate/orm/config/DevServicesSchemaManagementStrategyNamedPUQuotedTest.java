package io.quarkus.hibernate.orm.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.hibernate.orm.config.namedpu.MyEntity;
import io.quarkus.hibernate.orm.runtime.HibernateOrmRuntimeConfig;
import io.quarkus.hibernate.orm.runtime.HibernateOrmRuntimeConfigPersistenceUnit.HibernateGenerationStrategy;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.Config;

/**
 * Verifies that Dev Services automatically sets schema-management.strategy=drop-and-create
 * for a named persistence unit configured with quoted keys, without setting the same property with quoted and
 * unquoted keys.
 */
public class DevServicesSchemaManagementStrategyNamedPUQuotedTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addPackage(MyEntity.class.getPackage().getName()))
            .overrideConfigKey("quarkus.hibernate-orm.\"pu-1\".datasource", "<default>")
            .overrideConfigKey("quarkus.hibernate-orm.\"pu-1\".packages", MyEntity.class.getPackageName())
            .setLogRecordPredicate(record -> record.getMessage() != null && record.getMessage().contains("SRCFG01009"))
            .assertLogRecords(records -> assertThat(records)
                    .extracting(LogRecord::getMessage)
                    .isEmpty());

    @Inject
    HibernateOrmRuntimeConfig hibernateOrmRuntimeConfig;

    @Test
    public void testDevServicesSchemaManagementStrategy() {
        assertThat(hibernateOrmRuntimeConfig.persistenceUnits().get("pu-1").schemaManagement().strategy())
                .isEqualTo(HibernateGenerationStrategy.DROP_AND_CREATE);

        // Dev Services only sets the quoted name
        Config config = Config.get();
        assertThat(config
                .getOptionalValue("quarkus.hibernate-orm.\"pu-1\".schema-management.strategy", String.class))
                .hasValue("drop-and-create");
    }

}
