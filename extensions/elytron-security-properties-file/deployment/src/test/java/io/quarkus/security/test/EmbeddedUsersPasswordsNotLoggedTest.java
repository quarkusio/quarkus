package io.quarkus.security.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.Level;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * The passwords of the embedded users must not be logged, whatever the log level.
 */
public class EmbeddedUsersPasswordsNotLoggedTest {

    private static final String PASSWORD = "s3cr3t-p4ssw0rd-of-scott";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(TestSecureServlet.class, TestApplication.class, RolesEndpointClassLevel.class,
                            ParametrizedPathsResource.class, SubjectExposingResource.class))
            .overrideConfigKey("quarkus.security.users.embedded.enabled", "true")
            .overrideRuntimeConfigKey("quarkus.security.users.embedded.plain-text", "true")
            .overrideRuntimeConfigKey("quarkus.security.users.embedded.users.scott", PASSWORD)
            .overrideRuntimeConfigKey("quarkus.security.users.embedded.roles.scott", "Admin,admin,Tester,user")
            .overrideConfigKey("quarkus.log.category.\"io.quarkus.elytron.security\".min-level", "DEBUG")
            // a runtime property, set for the build as well: the realm is loaded before the runtime configuration
            // of the log levels is applied
            .overrideConfigKey("quarkus.log.category.\"io.quarkus.elytron.security\".level", "DEBUG")
            .setLogRecordPredicate(record -> record.getLoggerName().startsWith("io.quarkus.elytron.security")
                    && record.getLevel().intValue() <= Level.INFO.intValue())
            .assertLogRecords(records -> {
                // the debug messages are logged, otherwise the test proves nothing
                assertThat(records).anyMatch(record -> String.valueOf(record.getMessage()).startsWith("loadRealm"));
                assertThat(records).noneMatch(record -> {
                    String message = String.valueOf(record.getMessage());
                    if (record.getParameters() != null) {
                        for (Object parameter : record.getParameters()) {
                            message += String.valueOf(parameter);
                        }
                    }
                    return message.contains(PASSWORD);
                });
            });

    @Test
    public void userCanLogIn() {
        RestAssured.given().auth().preemptive().basic("scott", PASSWORD)
                .when().get("/secure-test").then().statusCode(200);
    }
}
