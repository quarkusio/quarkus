package io.quarkus.oidc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.oidc.runtime.OidcTenantConfig.Logout;
import io.quarkus.oidc.runtime.builders.LogoutConfigBuilder;

public class LogoutUtilsTest {

    @Test
    public void valuesAreWrittenAsIs() {
        Logout logout = new LogoutConfigBuilder().postLogoutUriParam("returnTo").extraParam("client_id", "app").build();
        String form = LogoutUtils.createFormPostLogout(logout, "https://provider.example.com/logout", "id.token.value",
                "https://app.example.com/post-logout", "state123");
        assertThat(form).contains("action=\"https://provider.example.com/logout\"")
                .contains("<input type=\"hidden\" name=\"id_token_hint\" value=\"id.token.value\"/>")
                .contains("<input type=\"hidden\" name=\"returnTo\" value=\"https://app.example.com/post-logout\"/>")
                .contains("<input type=\"hidden\" name=\"state\" value=\"state123\"/>")
                .contains("<input type=\"hidden\" name=\"client_id\" value=\"app\"/>");
    }

    @Test
    public void valuesAreEscaped() {
        Logout logout = new LogoutConfigBuilder().postLogoutUriParam("return\"To")
                .extraParams(Map.of("extra", "a\"><script>alert(1)</script>&b='c'")).build();
        String form = LogoutUtils.createFormPostLogout(logout, "https://provider.example.com/logout?a=1&b=\"2\"", "id.token",
                "https://app.example.com\"><script>alert(2)</script>/post-logout", "st\"ate");
        assertThat(form).doesNotContain("<script>");
        assertThat(form).contains("action=\"https://provider.example.com/logout?a=1&amp;b=&quot;2&quot;\"")
                .contains(
                        "name=\"return&quot;To\" value=\"https://app.example.com&quot;&gt;&lt;script&gt;alert(2)&lt;/script&gt;/post-logout\"")
                .contains("name=\"state\" value=\"st&quot;ate\"")
                .contains("name=\"extra\" value=\"a&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;&amp;b=&#39;c&#39;\"");
    }
}
