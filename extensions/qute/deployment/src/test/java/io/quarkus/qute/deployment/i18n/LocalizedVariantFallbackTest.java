package io.quarkus.qute.deployment.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.qute.Engine;
import io.quarkus.qute.Template;
import io.quarkus.qute.i18n.CurrentLocaleProvider;
import io.quarkus.qute.i18n.LocaleAware;
import io.quarkus.qute.i18n.Localized;
import io.quarkus.qute.i18n.Message;
import io.quarkus.qute.i18n.MessageBundle;
import io.quarkus.test.QuarkusExtensionTest;

public class LocalizedVariantFallbackTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(App.class, AppItCh.class, AppEnGb.class, AppDe.class, AppEs.class, AppEsMx.class,
                            TestLocaleProvider.class, MyEnum.class)
                    .addAsResource(new StringAsset("""
                            myEnum_ON=On
                            myEnum_OFF=Off
                            myEnum_UNDEFINED=Undefined
                            """), "messages/app_en.properties")
                    .addAsResource(new StringAsset("""
                            title=Contatti
                            postalCode=CAP
                            greeting=Ciao {name}!
                            myEnum_ON=Acceso
                            myEnum_OFF=Spento
                            myEnum_UNDEFINED=Non definito
                            """), "messages/app_it.properties")
                    .addAsResource(new StringAsset("""
                            postalCode=NPA
                            myEnum_ON=Acceso CH
                            """), "messages/app_it_CH.properties")
                    .addAsResource(new StringAsset("""
                            postalCode=Postcode GB
                            """), "messages/app_en_GB.properties")
                    .addAsResource(new StringAsset("""
                            title=Contacts FR
                            postalCode=Code postal FR
                            """), "messages/app_fr.properties")
                    .addAsResource(new StringAsset("""
                            postalCode=Code postal CA
                            """), "messages/app_fr_CA.properties")
                    .addAsResource(new StringAsset("""
                            postalCode=PLZ CH
                            """), "messages/app_de_CH.properties")
                    .addAsResource(new StringAsset("""
                            title=ZH-Hans Title
                            """), "messages/app_zh_Hans.properties")
                    .addAsResource(new StringAsset("""
                            {app:title}|{app:postalCode}|{app:onlyDefault}|{app:greeting('Luca')}
                            """), "templates/staticLookup.txt")
                    .addAsResource(
                            new StringAsset(
                                    """
                                            {app:message('title')}|{app:message('postalCode')}|{app:message('onlyDefault')}|{app:message('greeting','Luca')}|{app:message('missingKey') ?: 'MISSING'}
                                            """),
                            "templates/dynamicLookup.txt")
                    .addAsResource(new StringAsset("""
                            {app:myEnum(MyEnum:ON)}|{app:myEnum(MyEnum:OFF)}
                            """), "templates/enumLookup.txt"));

    @Localized("it-CH")
    App appItCh;

    @Localized("en-GB")
    App appEnGb;

    @Localized("fr-CA")
    App appFrCa;

    @Localized("de-CH")
    App appDeCh;

    @Localized("es-MX")
    App appEsMx;

    @LocaleAware
    App localeAwareApp;

    @Inject
    TestLocaleProvider localeProvider;

    @Inject
    Template staticLookup;

    @Inject
    Template dynamicLookup;

    @Inject
    Template enumLookup;

    @Inject
    Engine engine;

    @Test
    void testInterfaceVariantFallsBackToLanguageThenDefault() {
        assertEquals("NPA", appItCh.postalCode());
        assertEquals("Contatti", appItCh.title());
        assertEquals("Default only", appItCh.onlyDefault());
        assertEquals("Ciao Luca!", appItCh.greeting("Luca"));

        assertEquals("Contatti|NPA|Default only|Ciao Luca!",
                staticLookup.instance().setLocale("it-CH").render().strip());
        assertEquals("Contatti|NPA|Default only|Ciao Luca!",
                staticLookup.instance().setAttribute("locale", "it-CH").render().strip());
        assertEquals("Contatti|NPA|Default only|Ciao Luca!|MISSING",
                dynamicLookup.instance().setLocale("it-CH").render().strip());
        assertEquals("Contatti|NPA|Default only|Ciao Luca!|MISSING",
                engine.parse(
                        "{app:message('title')}|{app:message('postalCode')}|{app:message('onlyDefault')}|{app:message('greeting','Luca')}|{app:message('missingKey') ?: 'MISSING'}")
                        .instance().setLocale("it-CH").render().strip());
    }

    @Test
    void testDefaultLanguageVariantDynamicAndStaticLookup() {
        assertEquals("Postcode GB", appEnGb.postalCode());
        assertEquals("Contacts", appEnGb.title());
        assertEquals("Hello Luca!", appEnGb.greeting("Luca"));

        assertEquals("Contacts|Postcode GB|Default only|Hello Luca!",
                staticLookup.instance().setLocale("en-GB").render().strip());
        assertEquals("Contacts|Postcode GB|Default only|Hello Luca!|MISSING",
                dynamicLookup.instance().setLocale("en-GB").render().strip());
    }

    @Test
    void testFileOnlyVariantAndInterfaceParentFallback() {
        // Pure file hierarchy: fr-CA -> fr -> default
        assertEquals("Code postal CA", appFrCa.postalCode());
        assertEquals("Contacts FR", appFrCa.title());
        assertEquals("Default only", appFrCa.onlyDefault());
        assertEquals("Contacts FR|Code postal CA|Default only|Hello Luca!",
                staticLookup.instance().setLocale("fr-CA").render().strip());
        assertEquals("Contacts FR|Code postal CA|Default only|Hello Luca!|MISSING",
                dynamicLookup.instance().setLocale("fr-CA").render().strip());

        // File child (de-CH) extending @Localized("de") interface parent
        assertEquals("PLZ CH", appDeCh.postalCode());
        assertEquals("Kontakt", appDeCh.title());
        assertEquals("Default only", appDeCh.onlyDefault());
        assertEquals("Kontakt|PLZ CH|Default only|Hallo Luca!|MISSING",
                dynamicLookup.instance().setLocale("de-CH").render().strip());

        // Interface-only hierarchy: @Localized("es-MX") -> @Localized("es") -> default
        assertEquals("CP MX", appEsMx.postalCode());
        assertEquals("Contactos", appEsMx.title());
        assertEquals("Default only", appEsMx.onlyDefault());
        assertEquals("Contactos|CP MX|Default only|Hello Luca!",
                staticLookup.instance().setLocale("es-MX").render().strip());
        assertEquals("Contactos|CP MX|Default only|Hello Luca!|MISSING",
                dynamicLookup.instance().setLocale("es-MX").render().strip());
    }

    @Test
    void testRuntimeLocaleFallbackWithScriptSubtagAndCurrentLocaleProvider() {
        assertEquals("ZH-Hans Title|Postcode|Default only|Hello Luca!",
                staticLookup.instance().setLocale("zh-Hans-TW").render().strip());
        assertEquals("ZH-Hans Title|Postcode|Default only|Hello Luca!|MISSING",
                dynamicLookup.instance().setAttribute("locale", "zh-Hans-TW").render().strip());

        localeProvider.setLocale(Locale.forLanguageTag("it-CH"));
        assertEquals("NPA", localeAwareApp.postalCode());
        assertEquals("Contatti", localeAwareApp.title());

        localeProvider.setLocale(Locale.forLanguageTag("zh-Hans-TW"));
        assertEquals("ZH-Hans Title", localeAwareApp.title());
        assertEquals("Postcode", localeAwareApp.postalCode());
    }

    @Test
    void testPartialEnumOverrideFallsBackToLanguage() {
        assertEquals("Acceso CH|Spento", enumLookup.instance().setLocale("it-CH").render().strip());
        assertEquals("Acceso CH", appItCh.myEnum(MyEnum.ON));
        assertEquals("Spento", appItCh.myEnum(MyEnum.OFF));
    }

    @MessageBundle(value = "app", locale = "en")
    public interface App {

        @Message("Contacts")
        String title();

        @Message("Postcode")
        String postalCode();

        @Message("Default only")
        String onlyDefault();

        @Message("Hello {name}!")
        String greeting(String name);

        @Message
        String myEnum(MyEnum val);
    }

    @Localized("it-CH")
    public interface AppItCh extends App {
    }

    @Localized("en-GB")
    public interface AppEnGb extends App {
    }

    @Localized("de")
    public interface AppDe extends App {

        @Override
        @Message("Kontakt")
        String title();

        @Override
        @Message("Hallo {name}!")
        String greeting(String name);
    }

    @Localized("es")
    public interface AppEs extends App {

        @Override
        @Message("Contactos")
        String title();
    }

    @Localized("es-MX")
    public interface AppEsMx extends App {

        @Override
        @Message("CP MX")
        String postalCode();
    }

    @Singleton
    public static class TestLocaleProvider implements CurrentLocaleProvider {

        private volatile Locale locale = Locale.ENGLISH;

        void setLocale(Locale locale) {
            this.locale = locale;
        }

        @Override
        public Locale currentLocale() {
            return locale;
        }
    }
}
