package io.quarkus.qute.deployment.devmode;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * Test that the Qute error page shows the "..." markers around the source lines correctly.
 */
public class QuteErrorPageDevModeTest {

    private static final String SKIPPED = "<span style=\"color:silver;\">...</span>";

    @RegisterExtension
    static final QuarkusDevModeTest config = new QuarkusDevModeTest()
            .withApplicationRoot(root -> root
                    .addAsResource(new StringAsset(template(0)), "templates/foo.html"));

    @Test
    public void testSkippedLinesMarkers() {
        config.modifyResourceFile("templates/foo.html", t -> template(3));
        String page = given().get("/").then().statusCode(500).extract().body().asString();
        assertThat(page).contains("no section helper found for");
        assertThat(page).containsOnlyOnce(SKIPPED).doesNotContain(SKIPPED + "<br>");

        config.modifyResourceFile("templates/foo.html", t -> template(28));
        page = given().get("/").then().statusCode(500).extract().body().asString();
        assertThat(page).contains("no section helper found for");
        assertThat(page).containsOnlyOnce(SKIPPED).contains(SKIPPED + "<br>");
    }

    private static String template(int errorLine) {
        return IntStream.rangeClosed(1, 30)
                .mapToObj(i -> i == errorLine ? "{#foo}{/foo}" : "line " + i)
                .collect(Collectors.joining("\n"));
    }

}
