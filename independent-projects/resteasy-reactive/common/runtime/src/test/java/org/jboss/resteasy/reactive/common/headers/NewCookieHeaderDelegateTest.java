package org.jboss.resteasy.reactive.common.headers;

import java.util.Locale;

import jakarta.ws.rs.core.NewCookie;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class NewCookieHeaderDelegateTest {

    @Test
    public void sameSiteIsParsedInTurkishLocale() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            NewCookie cookie = (NewCookie) NewCookieHeaderDelegate.INSTANCE.fromString("name=value; SameSite=Strict");
            Assertions.assertEquals(NewCookie.SameSite.STRICT, cookie.getSameSite());
        } finally {
            Locale.setDefault(previous);
        }
    }
}
