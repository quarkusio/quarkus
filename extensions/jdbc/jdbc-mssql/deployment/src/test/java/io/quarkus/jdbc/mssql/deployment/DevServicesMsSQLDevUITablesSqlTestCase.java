package io.quarkus.jdbc.mssql.deployment;

import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import tools.jackson.databind.JsonNode;

public class DevServicesMsSQLDevUITablesSqlTestCase extends DevUIJsonRPCTest {

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .withApplicationRoot(
                    jar -> jar.addAsResource("application-devui-tables-sql.properties", "application.properties"));

    public DevServicesMsSQLDevUITablesSqlTestCase() {
        super("quarkus-agroal");
    }

    @Test
    public void testGetInsertScriptHonorsDevUiTablesSql() throws Exception {
        JsonNode created = super.executeJsonRPCMethod("executeSQL", Map.of("datasource", DEFAULT_DATASOURCE,
                "sql", "CREATE TABLE dbo.fruit (id INT PRIMARY KEY, name VARCHAR(40));"
                        + " INSERT INTO dbo.fruit VALUES (1, 'Cherry');"
                        + " CREATE TABLE dbo.veg (id INT PRIMARY KEY, name VARCHAR(40));"
                        + " INSERT INTO dbo.veg VALUES (1, 'Pea')",
                "pageNumber", 1, "pageSize", 10));
        Assertions.assertNotNull(created);

        JsonNode script = super.executeJsonRPCMethod("getInsertScript", Map.of("datasource", DEFAULT_DATASOURCE));
        Assertions.assertNotNull(script);
        Assertions.assertTrue(script.isString());
        Assertions.assertTrue(script.asString().contains("INSERT INTO dbo.fruit (id, name) VALUES (1, 'Cherry');"),
                script::asString);
        Assertions.assertFalse(script.asString().contains("dbo.veg"), script::asString);
        Assertions.assertFalse(script.asString().contains("INSERT INTO sys."), script::asString);
        Assertions.assertFalse(script.asString().contains("INSERT INTO dbo.spt_"), script::asString);
        Assertions.assertFalse(script.asString().contains("INSERT INTO dbo.MSreplication_options"), script::asString);
    }

    private static final String DEFAULT_DATASOURCE = "<default>";
}
