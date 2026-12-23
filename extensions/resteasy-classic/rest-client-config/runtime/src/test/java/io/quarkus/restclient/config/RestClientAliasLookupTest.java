package io.quarkus.restclient.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.runtime.configuration.ConfigUtils;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

class RestClientAliasLookupTest {
    private static final List<RegisteredRestClient> CLIENTS = List.of(
            new RegisteredRestClient("org.acme.Client1", "Client1"),
            new RegisteredRestClient("org.acme.Client10", "Client10"),
            new RegisteredRestClient("org.acme.Keyed", "Keyed", "key"),
            new RegisteredRestClient("org.acme.KeyedLonger", "KeyedLonger", "key-longer"),
            new RegisteredRestClient("org.acme.Dotted", "Dotted", "my.dotted.key"));

    @Test
    void aliasesResolveToTheirOwnClient() {
        SmallRyeConfig config = config(Map.of(
                "quarkus.rest-client.Client1.url", "one",
                "quarkus.rest-client.\"Client10\".url", "ten",
                "quarkus.rest-client.key.url", "keyed",
                "quarkus.rest-client.\"key-longer\".url", "longer",
                "quarkus.rest-client.\"my.dotted.key\".url", "dotted"));

        assertThat(url(config, "org.acme.Client1")).isEqualTo("one");
        assertThat(url(config, "org.acme.Client10")).isEqualTo("ten");
        assertThat(url(config, "org.acme.Keyed")).isEqualTo("keyed");
        assertThat(url(config, "org.acme.KeyedLonger")).isEqualTo("longer");
        assertThat(url(config, "org.acme.Dotted")).isEqualTo("dotted");
    }

    @Test
    void microProfileNamesResolveByFullNameAndConfigKey() {
        SmallRyeConfig config = config(Map.of(
                "org.acme.Client1/mp-rest/url", "one",
                "key/mp-rest/url", "keyed",
                "my.dotted.key/mp-rest/url", "dotted"));

        assertThat(url(config, "org.acme.Client1")).isEqualTo("one");
        assertThat(url(config, "org.acme.Keyed")).isEqualTo("keyed");
        assertThat(url(config, "org.acme.Dotted")).isEqualTo("dotted");
        assertThat(url(config, "org.acme.Client10")).isNull();
    }

    @Test
    void quotedMapKeysRelocateToTheirOwnClient() {
        RestClientsConfig config = config(Map.of(
                "quarkus.rest-client.\"my.dotted.key\".headers.\"X.Trace\"", "dotted",
                "quarkus.rest-client.key.headers.plain", "keyed")).getConfigMapping(RestClientsConfig.class);

        assertThat(config.clients().get("org.acme.Dotted").headers()).containsExactly(entry("X.Trace", "dotted"));
        assertThat(config.clients().get("org.acme.Keyed").headers()).containsExactly(entry("plain", "keyed"));
    }

    private static String url(SmallRyeConfig config, String client) {
        return config.getConfigValue("quarkus.rest-client.\"" + client + "\".url").getValue();
    }

    private static SmallRyeConfig config(Map<String, String> properties) {
        SmallRyeConfigBuilder builder = ConfigUtils.emptyConfigBuilder()
                .withMapping(RestClientsConfig.class)
                .withSources(new PropertiesConfigSource(properties, "test", 1000));
        new AbstractRestClientConfigBuilder() {
            @Override
            public List<RegisteredRestClient> getRestClients() {
                return CLIENTS;
            }
        }.configBuilder(builder);
        return builder.build();
    }
}
