package io.quarkus.smallrye.graphql.client.deployment.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Query;
import org.jboss.shrinkwrap.api.asset.EmptyAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.graphql.client.typesafe.api.GraphQLClientApi;

/**
 * The default proxy does not exist, so the query only succeeds if the client connects directly.
 */
public class GraphQLClientNoneProxyTest {

    static String targetUrl = "http://" + System.getProperty("quarkus.http.host", "localhost") + ":" +
            System.getProperty("quarkus.http.test-port", "8081") + "/graphql";

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(DummyApi.class)
                    .addAsManifestResource(EmptyAsset.INSTANCE, "beans.xml"))
            .overrideConfigKey("quarkus.smallrye-graphql-client.dummy.url", targetUrl)
            .overrideConfigKey("quarkus.smallrye-graphql-client.dummy.proxy-configuration-name", "none")
            .overrideConfigKey("quarkus.proxy.host", "proxy.invalid")
            .overrideConfigKey("quarkus.proxy.port", "3456");

    @Inject
    DummyApiClient client;

    @Test
    public void performQueryWithoutProxy() {
        assertThat(client.dummyQuery()).isEqualTo("dummy");
    }

    @GraphQLClientApi(configKey = "dummy")
    public interface DummyApiClient {
        @Query
        String dummyQuery();
    }

    @GraphQLApi
    public static class DummyApi {
        @Query
        public String dummyQuery() {
            return "dummy";
        }
    }
}
