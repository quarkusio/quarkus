package io.quarkus.oidc.token.propagation.graphql.deployment.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import org.eclipse.microprofile.graphql.Query;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.oidc.token.propagation.common.AccessToken;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.graphql.client.typesafe.api.GraphQLClientApi;
import io.smallrye.graphql.client.typesafe.api.Header;

public class AccessTokenAndHeaderParameterTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(ConflictingTypesafeGraphQLClient.class))
            .assertException(t -> assertThat(t)
                    .isInstanceOf(ConfigurationException.class)
                    .hasMessageContaining("GraphQL client '" + ConflictingTypesafeGraphQLClient.class.getName()
                            + "' is annotated with @AccessToken, but the @Header annotation declared in '"
                            + ConflictingTypesafeGraphQLClient.class.getName() + "' also sets the Authorization header"));

    @Test
    public void shouldNotBeInvoked() {
        fail("This method should not be invoked");
    }

    @GraphQLClientApi(configKey = "conflicting-client")
    @AccessToken
    public interface ConflictingTypesafeGraphQLClient {

        // the SmallRye GraphQL client derives the 'authorization' header name from the parameter name
        @Query
        String me(@Header String authorization);
    }
}
