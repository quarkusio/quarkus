package io.quarkus.agroal.test;

import java.util.Map;
import java.util.function.Supplier;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import tools.jackson.databind.JsonNode;

public class AgroalDevUITablesSqlTestCase extends DevUIJsonRPCTest {

    @RegisterExtension
    public static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(new Supplier<>() {
                @Override
                public JavaArchive get() {
                    return ShrinkWrap.create(JavaArchive.class)
                            .addClass(DevModeResource.class)
                            .add(new StringAsset("quarkus.datasource.db-kind=h2\n" +
                                    "quarkus.datasource.username=USERNAME-NAMED\n" +
                                    "quarkus.datasource.jdbc.url=jdbc:h2:tcp://localhost/mem:testing-tables-sql\n" +
                                    "quarkus.datasource.jdbc.driver=org.h2.Driver\n" +
                                    "quarkus.datasource.dev-ui.allow-sql=true\n" +
                                    "quarkus.datasource.jdbc.dev-ui-tables-sql="
                                    + "SELECT TABLE_SCHEMA, TABLE_NAME FROM INFORMATION_SCHEMA.TABLES "
                                    + "WHERE TABLE_SCHEMA = 'EXPORT_TEST' AND TABLE_NAME = 'FRUIT'\n"),
                                    "application.properties");
                }
            });

    public AgroalDevUITablesSqlTestCase() {
        super("quarkus-agroal");
    }

    @Test
    public void testGetInsertScriptHonorsDevUiTablesSql() throws Exception {
        JsonNode created = super.executeJsonRPCMethod("executeSQL", Map.of("datasource", DEFAULT_DATASOURCE,
                "sql", "CREATE SCHEMA IF NOT EXISTS EXPORT_TEST;"
                        + " CREATE TABLE IF NOT EXISTS EXPORT_TEST.FRUIT (ID INT PRIMARY KEY, NAME VARCHAR(40));"
                        + " MERGE INTO EXPORT_TEST.FRUIT VALUES (1, 'Cherry');"
                        + " CREATE TABLE IF NOT EXISTS EXPORT_TEST.VEG (ID INT PRIMARY KEY, NAME VARCHAR(40));"
                        + " MERGE INTO EXPORT_TEST.VEG VALUES (1, 'Pea')",
                "pageNumber", 1, "pageSize", 10));
        Assertions.assertNotNull(created);

        JsonNode script = super.executeJsonRPCMethod("getInsertScript", Map.of("datasource", DEFAULT_DATASOURCE));
        Assertions.assertNotNull(script);
        Assertions.assertTrue(script.isString());
        Assertions.assertTrue(script.asString().contains("INSERT INTO EXPORT_TEST.FRUIT (ID, NAME) VALUES (1, 'Cherry');"),
                script::asString);
        Assertions.assertFalse(script.asString().contains("EXPORT_TEST.VEG"), script::asString);
        Assertions.assertFalse(script.asString().contains("INFORMATION_SCHEMA"), script::asString);
    }

    private static final String DEFAULT_DATASOURCE = "<default>";
}
