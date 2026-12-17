package io.quarkus.test.devui.playwright;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import java.nio.file.Path;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microsoft.playwright.Locator;

import io.quarkus.devui.tests.DevUIBrowserTest;
import io.quarkus.test.QuarkusDevModeTest;

/**
 * A management interface that is only bound to a domain socket has no URL that the browser can load.
 */
@DisabledOnOs(OS.WINDOWS)
public class DevUIManagementDomainSocketPlaywrightTest extends DevUIBrowserTest {
    // The path of a domain socket has a maximum length, which java.io.tmpdir may exceed
    private static final Path SOCKET = Path.of("/tmp", "quarkus-devui-" + ProcessHandle.current().pid() + ".sock");

    @RegisterExtension
    static final QuarkusDevModeTest config = new QuarkusDevModeTest()
            .withApplicationRoot((jar) -> jar.addClass(HelloResource.class)
                    .addAsResource(new StringAsset("""
                            quarkus.management.enabled=true
                            quarkus.management.host-enabled=false
                            quarkus.management.domain-socket-enabled=true
                            quarkus.management.domain-socket=%s
                            """.formatted(SOCKET)), "application.properties"));

    @Test
    void managementPageDoesNotLoadForever() {
        openDevUI();
        extensionCard("SmallRye Health").locator("a.extensionLink", new Locator.LocatorOptions()
                .setHasText("Raw")).click();

        assertThat(page().locator("qwc-external-page")).isVisible();
        assertThat(page().locator("qwc-external-page vaadin-progress-bar")).isHidden();
        assertThat(page().locator("qwc-external-page")).containsText("This page is not available");
    }
}
