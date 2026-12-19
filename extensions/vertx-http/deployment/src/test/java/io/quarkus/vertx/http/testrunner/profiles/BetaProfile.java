package io.quarkus.vertx.http.testrunner.profiles;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class BetaProfile implements QuarkusTestProfile {

    public static final String USES = "quarkus.test.testrunner.beta-profile-uses";

    @Override
    public Map<String, String> getConfigOverrides() {
        System.setProperty(USES, String.valueOf(Integer.getInteger(USES, 0) + 1));
        return Map.of();
    }
}
