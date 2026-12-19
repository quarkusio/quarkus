package io.quarkus.it.keycloak;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.head;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.IntStream;

import jakarta.ws.rs.core.MediaType;

import org.jboss.logging.Logger;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.Options.ChunkedEncodingPolicy;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.smallrye.jwt.build.Jwt;

public class KeycloakRealmResourceManager implements QuarkusTestResourceLifecycleManager {

    private static final Logger LOG = Logger.getLogger(KeycloakRealmResourceManager.class);

    private WireMockServer server;

    @Override
    public Map<String, String> start() {

        server = new WireMockServer(wireMockConfig().dynamicPort().useChunkedTransferEncoding(ChunkedEncodingPolicy.NEVER));
        server.start();

        server.stubFor(WireMock.post("/tokens")
                .withRequestBody(matching("grant_type=password&username=alice&password=alice"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_1\", \"expires_in\":6, \"refresh_token\":\"refresh_token_1\"}")));
        server.stubFor(WireMock.post("/tokens-exchange")
                .withRequestBody(containing("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Atoken-exchange"))
                .withRequestBody(containing("subject_token=token_to_be_exchanged"))
                .withRequestBody(containing("subject_token_type=urn%3Aietf%3Aparams%3Aoauth%3Atoken-type%3Aaccess_token"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_exchanged\", \"expires_in\":4}")));
        server.stubFor(WireMock.post("/tokens-jwtbearer")
                .withRequestBody(matching("grant_type=client_credentials&"
                        + "client_assertion_type=urn%3Aietf%3Aparams%3Aoauth%3Aclient-assertion-type%3Ajwt-bearer&"
                        + "client_assertion=123456"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_jwt_bearer\", \"expires_in\":4, \"refresh_token\":\"refresh_token_jwt_bearer\"}")));
        server.stubFor(WireMock.post("/tokens-jwtbearer-forcenewtoken")
                .withRequestBody(matching("grant_type=client_credentials&"
                        + "client_assertion_type=urn%3Aietf%3Aparams%3Aoauth%3Aclient-assertion-type%3Ajwt-bearer&"
                        + "client_assertion=123456"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_jwt_bearer_always_new\", \"expires_in\":4, \"refresh_token\":\"refresh_token_jwt_bearer\"}")));
        server.stubFor(WireMock.post("/tokens-jwtbearer-grant")
                .withRequestBody(containing("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&"
                        + "assertion="))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_jwt_bearer_grant\", \"expires_in\":4, \"refresh_token\":\"refresh_token_jwt_bearer\"}")));
        String jwtBearerToken = Jwt.preferredUserName("Arnold")
                .issuer("https://server.example.com")
                .audience("https://service.example.com")
                .expiresIn(Duration.ofMinutes(30))
                .signWithSecret("43".repeat(20));
        var jwtBearerTokenPath = Path.of("target").resolve("bearer-token-client-assertion.json");
        try {
            Files.writeString(jwtBearerTokenPath, jwtBearerToken);
        } catch (IOException e) {
            throw new RuntimeException("Failed to prepare file with a client assertion", e);
        }
        server.stubFor(WireMock.post("/tokens-jwtbearer-file")
                .withRequestBody(matching("grant_type=client_credentials&"
                        + "client_assertion=" + jwtBearerToken
                        + "&client_assertion_type=urn%3Aietf%3Aparams%3Aoauth%3Aclient-assertion-type%3Ajwt-bearer"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_jwt_bearer\", \"expires_in\":4, \"refresh_token\":\"refresh_token_jwt_bearer\"}")));
        // JWT bearer token is a JWT bearer grant assertion, no client assertion is expected
        server.stubFor(WireMock.post("/tokens-jwtbearer-grant-file")
                .withRequestBody(matching("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&"
                        + "assertion=" + jwtBearerToken))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_jwt_bearer_grant_file\", \"expires_in\":4}")));
        // JWT bearer token is a JWT bearer grant assertion, the client is authenticated with the secret
        server.stubFor(WireMock.post("/tokens-jwtbearer-grant-file-client-auth")
                .withBasicAuth("quarkus-app", "secret")
                .withRequestBody(matching("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&"
                        + "assertion=" + jwtBearerToken))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_jwt_bearer_grant_file_client_auth\", \"expires_in\":4}")));
        // JWT bearer token is the token exchange grant subject token, the client is authenticated with the secret
        server.stubFor(WireMock.post("/tokens-exchange-file")
                .withBasicAuth("quarkus-app", "secret")
                .withRequestBody(matching("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Atoken-exchange&"
                        + "subject_token_type=urn%3Aietf%3Aparams%3Aoauth%3Atoken-type%3Ajwt&"
                        + "subject_token=" + jwtBearerToken))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_exchange_file\", \"expires_in\":4}")));
        // Like a provider that decodes the client id and secret as RFC 6749, section 2.3.1 requires,
        // this endpoint accepts the secret 'ab+c' only when it is sent form-urlencoded as 'ab%2Bc'
        server.stubFor(WireMock.post("/tokens-basic-url-encoded")
                .atPriority(1)
                .withBasicAuth("quarkus-app", "ab%2Bc")
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_basic_url_encoded\", \"expires_in\":4}")));
        server.stubFor(WireMock.post("/tokens-basic-url-encoded")
                .atPriority(10)
                .willReturn(WireMock
                        .aResponse()
                        .withStatus(401)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody("{\"error\":\"invalid_client\"}")));
        String spiffeSvidToken = Jwt.subject("spiffe://example.org/workload")
                .issuer("https://server.example.com")
                .audience("https://service.example.com")
                .expiresIn(Duration.ofMinutes(30))
                .signWithSecret("43".repeat(20));
        var spiffeSvidTokenPath = Path.of("target").resolve("spiffe-svid-client-assertion.json");
        try {
            Files.writeString(spiffeSvidTokenPath, spiffeSvidToken);
        } catch (IOException e) {
            throw new RuntimeException("Failed to prepare file with a SPIFFE SVID client assertion", e);
        }
        server.stubFor(WireMock.post("/tokens-spiffe")
                .withRequestBody(matching("grant_type=client_credentials&"
                        + "client_assertion=" + spiffeSvidToken
                        + "&client_assertion_type=urn%3Aietf%3Aparams%3Aoauth%3Aclient-assertion-type%3Ajwt-spiffe"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_spiffe\", \"expires_in\":20}")));
        // SPIFFE JWT-SVID token is a JWT bearer grant assertion, no client assertion is expected
        server.stubFor(WireMock.post("/tokens-spiffe-grant")
                .withRequestBody(matching("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&"
                        + "assertion=" + spiffeSvidToken))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_spiffe_grant\", \"expires_in\":4}")));
        server.stubFor(WireMock.post("/tokens_public_client")
                .withRequestBody(matching("grant_type=password&username=alice&password=alice&client_id=quarkus-app"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_public_client\", \"expires_in\":20}")));
        server.stubFor(WireMock.post("/non-standard-tokens")
                .withHeader("X-Custom", matching("XCustomHeaderValue"))
                .withHeader("GrantType", matching("password"))
                .withHeader("client-id", containing("non-standard-response"))
                .withRequestBody(matching(
                        "grant_type=password&audience=audience1&username=alice&password=alice&extra_param=extra_param_value&custom_prop=custom_value"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"accessToken\":\"access_token_n\", \"expiresIn\":\"4\", \"refreshToken\":\"refresh_token_n\"}")));

        server.stubFor(WireMock.post("/tokens")
                .withRequestBody(matching("grant_type=refresh_token&refresh_token=refresh_token_1"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_2\", \"expires_in\":6, \"refresh_token\":\"refresh_token_2\", \"refresh_expires_in\":1}")));

        server.stubFor(WireMock.post("/tokens-without-expires-in")
                .withRequestBody(matching("grant_type=client_credentials&client_id=quarkus-app&client_secret=secret"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_without_expires_in\"}")));

        server.stubFor(WireMock.post("/refresh-token-only")
                .withRequestBody(
                        matching("grant_type=refresh_token&refresh_token=shared_refresh_token&extra_param=extra_param_value"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"temp_access_token\", \"expires_in\":4}")));

        server.stubFor(WireMock.post("/ciba-token")
                .withRequestBody(matching(
                        "grant_type=urn%3Aopenid%3Aparams%3Agrant-type%3Aciba&client_id=quarkus-app&client_secret=secret&auth_req_id=16cdaa49-9591-4b63-b188-703fa3b25031"))
                .willReturn(WireMock
                        .badRequest()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"error\":\"expired_token\"}")));
        server.stubFor(WireMock.post("/ciba-token")
                .withRequestBody(matching(
                        "grant_type=urn%3Aopenid%3Aparams%3Agrant-type%3Aciba&client_id=quarkus-app&client_secret=secret&auth_req_id=b1493f2f-c25c-40f5-8d69-94e2ad4b06df"))
                .inScenario("auth-device-approval")
                .whenScenarioStateIs(CibaAuthDeviceApprovalState.PENDING.name())
                .willReturn(WireMock
                        .badRequest()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"error\":\"authorization_pending\"}")));
        server.stubFor(WireMock.post("/ciba-token")
                .withRequestBody(matching(
                        "grant_type=urn%3Aopenid%3Aparams%3Agrant-type%3Aciba&client_id=quarkus-app&client_secret=secret&auth_req_id=b1493f2f-c25c-40f5-8d69-94e2ad4b06df"))
                .inScenario("auth-device-approval")
                .whenScenarioStateIs(CibaAuthDeviceApprovalState.DENIED.name())
                .willReturn(WireMock
                        .badRequest()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"error\":\"access_denied\"}")));
        server.stubFor(WireMock.post("/ciba-token")
                .withRequestBody(matching(
                        "grant_type=urn%3Aopenid%3Aparams%3Agrant-type%3Aciba&client_id=quarkus-app&client_secret=secret&auth_req_id=b1493f2f-c25c-40f5-8d69-94e2ad4b06df"))
                .inScenario("auth-device-approval")
                .whenScenarioStateIs(CibaAuthDeviceApprovalState.APPROVED.name())
                .willReturn(WireMock
                        .ok()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"ciba_access_token\", \"expires_in\":4, \"refresh_token\":\"ciba_refresh_token\"}")));

        server.stubFor(WireMock.post("/device-token")
                .withRequestBody(matching(
                        "grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code&client_id=quarkus-app&client_secret=secret&device_code=123456789"))
                .willReturn(WireMock
                        .ok()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"device_code_access_token\", \"expires_in\":4}")));

        // delay to expand the gap for concurrency tests
        server.stubFor(WireMock.post("/tokens-with-delay")
                .withRequestBody(matching("grant_type=password&username=alice&password=alice"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_1\", \"expires_in\":1, \"refresh_token\":\"refresh_token_1\"}")
                        .withFixedDelay(50)));
        server.stubFor(WireMock.post("/tokens-with-delay")
                .withRequestBody(matching("grant_type=refresh_token&refresh_token=refresh_token_1"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody(
                                "{\"access_token\":\"access_token_2\", \"expires_in\":1, \"refresh_token\":\"refresh_token_2\", \"refresh_expires_in\":1}")
                        .withFixedDelay(50)));

        server.stubFor(WireMock.post("/tokens-refresh-test")
                .withRequestBody(matching("grant_type=password&username=alice&password=alice"))
                .willReturn(WireMock
                        .aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody("{\"access_token\":\"access_token_1\", \"expires_in\":3, " +
                                "\"refresh_token\":\"refresh_token_1\", \"refresh_expires_in\": 100}")));
        IntStream.range(0, 20).forEach(i -> {
            int nextIndex = i + 1;
            server.stubFor(WireMock.post("/tokens-refresh-test")
                    .withRequestBody(matching("grant_type=refresh_token&refresh_token=refresh_token_" + i))
                    .willReturn(WireMock
                            .aResponse()
                            .withHeader("Content-Type", MediaType.APPLICATION_JSON)
                            .withBody("{\"access_token\":\"access_token_" + nextIndex
                                    + "\", \"expires_in\":3, \"refresh_token\":\"refresh_token_"
                                    + nextIndex + "\", \"refresh_expires_in\":100}")));
        });

        server.stubFor(
                get(urlEqualTo("/auth/realms/discovery/.well-known/openid-configuration"))
                        .willReturn(aResponse()
                                .withHeader("Content-Type", "application/json")
                                .withBody("{\n"
                                        + "    \"token_endpoint\": \"" + server.baseUrl()
                                        + "/tokens_public_client\""
                                        + "}")));
        server.stubFor(
                head(urlEqualTo("/auth/realms/discovery/.well-known/openid-configuration"))
                        .willReturn(aResponse()
                                .withStatus(200)
                                .withHeader("Content-Type", "application/json")));
        server.stubFor(
                get(urlEqualTo("/auth/realms/error/.well-known/openid-configuration"))
                        .willReturn(aResponse()
                                .withHeader("Content-Type", "application/json")
                                .withBody("{\n"
                                        + "    \"token_endpoint\": \"" + server.baseUrl()
                                        + "/tokens_public_client\""
                                        + "}")));

        LOG.infof("Keycloak started in mock mode: %s", server.baseUrl());

        Map<String, String> conf = new HashMap<>();
        conf.put("keycloak.url", server.baseUrl());
        conf.put("token-path", jwtBearerTokenPath.toString());
        conf.put("spiffe-token-path", spiffeSvidTokenPath.toString());
        return conf;
    }

    @Override
    public synchronized void stop() {
        if (server != null) {
            server.stop();
            LOG.info("Keycloak was shut down");
            server = null;
        }
    }

    @Override
    public void inject(TestInjector testInjector) {
        testInjector.injectIntoFields(server,
                new TestInjector.AnnotatedAndMatchesType(InjectWireMock.class, WireMockServer.class));
    }
}
