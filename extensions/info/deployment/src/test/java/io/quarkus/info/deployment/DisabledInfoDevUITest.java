package io.quarkus.info.deployment;

import static io.restassured.RestAssured.when;
import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * The Dev UI pages require the info endpoint, so they are not shown if the endpoint is disabled.
 */
public class DisabledInfoDevUITest {
    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.info.enabled=false
                    """), "application.properties"));

    @Test
    void pagesAreNotShown() {
        assertThat(when().get("/q/dev-ui/devui-data.js").then().statusCode(200).extract().asString())
                .contains("quarkus-info")
                .doesNotContain("qwc-info.js")
                .doesNotContain("\"/q/info\"");
    }
}
