package io.quarkus.info.deployment;

import static io.restassured.RestAssured.when;
import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * The Dev UI links to the info endpoint on the interface that serves it.
 */
public class InfoDevUITest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.management.enabled=true
                    quarkus.management.port=0
                    """), "application.properties"));

    @Test
    void pagesAreShown() {
        assertThat(when().get("/q/dev-ui/devui-data.js").then().statusCode(200).extract().asString())
                .contains("qwc-info.js")
                .contains("url=quarkus%3A%2F%2Fvertx-management%2Fq%2Finfo");
    }
}
