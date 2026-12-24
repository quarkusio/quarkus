package io.quarkus.it.extension;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(StoppedApplicationReleaseSecondProfileTest.Profile.class)
class StoppedApplicationReleaseSecondProfileTest extends StoppedApplicationReleaseTestBase {

    public static class Profile implements QuarkusTestProfile {
    }
}
