package io.quarkus.jdbc.mssql.deployment;

import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;
import tools.jackson.databind.JsonNode;

public class DevServicesMsSQLDevUITestCase extends DevUIJsonRPCTest {

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource("application-devui.properties", "application.properties"));

    public DevServicesMsSQLDevUITestCase() {
        super("quarkus-agroal");
    }

    @Test
    public void testGetInsertScriptSkipsSystemTables() throws Exception {
        JsonNode created = super.executeJsonRPCMethod("executeSQL", Map.of("datasource", DEFAULT_DATASOURCE,
                "sql", "CREATE TABLE dbo.fruit (id INT PRIMARY KEY, name VARCHAR(40));"
                        + " INSERT INTO dbo.fruit VALUES (1, 'Cherry')",
                "pageNumber", 1, "pageSize", 10));
        Assertions.assertNotNull(created);

        JsonNode script = super.executeJsonRPCMethod("getInsertScript", Map.of("datasource", DEFAULT_DATASOURCE));
        Assertions.assertNotNull(script);
        Assertions.assertTrue(script.isString());
        Assertions.assertTrue(script.asString().contains("INSERT INTO dbo.fruit (id, name) VALUES (1, 'Cherry');"),
                script::asString);
        // Tables shipped with SQL Server in master, e.g. sys.trace_xe_event_map and dbo.spt_monitor
        Assertions.assertFalse(script.asString().contains("INSERT INTO sys."), script::asString);
        Assertions.assertFalse(script.asString().contains("INSERT INTO dbo.spt_"), script::asString);
        Assertions.assertFalse(script.asString().contains("INSERT INTO dbo.MSreplication_options"), script::asString);
    }

    private static final String DEFAULT_DATASOURCE = "<default>";
}
