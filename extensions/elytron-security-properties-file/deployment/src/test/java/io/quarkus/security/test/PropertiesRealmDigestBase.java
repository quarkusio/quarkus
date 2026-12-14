package io.quarkus.security.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;

import io.restassured.RestAssured;

/**
 * Tests of the properties files realm with hashed passwords. The hashes are computed as
 * {@code ALG( username ":" realm ":" password )} with the default {@code Quarkus} realm name.
 */
public abstract class PropertiesRealmDigestBase {

    static final String REALM_NAME = "Quarkus";

    static final Class<?>[] testClasses = {
            TestApplication.class, RolesEndpointClassLevel.class, SubjectExposingResource.class
    };

    static StringAsset hashedUsers(String jdkAlgorithm) {
        return new StringAsset("scott=" + hash(jdkAlgorithm, "scott", "jb0ss") + "\n"
                + "stuart=" + hash(jdkAlgorithm, "stuart", "test") + "\n");
    }

    static String hash(String jdkAlgorithm, String user, String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance(jdkAlgorithm);
            return HexFormat.of()
                    .formatHex(digest.digest((user + ":" + REALM_NAME + ":" + password).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void testLoginSuccess() {
        String body = RestAssured.given().auth().preemptive().basic("scott", "jb0ss")
                .when().get("/jaxrs-secured/subject/secured").then()
                .statusCode(200)
                .extract().asString();
        assertThat(body).isEqualTo("scott");
    }

    @Test
    public void testWrongPassword() {
        RestAssured.given().auth().preemptive().basic("scott", "wrong")
                .when().get("/jaxrs-secured/subject/secured").then()
                .statusCode(401);
    }

    @Test
    public void testRoleFailure() {
        RestAssured.given().auth().preemptive().basic("stuart", "test")
                .when().get("/jaxrs-secured/rolesClass").then()
                .statusCode(403);
    }
}
