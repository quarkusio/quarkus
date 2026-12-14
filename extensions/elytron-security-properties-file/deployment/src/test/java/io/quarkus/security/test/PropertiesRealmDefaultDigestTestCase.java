package io.quarkus.security.test;

import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests of the properties files realm with the default algorithm, {@code digest-md5}, so that existing MD5 hashes keep
 * verifying
 */
public class PropertiesRealmDefaultDigestTestCase extends PropertiesRealmDigestBase {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(testClasses)
                    .addAsResource(hashedUsers("MD5"), "test-users-digest.properties")
                    .addAsResource("test-roles.properties"))
            .overrideConfigKey("quarkus.security.users.file.enabled", "true")
            .overrideConfigKey("quarkus.security.users.file.users", "test-users-digest.properties")
            .overrideConfigKey("quarkus.security.users.file.roles", "test-roles.properties");
}
