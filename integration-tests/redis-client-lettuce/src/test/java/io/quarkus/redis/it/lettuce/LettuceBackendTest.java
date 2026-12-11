package io.quarkus.redis.it.lettuce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.hamcrest.CoreMatchers;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.path.json.JsonPath;
import io.vertx.core.json.JsonObject;

@QuarkusTest
class LettuceBackendTest {

    /** How long an asynchronous outcome (Pub/Sub delivery, background indexing) is waited for. */
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    String getKey(String k) {
        return k;
    }

    @Test
    public void ping() {
        RestAssured.given()
                .when()
                .get("/lettuce/ping")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("PONG"));
    }

    @Test
    public void healthCheckPingsEveryDataSourceThroughLettuce() {
        RestAssured.given()
                .when()
                .get("/q/health/ready")
                .then()
                .statusCode(200)
                .body("status", CoreMatchers.is("UP"),
                        "checks.name", Matchers.contains("Redis connection health check"),
                        "checks[0].data", Matchers.aMapWithSize(6),
                        "checks[0].data", Matchers.hasEntry("default", "PONG"),
                        "checks[0].data", Matchers.hasEntry("secure", "PONG"),
                        "checks[0].data", Matchers.hasEntry("cluster", "PONG"),
                        "checks[0].data", Matchers.hasEntry("sentinel", "PONG"),
                        "checks[0].data", Matchers.hasEntry("replication", "PONG"),
                        "checks[0].data", Matchers.hasEntry("provided", "PONG"));
    }

    @Test
    public void commandsAndPoolsAreMeasuredByMicrometer() {
        RestAssured.given().when().get("/lettuce/provided/ping").then().statusCode(200);

        // the meters the Vert.x client records, for a client that has no Vert.x client; a command is recorded a
        // moment after it completes
        Pattern commands = Pattern.compile(
                "^redis_commands_success_total\\{[^}]*client_name=\"provided\"[^}]*} [1-9]", Pattern.MULTILINE);
        Pattern pool = Pattern.compile(
                "^redis_pool_idle\\{[^}]*pool_name=\"provided\"[^}]*} 6", Pattern.MULTILINE);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            String metrics = RestAssured.given().when().get("/q/metrics").then().statusCode(200).extract().asString();
            assertThat(metrics).containsPattern(commands).containsPattern(pool);
        });
    }

    @Test
    public void noVertxClientIsCreated() {
        RestAssured.given()
                .when()
                .get("/lettuce/vertx-clients")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("0"));
    }

    @Test
    public void pingCommand() {
        RestAssured.given()
                .when()
                .get("/lettuce/ping/command")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("PONG"));
    }

    @Test
    public void connectionPing() {
        // the Lettuce connection bean, through Lettuce's own synchronous API
        RestAssured.given()
                .when()
                .get("/lettuce/connection/ping")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("PONG"));
    }

    @Test
    public void securePing() {
        RestAssured.given()
                .when()
                .get("/lettuce/secure/ping")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("PONG"));
    }

    @Test
    public void clusterPing() {
        RestAssured.given()
                .when()
                .get("/lettuce/cluster/ping")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("PONG"));
    }

    @Test
    public void clusterTopologyIsDiscoveredFromTheSeeds() {
        // three seeds are configured, the three replicas are discovered
        RestAssured.given()
                .when()
                .get("/lettuce/cluster/topology")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("3,3"));
    }

    @Test
    public void clusterValueSetGet() {
        // keys hashing to different slots, so they live on different nodes
        for (int i = 0; i < 10; i++) {
            String key = getKey("cluster-value-" + i);
            RestAssured.given().body("v" + i).when().post("/lettuce/cluster/value/" + key).then().statusCode(204);
        }
        for (int i = 0; i < 10; i++) {
            String key = getKey("cluster-value-" + i);
            RestAssured.given().when().get("/lettuce/cluster/value/" + key).then()
                    .statusCode(200).body(CoreMatchers.is("v" + i));
        }
    }

    @Test
    public void clusterKeyScan() {
        String prefix = getKey("cluster-scan-");
        for (int i = 0; i < 5; i++) {
            RestAssured.given().body("v").when().post("/lettuce/cluster/value/" + prefix + i).then().statusCode(204);
        }
        RestAssured.given().queryParam("match", prefix + "*").when().get("/lettuce/cluster/key/scan").then()
                .statusCode(200)
                .body("$", CoreMatchers.hasItems(prefix + "0", prefix + "1", prefix + "2", prefix + "3", prefix + "4"))
                .body("size()", CoreMatchers.is(5));
    }

    @Test
    public void clusterRejectsTransactions() {
        String key = getKey("cluster-tx");
        RestAssured.given().body("v").when().post("/lettuce/cluster/with-transaction/" + key).then()
                .statusCode(200)
                .body(CoreMatchers.containsString("not supported on a Redis cluster"));
        RestAssured.given().when().get("/lettuce/cluster/value/" + key).then().statusCode(204);
    }

    @Test
    public void providedPing() {
        RestAssured.given().when().get("/lettuce/provided/ping").then()
                .statusCode(200).body(CoreMatchers.is("PONG"));
    }

    @Test
    public void providedClientConnectsToTheProvidedDatabase() {
        RestAssured.given().when().get("/lettuce/provided/database").then()
                .statusCode(200).body(CoreMatchers.is("3"));
    }

    @Test
    public void providedClientIsNamedByTheClientCustomizer() {
        RestAssured.given().when().get("/lettuce/provided/client-name").then()
                .statusCode(200).body(CoreMatchers.is("named-by-customizer"));
    }

    @Test
    public void sentinelPing() {
        RestAssured.given().when().get("/lettuce/sentinel/ping").then()
                .statusCode(200).body(CoreMatchers.is("PONG"));
    }

    @Test
    public void sentinelConnectsToTheMaster() {
        RestAssured.given().when().get("/lettuce/sentinel/role").then()
                .statusCode(200).body(CoreMatchers.is("master"));
    }

    @Test
    public void sentinelValueSetGet() {
        String key = getKey("sentinel-value");
        RestAssured.given().body("s1").when().post("/lettuce/sentinel/value/" + key).then().statusCode(204);
        RestAssured.given().when().get("/lettuce/sentinel/value/" + key).then()
                .statusCode(200).body(CoreMatchers.is("s1"));
    }

    @Test
    public void replicationPing() {
        RestAssured.given().when().get("/lettuce/replication/ping").then()
                .statusCode(200).body(CoreMatchers.is("PONG"));
    }

    @Test
    public void replicationWritesToTheMaster() {
        String key = getKey("replication-value");
        RestAssured.given().when().get("/lettuce/replication/role").then()
                .statusCode(200).body(CoreMatchers.is("master"));
        RestAssured.given().body("r1").when().post("/lettuce/replication/value/" + key).then().statusCode(204);
        RestAssured.given().when().get("/lettuce/replication/value/" + key).then()
                .statusCode(200).body(CoreMatchers.is("r1"));
    }

    @Test
    public void dataSourcesAreServedByLettuce() {
        RestAssured.given()
                .when()
                .get("/lettuce/backend")
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("lettuce"));
    }

    @Test
    public void valueSetGet() {
        String key = getKey("value-sync");
        String value = "lettuce-value";

        RestAssured.given()
                .when()
                .get("/lettuce/value/" + key)
                .then()
                .statusCode(204);

        RestAssured.given()
                .body(value)
                .when()
                .post("/lettuce/value/" + key)
                .then()
                .statusCode(204);

        RestAssured.given()
                .when()
                .get("/lettuce/value/" + key)
                .then()
                .statusCode(200)
                .body(CoreMatchers.is(value));
    }

    @Test
    public void valueLcs() {
        String key1 = getKey("lcs-1");
        String key2 = getKey("lcs-2");

        RestAssured.given()
                .body("ohmytext")
                .when()
                .post("/lettuce/value/" + key1)
                .then()
                .statusCode(204);

        RestAssured.given()
                .body("mynewtext")
                .when()
                .post("/lettuce/value/" + key2)
                .then()
                .statusCode(204);

        RestAssured.given()
                .when()
                .get("/lettuce/value/lcs/" + key1 + "/" + key2)
                .then()
                .statusCode(200)
                .body(CoreMatchers.is("mytext,6"));
    }

    @Test
    public void valueGetReactive() {
        String key = getKey("value-reactive");
        String value = "lettuce-reactive";

        RestAssured.given()
                .body(value)
                .when()
                .post("/lettuce/value/" + key)
                .then()
                .statusCode(204);

        RestAssured.given()
                .when()
                .get("/lettuce/reactive/" + key)
                .then()
                .statusCode(200)
                .body(CoreMatchers.is(value));
    }

    @Test
    public void selectChangesDatabase() {
        String key = getKey("select-key");
        try {
            RestAssured.given().body("db0").when().post("/lettuce/value/" + key).then().statusCode(204);

            RestAssured.given().when().post("/lettuce/select/1").then().statusCode(204);

            RestAssured.given().when().get("/lettuce/value/" + key).then().statusCode(204);

            RestAssured.given().body("db1").when().post("/lettuce/value/" + key).then().statusCode(204);
            RestAssured.given().when().get("/lettuce/value/" + key).then()
                    .statusCode(200).body(CoreMatchers.is("db1"));

            RestAssured.given().when().post("/lettuce/select/0").then().statusCode(204);
            RestAssured.given().when().get("/lettuce/value/" + key).then()
                    .statusCode(200).body(CoreMatchers.is("db0"));
        } finally {
            RestAssured.given().when().post("/lettuce/select/1").then().statusCode(204);
            RestAssured.given().when().delete("/lettuce/flushall").then().statusCode(204);
            RestAssured.given().when().post("/lettuce/select/0").then().statusCode(204);
        }
    }

    @Test
    public void flushall() {
        String key = getKey("flush-key");

        RestAssured.given()
                .body("to-be-flushed")
                .when()
                .post("/lettuce/value/" + key)
                .then()
                .statusCode(204);

        RestAssured.given()
                .when()
                .delete("/lettuce/flushall")
                .then()
                .statusCode(204);

        RestAssured.given()
                .when()
                .get("/lettuce/value/" + key)
                .then()
                .statusCode(204);
    }

    @Test
    public void keyExistsAndDel() {
        String key = getKey("key-exists");
        RestAssured.given().body("v").when().post("/lettuce/value/" + key).then().statusCode(204);

        RestAssured.given().when().get("/lettuce/key/exists/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().delete("/lettuce/key/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1"));

        RestAssured.given().when().get("/lettuce/key/exists/" + key).then()
                .statusCode(200).body(CoreMatchers.is("false"));
    }

    @Test
    public void keyExpireTtlPersist() {
        String key = getKey("key-ttl");
        RestAssured.given().body("v").when().post("/lettuce/value/" + key).then().statusCode(204);

        RestAssured.given().when().post("/lettuce/key/expire/" + key + "/100").then()
                .statusCode(200).body(CoreMatchers.is("true"));

        long ttl = Long.parseLong(RestAssured.given().when().get("/lettuce/key/ttl/" + key)
                .then().statusCode(200).extract().asString());
        assert ttl > 0 && ttl <= 100 : "expected ttl in (0, 100], got " + ttl;

        RestAssured.given().when().post("/lettuce/key/persist/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().get("/lettuce/key/ttl/" + key).then()
                .statusCode(200).body(CoreMatchers.is("-1"));
    }

    @Test
    public void keyReactiveTtl() {
        String key = getKey("key-reactive-ttl");
        RestAssured.given().body("v").when().post("/lettuce/value/" + key).then().statusCode(204);
        RestAssured.given().when().post("/lettuce/key/expire/" + key + "/200").then().statusCode(200);

        long ttl = Long.parseLong(RestAssured.given().when().get("/lettuce/key/reactive/ttl/" + key)
                .then().statusCode(200).extract().asString());
        assert ttl > 0 && ttl <= 200 : "expected ttl in (0, 200], got " + ttl;
    }

    @Test
    public void keyRenameAndCopy() {
        String src = getKey("key-src");
        String dst = getKey("key-dst");
        String copyDst = getKey("key-copy-dst");
        RestAssured.given().body("payload").when().post("/lettuce/value/" + src).then().statusCode(204);

        RestAssured.given().when().post("/lettuce/key/copy/" + src + "/" + copyDst).then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().get("/lettuce/value/" + copyDst).then()
                .statusCode(200).body(CoreMatchers.is("payload"));

        RestAssured.given().when().post("/lettuce/key/rename/" + src + "/" + dst).then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/key/exists/" + src).then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().when().get("/lettuce/value/" + dst).then()
                .statusCode(200).body(CoreMatchers.is("payload"));
    }

    @Test
    public void keyType() {
        String key = getKey("key-type");
        RestAssured.given().body("v").when().post("/lettuce/value/" + key).then().statusCode(204);
        RestAssured.given().when().get("/lettuce/key/type/" + key).then()
                .statusCode(200).body(CoreMatchers.is("STRING"));

        String missing = getKey("key-type-missing");
        RestAssured.given().when().get("/lettuce/key/type/" + missing).then()
                .statusCode(200).body(CoreMatchers.is("NONE"));
    }

    @Test
    public void keyScan() {
        String prefix = getKey("scan-");
        for (int i = 0; i < 5; i++) {
            RestAssured.given().body("v").when().post("/lettuce/value/" + prefix + i).then().statusCode(204);
        }
        RestAssured.given().queryParam("match", prefix + "*").when().get("/lettuce/key/scan").then()
                .statusCode(200)
                .body("$", CoreMatchers.hasItems(prefix + "0", prefix + "1", prefix + "2", prefix + "3", prefix + "4"));
    }

    @Test
    public void hashSetGetAll() {
        String key = getKey("hash-sync");

        RestAssured.given().when().get("/lettuce/hash/" + key + "/f1").then()
                .statusCode(204);

        RestAssured.given().body("v1").when().post("/lettuce/hash/" + key + "/f1").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("v1-updated").when().post("/lettuce/hash/" + key + "/f1").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("v2").when().post("/lettuce/hash/" + key + "/f2").then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().get("/lettuce/hash/" + key + "/f1").then()
                .statusCode(200).body(CoreMatchers.is("v1-updated"));

        RestAssured.given().when().get("/lettuce/hash/" + key).then()
                .statusCode(200)
                .body("f1", CoreMatchers.is("v1-updated"))
                .body("f2", CoreMatchers.is("v2"))
                .body("size()", CoreMatchers.is(2));
    }

    @Test
    public void hashGetReactive() {
        String key = getKey("hash-reactive");

        RestAssured.given().body("rv").when().post("/lettuce/hash/" + key + "/field").then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().get("/lettuce/hash/reactive/" + key + "/field").then()
                .statusCode(200).body(CoreMatchers.is("rv"));
    }

    @Test
    public void listPushAndRange() {
        String key = getKey("list-sync");

        RestAssured.given().when().get("/lettuce/list/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of()));

        RestAssured.given().body("a").when().post("/lettuce/list/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().body("b").when().post("/lettuce/list/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().body("c").when().post("/lettuce/list/" + key).then()
                .statusCode(200).body(CoreMatchers.is("3"));

        RestAssured.given().when().get("/lettuce/list/" + key).then()
                .statusCode(200)
                .body("$", CoreMatchers.equalTo(List.of("c", "b", "a")));
    }

    @Test
    public void listRangeReactive() {
        String key = getKey("list-reactive");

        RestAssured.given().body("x").when().post("/lettuce/list/" + key).then().statusCode(200);
        RestAssured.given().body("y").when().post("/lettuce/list/" + key).then().statusCode(200);

        RestAssured.given().when().get("/lettuce/list/reactive/" + key).then()
                .statusCode(200)
                .body("$", CoreMatchers.equalTo(List.of("y", "x")));
    }

    @Test
    public void setAddMembersAndIsMember() {
        String key = getKey("set-sync");

        RestAssured.given().when().get("/lettuce/set/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of()));

        RestAssured.given().body("a").when().post("/lettuce/set/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().body("a").when().post("/lettuce/set/" + key).then()
                .statusCode(200).body(CoreMatchers.is("0"));
        RestAssured.given().body("b").when().post("/lettuce/set/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1"));

        RestAssured.given().when().get("/lettuce/set/" + key).then()
                .statusCode(200)
                .body("$", CoreMatchers.hasItems("a", "b"))
                .body("size()", CoreMatchers.is(2));

        RestAssured.given().when().get("/lettuce/set/ismember/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().get("/lettuce/set/ismember/" + key + "/missing").then()
                .statusCode(200).body(CoreMatchers.is("false"));
    }

    @Test
    public void setCardReactive() {
        String key = getKey("set-reactive");

        RestAssured.given().when().get("/lettuce/set/reactive/" + key).then()
                .statusCode(200).body(CoreMatchers.is("0"));

        RestAssured.given().body("x").when().post("/lettuce/set/" + key).then().statusCode(200);
        RestAssured.given().body("y").when().post("/lettuce/set/" + key).then().statusCode(200);

        RestAssured.given().when().get("/lettuce/set/reactive/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
    }

    @Test
    public void sortedSetAddCardScoreRank() {
        String key = getKey("zset-sync");

        RestAssured.given().when().get("/lettuce/sortedset/score/" + key + "/a").then()
                .statusCode(204);

        RestAssured.given().body("a").when().post("/lettuce/sortedset/add/" + key + "/1.0").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("a").when().post("/lettuce/sortedset/add/" + key + "/1.0").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("b").when().post("/lettuce/sortedset/add/" + key + "/2.5").then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().get("/lettuce/sortedset/card/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/sortedset/score/" + key + "/b").then()
                .statusCode(200).body(CoreMatchers.is("2.5"));
        RestAssured.given().when().get("/lettuce/sortedset/rank/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("0"));
        RestAssured.given().when().get("/lettuce/sortedset/rank/" + key + "/b").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/sortedset/rank/" + key + "/missing").then()
                .statusCode(204);
    }

    @Test
    public void sortedSetPopMin() {
        String key = getKey("zset-popmin");

        RestAssured.given().body("low").when().post("/lettuce/sortedset/add/" + key + "/1.0").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("high").when().post("/lettuce/sortedset/add/" + key + "/9.0").then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().post("/lettuce/sortedset/popmin/" + key).then()
                .statusCode(200).body(CoreMatchers.is("low,1.0"));
        RestAssured.given().when().get("/lettuce/sortedset/card/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1"));
    }

    @Test
    public void sortedSetRangeCommands() {
        String key = getKey("zset-range");
        String dest = getKey("zset-range-dest");

        RestAssured.given().body("a").when().post("/lettuce/sortedset/add/" + key + "/1.0").then().statusCode(200);
        RestAssured.given().body("b").when().post("/lettuce/sortedset/add/" + key + "/2.0").then().statusCode(200);
        RestAssured.given().body("c").when().post("/lettuce/sortedset/add/" + key + "/3.0").then().statusCode(200);
        RestAssured.given().body("d").when().post("/lettuce/sortedset/add/" + key + "/4.0").then().statusCode(200);

        // ZRANGE ... REV orders from the highest score down
        RestAssured.given().when().get("/lettuce/sortedset/range/" + key + "/0/-1?rev=true").then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of("d", "c", "b", "a")));
        // ZRANGE ... BYSCORE LIMIT 1 2 skips the lowest match and then takes two
        RestAssured.given().when().get("/lettuce/sortedset/rangebyscore/" + key + "/1.0/4.0?offset=1&count=2").then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of("b", "c")));
        // ZRANGESTORE copies the two lowest-ranked members into the destination
        RestAssured.given().when().post("/lettuce/sortedset/rangestore/" + dest + "/" + key + "/0/1").then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/sortedset/range/" + dest + "/0/-1").then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of("a", "b")));
    }

    @Test
    public void sortedSetScoreReactive() {
        String key = getKey("zset-reactive");

        RestAssured.given().body("m").when().post("/lettuce/sortedset/add/" + key + "/5.0").then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().get("/lettuce/sortedset/reactive/score/" + key + "/m").then()
                .statusCode(200).body(CoreMatchers.is("5.0"));
    }

    @Test
    public void bitmapSetBitGetBitBitCount() {
        String key = getKey("bitmap-sync");

        RestAssured.given().when().get("/lettuce/bitmap/bitcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("0"));

        RestAssured.given().body("1").when().post("/lettuce/bitmap/setbit/" + key + "/7").then()
                .statusCode(200).body(CoreMatchers.is("0"));
        RestAssured.given().body("1").when().post("/lettuce/bitmap/setbit/" + key + "/7").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().body("1").when().post("/lettuce/bitmap/setbit/" + key + "/100").then()
                .statusCode(200).body(CoreMatchers.is("0"));

        RestAssured.given().when().get("/lettuce/bitmap/getbit/" + key + "/7").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/bitmap/getbit/" + key + "/8").then()
                .statusCode(200).body(CoreMatchers.is("0"));
        RestAssured.given().when().get("/lettuce/bitmap/bitcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
    }

    @Test
    public void bitmapBitField() {
        String key = getKey("bitmap-bitfield");

        // SET i8 #2 5 -> previous 0, GET i8 16 -> 5, INCRBY i8 #2 1 -> 6
        RestAssured.given().body("5").when().post("/lettuce/bitmap/bitfield/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(0, 5, 6)));
        // second round reads the incremented value back as the previous one
        RestAssured.given().body("9").when().post("/lettuce/bitmap/bitfield/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(6, 9, 10)));
        // the write landed at absolute bit 16 (#2 * 8), not at bit 2
        RestAssured.given().when().get("/lettuce/bitmap/getbit/" + key + "/2").then()
                .statusCode(200).body(CoreMatchers.is("0"));
        RestAssured.given().when().get("/lettuce/bitmap/bitcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
    }

    @Test
    public void bitmapBitCountReactive() {
        String key = getKey("bitmap-reactive");

        RestAssured.given().when().get("/lettuce/bitmap/reactive/bitcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("0"));

        RestAssured.given().body("1").when().post("/lettuce/bitmap/setbit/" + key + "/0").then().statusCode(200);
        RestAssured.given().body("1").when().post("/lettuce/bitmap/setbit/" + key + "/3").then().statusCode(200);
        RestAssured.given().body("1").when().post("/lettuce/bitmap/setbit/" + key + "/9").then().statusCode(200);

        RestAssured.given().when().get("/lettuce/bitmap/reactive/bitcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("3"));
    }

    @Test
    public void hyperloglogPfAddPfCount() {
        String key = getKey("hll-sync");

        RestAssured.given().when().get("/lettuce/hyperloglog/pfcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("0"));

        RestAssured.given().body("a,b,c").when().post("/lettuce/hyperloglog/pfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));
        // re-adding already-observed elements alters no register
        RestAssured.given().body("a,b").when().post("/lettuce/hyperloglog/pfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("d").when().post("/lettuce/hyperloglog/pfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));

        // small cardinalities are exact
        RestAssured.given().when().get("/lettuce/hyperloglog/pfcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("4"));
        RestAssured.given().when().get("/lettuce/key/type/" + key).then()
                .statusCode(200).body(CoreMatchers.is("STRING"));
    }

    @Test
    public void hyperloglogPfMergeAndUnionCount() {
        String key1 = getKey("hll-merge-1");
        String key2 = getKey("hll-merge-2");
        String dest = getKey("hll-merge-dest");

        RestAssured.given().body("a,b,c").when().post("/lettuce/hyperloglog/pfadd/" + key1).then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("c,d,e").when().post("/lettuce/hyperloglog/pfadd/" + key2).then()
                .statusCode(200).body(CoreMatchers.is("true"));

        // union count over two keys does not modify either of them
        RestAssured.given().when().get("/lettuce/hyperloglog/pfcount/" + key1 + "/" + key2).then()
                .statusCode(200).body(CoreMatchers.is("5"));
        RestAssured.given().when().get("/lettuce/hyperloglog/pfcount/" + key1).then()
                .statusCode(200).body(CoreMatchers.is("3"));

        RestAssured.given().when().post("/lettuce/hyperloglog/pfmerge/" + dest + "/" + key1 + "/" + key2).then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/hyperloglog/pfcount/" + dest).then()
                .statusCode(200).body(CoreMatchers.is("5"));
        RestAssured.given().when().get("/lettuce/key/exists/" + dest).then()
                .statusCode(200).body(CoreMatchers.is("true"));
    }

    @Test
    public void hyperloglogReactive() {
        String key = getKey("hll-reactive");

        RestAssured.given().when().get("/lettuce/hyperloglog/reactive/pfcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("0"));

        RestAssured.given().body("x,y").when().post("/lettuce/hyperloglog/reactive/pfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("x").when().post("/lettuce/hyperloglog/reactive/pfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("false"));

        RestAssured.given().when().get("/lettuce/hyperloglog/reactive/pfcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
        // blocking and reactive views agree on the same key
        RestAssured.given().when().get("/lettuce/hyperloglog/pfcount/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
    }

    private void addSicily(String key) {
        RestAssured.given().body("Palermo").when().post("/lettuce/geo/add/" + key + "/13.361389/38.115556").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("Catania").when().post("/lettuce/geo/add/" + key + "/15.087269/37.502669").then()
                .statusCode(200).body(CoreMatchers.is("true"));
    }

    @Test
    public void geoAddDistHashPos() {
        String key = getKey("geo-sync");

        RestAssured.given().when().get("/lettuce/geo/dist/" + key + "/Palermo/Catania").then()
                .statusCode(204);

        addSicily(key);
        // re-adding an existing member at the same position adds nothing
        RestAssured.given().body("Palermo").when().post("/lettuce/geo/add/" + key + "/13.361389/38.115556").then()
                .statusCode(200).body(CoreMatchers.is("false"));

        double distance = Double.parseDouble(RestAssured.given().when()
                .get("/lettuce/geo/dist/" + key + "/Palermo/Catania").then().statusCode(200).extract().asString());
        assertThat(distance).isCloseTo(166.2742, within(0.001));
        RestAssured.given().when().get("/lettuce/geo/dist/" + key + "/Palermo/missing").then()
                .statusCode(204);

        RestAssured.given().when().get("/lettuce/geo/hash/" + key + "/Palermo").then()
                .statusCode(200).body(CoreMatchers.is("sqc8b49rny0"));
        RestAssured.given().when().get("/lettuce/geo/hash/" + key + "/Catania").then()
                .statusCode(200).body(CoreMatchers.is("sqdtr74hyu0"));
        RestAssured.given().when().get("/lettuce/geo/hash/" + key + "/missing").then()
                .statusCode(204);

        String[] position = RestAssured.given().when().get("/lettuce/geo/pos/" + key + "/Palermo").then()
                .statusCode(200).extract().asString().split(",");
        // geohash encoding loses precision, so the stored position is only close to the submitted one
        assertThat(Double.parseDouble(position[0])).isCloseTo(13.361389, within(0.0001));
        assertThat(Double.parseDouble(position[1])).isCloseTo(38.115556, within(0.0001));
        RestAssured.given().when().get("/lettuce/geo/pos/" + key + "/missing").then()
                .statusCode(204);

        // a geo index is stored as a sorted set
        RestAssured.given().when().get("/lettuce/key/type/" + key).then()
                .statusCode(200).body(CoreMatchers.is("ZSET"));
    }

    @Test
    public void geoSearchAndRadiusByMember() {
        String key = getKey("geo-search");
        addSicily(key);

        List<String> found = RestAssured.given()
                .queryParam("longitude", 15).queryParam("latitude", 37).queryParam("radius", 200)
                .when().get("/lettuce/geo/search/" + key).then()
                .statusCode(200).extract().jsonPath().getList("$", String.class);
        assertThat(found).as("members within 200 km").hasSize(2);
        // ascending: Catania (~56 km) comes before Palermo (~190 km)
        String[] first = found.get(0).split(",");
        String[] second = found.get(1).split(",");
        assertThat(first[0]).isEqualTo("Catania");
        assertThat(Double.parseDouble(first[1])).isCloseTo(56.4413, within(0.001));
        assertThat(second[0]).isEqualTo("Palermo");
        assertThat(Double.parseDouble(second[1])).isCloseTo(190.4424, within(0.001));

        RestAssured.given()
                .queryParam("longitude", 15).queryParam("latitude", 37).queryParam("radius", 100)
                .when().get("/lettuce/geo/search/" + key).then()
                .statusCode(200).body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.startsWith("Catania,"));

        RestAssured.given().when().get("/lettuce/geo/radiusbymember/" + key + "/Catania/200").then()
                .statusCode(200)
                .body("$", CoreMatchers.hasItems("Palermo", "Catania"))
                .body("size()", CoreMatchers.is(2));
        // Palermo is ~166 km from Catania, so only Catania itself is within 100 km
        RestAssured.given().when().get("/lettuce/geo/radiusbymember/" + key + "/Catania/100").then()
                .statusCode(200)
                .body("$", CoreMatchers.equalTo(List.of("Catania")));
    }

    @Test
    public void geoSearchStore() {
        String key = getKey("geo-store-src");
        String dest = getKey("geo-store-dest");
        addSicily(key);

        RestAssured.given().when().post("/lettuce/geo/searchstore/" + dest + "/" + key + "/Palermo/200").then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/key/type/" + dest).then()
                .statusCode(200).body(CoreMatchers.is("ZSET"));
        // the destination is a full geo index: positions survive the copy
        RestAssured.given().when().get("/lettuce/geo/hash/" + dest + "/Catania").then()
                .statusCode(200).body(CoreMatchers.is("sqdtr74hyu0"));

        // a narrower radius overwrites the destination with fewer members
        RestAssured.given().when().post("/lettuce/geo/searchstore/" + dest + "/" + key + "/Palermo/100").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/sortedset/card/" + dest).then()
                .statusCode(200).body(CoreMatchers.is("1"));
    }

    @Test
    public void geoReactive() {
        String key = getKey("geo-reactive");

        RestAssured.given().when().get("/lettuce/geo/reactive/dist/" + key + "/Palermo/Catania").then()
                .statusCode(204);

        RestAssured.given().body("Palermo").when().post("/lettuce/geo/reactive/add/" + key + "/13.361389/38.115556")
                .then().statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("Catania").when().post("/lettuce/geo/reactive/add/" + key + "/15.087269/37.502669")
                .then().statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("Catania").when().post("/lettuce/geo/reactive/add/" + key + "/15.087269/37.502669")
                .then().statusCode(200).body(CoreMatchers.is("false"));

        double distance = Double.parseDouble(RestAssured.given().when()
                .get("/lettuce/geo/reactive/dist/" + key + "/Palermo/Catania").then().statusCode(200).extract()
                .asString());
        assertThat(distance).isCloseTo(166.2742, within(0.001));
        // blocking and reactive views agree on the same key
        RestAssured.given().when().get("/lettuce/geo/hash/" + key + "/Palermo").then()
                .statusCode(200).body(CoreMatchers.is("sqc8b49rny0"));
    }

    @Test
    public void bloomAddExists() {
        String key = getKey("bloom-sync");

        RestAssured.given().when().get("/lettuce/bloom/bfexists/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("false"));

        RestAssured.given().body("a").when().post("/lettuce/bloom/bfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));
        // an item already in the filter is not added again
        RestAssured.given().body("a").when().post("/lettuce/bloom/bfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("false"));

        RestAssured.given().when().get("/lettuce/bloom/bfexists/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().get("/lettuce/bloom/bfexists/" + key + "/z").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().when().get("/lettuce/key/exists/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));
    }

    @Test
    public void bloomMAddMExists() {
        String key = getKey("bloom-multi");

        // the duplicate "a" within the same call is reported as not added
        RestAssured.given().body("a,b,c,a").when().post("/lettuce/bloom/bfmadd/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, true, false)));
        RestAssured.given().queryParam("values", "a,b,z").when().get("/lettuce/bloom/bfmexists/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));
    }

    @Test
    public void bloomReserveInsert() {
        String key = getKey("bloom-reserve");

        RestAssured.given().queryParam("nonScaling", true).when()
                .post("/lettuce/bloom/bfreserve/" + key + "/0.01/100").then()
                .statusCode(204);
        // NOCREATE is fine because the filter was reserved above
        RestAssured.given().queryParam("nocreate", true).body("a,b,a").when()
                .post("/lettuce/bloom/bfinsert/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));
        RestAssured.given().when().get("/lettuce/bloom/bfexists/" + key + "/b").then()
                .statusCode(200).body(CoreMatchers.is("true"));

        // insert into a brand-new key creates the filter with the given capacity
        String created = getKey("bloom-insert-create");
        RestAssured.given().queryParam("capacity", 50).body("x,y").when()
                .post("/lettuce/bloom/bfinsert/" + created).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true)));
        RestAssured.given().queryParam("values", "x,y,q").when().get("/lettuce/bloom/bfmexists/" + created).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));
    }

    @Test
    public void bloomReactive() {
        String key = getKey("bloom-reactive");

        RestAssured.given().when().get("/lettuce/bloom/reactive/bfexists/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("a").when().post("/lettuce/bloom/reactive/bfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().body("a").when().post("/lettuce/bloom/reactive/bfadd/" + key).then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("b,c,a").when().post("/lettuce/bloom/reactive/bfmadd/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));
        RestAssured.given().queryParam("values", "a,b,c,z").when()
                .get("/lettuce/bloom/reactive/bfmexists/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, true, false)));
        // blocking and reactive views agree on the same key
        RestAssured.given().when().get("/lettuce/bloom/bfexists/" + key + "/c").then()
                .statusCode(200).body(CoreMatchers.is("true"));
    }

    @Test
    public void withConnectionBlockingClientIds() {
        String body = RestAssured.given().when().get("/lettuce/with-connection/client-ids")
                .then().statusCode(200).extract().asString();
        String[] parts = body.split(",");
        long inside1 = Long.parseLong(parts[0]);
        long inside2 = Long.parseLong(parts[1]);
        long outside = Long.parseLong(parts[2]);
        assertThat(List.of(inside1, inside2, outside)).as("expected positive ids, got " + body).allMatch(id -> id > 0);
        assertThat(inside2).as("expected stable id inside block, got " + body).isEqualTo(inside1);
        assertThat(outside).as("expected fresh connection inside block, got " + body).isNotEqualTo(inside1);
    }

    @Test
    public void withConnectionReactiveClientIds() {
        String body = RestAssured.given().when().get("/lettuce/with-connection/reactive/client-ids")
                .then().statusCode(200).extract().asString();
        String[] parts = body.split(",");
        long inside1 = Long.parseLong(parts[0]);
        long inside2 = Long.parseLong(parts[1]);
        long outside = Long.parseLong(parts[2]);
        assertThat(List.of(inside1, inside2, outside)).as("expected positive ids, got " + body).allMatch(id -> id > 0);
        assertThat(inside2).as("expected stable id inside block, got " + body).isEqualTo(inside1);
        assertThat(outside).as("expected fresh connection inside block, got " + body).isNotEqualTo(inside1);
    }

    @Test
    public void withConnectionNestedReusesConnection() {
        String body = RestAssured.given().when().get("/lettuce/with-connection/nested")
                .then().statusCode(200).extract().asString();
        String[] parts = body.split(",");
        long outer = Long.parseLong(parts[0]);
        long inner = Long.parseLong(parts[1]);
        assertThat(inner).as("expected nested withConnection to reuse outer connection, got " + body).isEqualTo(outer);
    }

    @Test
    public void withTransactionBlocking() {
        String key = getKey("tx-blocking");
        String body = RestAssured.given().body("v1").when().post("/lettuce/with-transaction/blocking/" + key)
                .then().statusCode(200).extract().asString();
        assertThat(body).isEqualTo("false,2,v1");
        RestAssured.given().when().get("/lettuce/value/" + key).then()
                .statusCode(200).body(CoreMatchers.is("v1"));
    }

    @Test
    public void withTransactionReactive() {
        String key = getKey("tx-reactive");
        String body = RestAssured.given().body("rv1").when().post("/lettuce/with-transaction/reactive/" + key)
                .then().statusCode(200).extract().asString();
        assertThat(body).isEqualTo("false,2,rv1");
        RestAssured.given().when().get("/lettuce/value/" + key).then()
                .statusCode(200).body(CoreMatchers.is("rv1"));
    }

    @Test
    public void withTransactionDiscard() {
        String key = getKey("tx-discard");
        String body = RestAssured.given().body("v").when().post("/lettuce/with-transaction/discard/" + key)
                .then().statusCode(200).extract().asString();
        assertThat(body).isEqualTo("true,null");
        RestAssured.given().when().get("/lettuce/value/" + key).then().statusCode(204);
    }

    @Test
    public void withTransactionOptimistic() {
        String key = getKey("tx-optimistic");
        RestAssured.given().body("10").when().post("/lettuce/value/" + key).then().statusCode(204);
        String body = RestAssured.given().body("0").when().post("/lettuce/with-transaction/optimistic/" + key)
                .then().statusCode(200).extract().asString();
        assertThat(body).isEqualTo("false,10,100");
    }

    @Test
    public void withTransactionKey() {
        String key = getKey("tx-key");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/key/" + key)
                .then().statusCode(200).extract().asString();
        assertThat(body).isEqualTo("false,4,true,true,true,STRING");
    }

    @Test
    public void withTransactionSortedSet() {
        String key = getKey("tx-zset");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/sortedset/" + key)
                .then().statusCode(200).extract().asString();
        // after ZPOPMIN removed "a", ZRANGE 0 -1 REV WITHSCORES yields c then b, and ZRANGESTORE copies both
        assertThat(body).isEqualTo("false,6,true,2,3,a,1.0,c:3.0,b:2.0,2");
        RestAssured.given().when().get("/lettuce/sortedset/card/" + key + "-dst").then()
                .statusCode(200).body(CoreMatchers.is("2"));
    }

    @Test
    public void withTransactionHyperLogLog() {
        String key = getKey("tx-hll");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/hyperloglog/" + key)
                .then().statusCode(200).extract().asString();
        // pfadd(a,b,c) -> true, pfadd(a) -> false, pfadd(other: c,d) -> true, pfmerge -> null (discarded), pfcount(merged) -> 4
        assertThat(body).isEqualTo("false,5,true,false,true,true,4");
        RestAssured.given().when().get("/lettuce/hyperloglog/pfcount/" + key + "-merged").then()
                .statusCode(200).body(CoreMatchers.is("4"));
    }

    @Test
    public void withTransactionGeo() {
        String key = getKey("tx-geo");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/geo/" + key)
                .then().statusCode(200).extract().asString();
        // geoadd x2 -> true, geodist -> ~166 km, geopos(Palermo, missing) -> 2 entries with a null second,
        // geosearch from Palermo within 200 km ascending -> Palermo (0 km) then Catania
        assertThat(body).isEqualTo("false,5,true,true,166,2,true,Palermo,Catania");
        RestAssured.given().when().get("/lettuce/sortedset/card/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
    }

    private static String jsonSet(String key, String document) {
        return RestAssured.given().body(document).when().post("/lettuce/json/" + key)
                .then().statusCode(200).extract().asString();
    }

    @Test
    public void jsonSetGet() {
        String key = getKey("json-doc");
        String document = "{\"a\":2,\"b\":3,\"nested\":{\"a\":4,\"b\":null}}";

        RestAssured.given().when().get("/lettuce/json/" + key).then().statusCode(204);

        assertThat(jsonSet(key, document)).isEqualTo("[" + document + "]");
        RestAssured.given().when().get("/lettuce/json/" + key).then()
                .statusCode(200).body(CoreMatchers.is(document));
        RestAssured.given().queryParam("path", "$..b").when().get("/lettuce/json/path/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[3,null]"));

        String multi = RestAssured.given().queryParam("path", "$..a").queryParam("path", "$..b")
                .when().get("/lettuce/json/paths/" + key).then().statusCode(200).extract().asString();
        assertThat(new JsonObject(multi)).isEqualTo(new JsonObject("{\"$..a\":[2,4],\"$..b\":[3,null]}"));
    }

    @Test
    public void jsonSetNxXx() {
        String key = getKey("json-nxxx");
        jsonSet(key, "{\"name\":\"luke\"}");

        // NX creates the path, a second NX on the same path is a no-op
        RestAssured.given().queryParam("path", "$.friends").queryParam("nx", true).body("[\"Obiwan\",\"Han\"]")
                .when().post("/lettuce/json/" + key).then().statusCode(200);
        RestAssured.given().queryParam("path", "$.friends").queryParam("nx", true).body("[\"Leia\"]")
                .when().post("/lettuce/json/" + key).then().statusCode(200);
        RestAssured.given().queryParam("path", "$.friends").when().get("/lettuce/json/path/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[[\"Obiwan\",\"Han\"]]"));

        // XX only updates an existing path
        RestAssured.given().queryParam("path", "$.missing").queryParam("xx", true).body("\"nope\"")
                .when().post("/lettuce/json/" + key).then().statusCode(200);
        RestAssured.given().queryParam("path", "$.missing").when().get("/lettuce/json/path/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[]"));
        RestAssured.given().queryParam("path", "$.name").queryParam("xx", true).body("\"leia\"")
                .when().post("/lettuce/json/" + key).then().statusCode(200);
        RestAssured.given().queryParam("path", "$.name").when().get("/lettuce/json/path/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[\"leia\"]"));
    }

    @Test
    public void jsonTypedRoundTrip() {
        String key = getKey("json-person");
        RestAssured.given().body("luke,20").when().post("/lettuce/json/person/" + key).then()
                .statusCode(200).body(CoreMatchers.is("luke,20,true"));
        // Jackson decides the property order of the stored document (alphabetical since Jackson 3), so compare the
        // documents rather than the text
        String stored = RestAssured.given().when().get("/lettuce/json/" + key).then()
                .statusCode(200).extract().asString();
        assertThat(new JsonObject(stored)).isEqualTo(new JsonObject("{\"name\":\"luke\",\"age\":20}"));
    }

    @Test
    public void jsonArrays() {
        String key = getKey("json-arr");
        jsonSet(key, "{\"arr\":[1,2],\"nums\":[5,6,7]}");

        RestAssured.given().queryParam("path", "$.arr").body("a,b").when().post("/lettuce/json/arrappend/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[4]"));
        RestAssured.given().queryParam("path", "$.arr").when().get("/lettuce/json/arrlen/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[4]"));
        RestAssured.given().queryParam("path", "$.arr").when().get("/lettuce/json/path/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[[1,2,\"a\",\"b\"]]"));
        RestAssured.given().queryParam("path", "$.nums").when().post("/lettuce/json/arrpop/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[7]"));
        RestAssured.given().queryParam("path", "$.arr").when().get("/lettuce/json/type/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[\"array\"]"));

        // root-level array
        String rootArray = getKey("json-root-arr");
        jsonSet(rootArray, "[\"a\",\"b\"]");
        RestAssured.given().when().get("/lettuce/json/array/" + rootArray)
                .then().statusCode(200).body(CoreMatchers.is("[\"a\",\"b\"]"));
        RestAssured.given().when().get("/lettuce/json/arrlen/" + rootArray)
                .then().statusCode(200).body(CoreMatchers.is("[2]"));
    }

    @Test
    public void jsonNumbersStringsBooleans() {
        String key = getKey("json-scalars");
        jsonSet(key, "{\"a\":1,\"n\":{\"a\":2},\"s\":\"foo\",\"t\":true}");

        RestAssured.given().queryParam("path", "$..a").body("2").when().post("/lettuce/json/numincrby/" + key)
                // NUMINCRBY takes a double, so the incremented values come back as floats
                .then().statusCode(200).body(CoreMatchers.is("[3.0,4.0]"));
        RestAssured.given().queryParam("path", "$.s").body("bar").when().post("/lettuce/json/strappend/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[6]"));
        RestAssured.given().queryParam("path", "$.s").when().get("/lettuce/json/strlen/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[6]"));
        RestAssured.given().queryParam("path", "$.t").when().post("/lettuce/json/toggle/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[false]"));
        RestAssured.given().queryParam("path", "$.t").when().post("/lettuce/json/toggle/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[true]"));
        RestAssured.given().queryParam("path", "$..a").when().get("/lettuce/json/type/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[\"number\",\"number\"]"));
    }

    @Test
    public void jsonObjects() {
        String key = getKey("json-obj");
        jsonSet(key, "{\"a\":1,\"b\":2}");

        RestAssured.given().when().get("/lettuce/json/objkeys/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[\"a\",\"b\"]"));
        RestAssured.given().when().get("/lettuce/json/objlen/" + key)
                .then().statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/json/objlen/" + getKey("json-obj-missing"))
                .then().statusCode(204);
    }

    @Test
    public void jsonMget() {
        String doc1 = getKey("json-mget-1");
        String doc2 = getKey("json-mget-2");
        jsonSet(doc1, "{\"a\":1,\"nested\":{\"a\":3}}");
        jsonSet(doc2, "{\"a\":4,\"nested\":{\"a\":6}}");

        RestAssured.given().queryParam("path", "$..a")
                .queryParam("key", doc1).queryParam("key", doc2).queryParam("key", getKey("json-mget-missing"))
                .when().get("/lettuce/json/mget")
                .then().statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("[0]", CoreMatchers.is("[1,3]"))
                .body("[1]", CoreMatchers.is("[4,6]"))
                .body("[2]", CoreMatchers.nullValue());
    }

    @Test
    public void jsonClearDel() {
        String key = getKey("json-clear");
        jsonSet(key, "{\"obj\":{\"a\":1},\"arr\":[1,2],\"s\":\"x\"}");

        // JSON.CLEAR empties containers and zeroes numbers, strings are left alone
        RestAssured.given().queryParam("path", "$.*").when().post("/lettuce/json/clear/" + key)
                .then().statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().queryParam("path", "$.s").when().delete("/lettuce/json/" + key)
                .then().statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/json/" + key)
                .then().statusCode(200).body(CoreMatchers.is("{\"obj\":{},\"arr\":[]}"));

        RestAssured.given().when().delete("/lettuce/json/" + key)
                .then().statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/json/" + key).then().statusCode(204);
        RestAssured.given().when().delete("/lettuce/json/" + key)
                .then().statusCode(200).body(CoreMatchers.is("0"));
    }

    @Test
    public void jsonReactive() {
        String key = getKey("json-reactive");
        RestAssured.given().body("{\"a\":1,\"b\":\"two\"}").when().post("/lettuce/json/reactive/" + key)
                .then().statusCode(200).body(CoreMatchers.is("{\"a\":1,\"b\":\"two\"}"));
        RestAssured.given().queryParam("path", "$.b").when().get("/lettuce/json/reactive/" + key)
                .then().statusCode(200).body(CoreMatchers.is("[\"two\"]"));
    }

    @Test
    public void withTransactionJson() {
        String key = getKey("tx-json");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/json/" + key)
                .then().statusCode(200).extract().asString();
        // jsonSet -> null, arrappend -> [2], arrlen -> [2], numincrby -> null, strappend -> [14] ("luke skywalker"),
        // type -> [number] (NUMINCRBY takes a double, so age became a float), then the document, del of $.tags -> 1,
        // objkeys of $ -> [[name, age]]
        String prefix = "false,9,true,[2],[2],true,[14],[number],";
        String suffix = ",1,[[name, age]]";
        assertThat(body).startsWith(prefix);
        assertThat(body).endsWith(suffix);
        JsonObject document = new JsonObject(body.substring(prefix.length(), body.length() - suffix.length()));
        assertThat(document)
                .isEqualTo(new JsonObject("{\"name\":\"luke skywalker\",\"tags\":[\"jedi\",\"pilot\"],\"age\":22.0}"));
    }

    @Test
    public void cuckooAddExists() {
        String key = getKey("cf-sync");

        RestAssured.given().when().get("/lettuce/cuckoo/cfexists/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("false"));

        // unlike a bloom filter, a cuckoo filter keeps a count per item, so adding twice is allowed
        RestAssured.given().body("a").when().post("/lettuce/cuckoo/cfadd/" + key).then().statusCode(204);
        RestAssured.given().body("a").when().post("/lettuce/cuckoo/cfadd/" + key).then().statusCode(204);
        RestAssured.given().body("a").when().post("/lettuce/cuckoo/cfaddnx/" + key).then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("b").when().post("/lettuce/cuckoo/cfaddnx/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));

        RestAssured.given().when().get("/lettuce/cuckoo/cfexists/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().get("/lettuce/cuckoo/cfexists/" + key + "/z").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().when().get("/lettuce/cuckoo/cfcount/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/cuckoo/cfcount/" + key + "/b").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/cuckoo/cfcount/" + key + "/z").then()
                .statusCode(200).body(CoreMatchers.is("0"));
        RestAssured.given().queryParam("values", "a,b,z").when().get("/lettuce/cuckoo/cfmexists/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));
        RestAssured.given().when().get("/lettuce/key/exists/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));
    }

    @Test
    public void cuckooDel() {
        String key = getKey("cf-del");

        RestAssured.given().body("a").when().post("/lettuce/cuckoo/cfadd/" + key).then().statusCode(204);
        RestAssured.given().body("a").when().post("/lettuce/cuckoo/cfadd/" + key).then().statusCode(204);

        // one deletion per copy, then the item is gone
        RestAssured.given().when().delete("/lettuce/cuckoo/cfdel/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().delete("/lettuce/cuckoo/cfdel/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().delete("/lettuce/cuckoo/cfdel/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().when().get("/lettuce/cuckoo/cfexists/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("false"));

        // deleting from a filter that does not exist is an error on the server side
        RestAssured.given().when().delete("/lettuce/cuckoo/cfdel/" + getKey("cf-missing") + "/a").then()
                .statusCode(500);
    }

    @Test
    public void cuckooReserveInsert() {
        String key = getKey("cf-reserve");

        RestAssured.given().queryParam("bucketSize", 2).queryParam("maxIterations", 20).queryParam("expansion", 1)
                .when().post("/lettuce/cuckoo/cfreserve/" + key + "/100").then()
                .statusCode(204);
        // NOCREATE is fine because the filter was reserved above; the duplicate "a" is stored twice
        RestAssured.given().queryParam("nocreate", true).body("a,b,a").when()
                .post("/lettuce/cuckoo/cfinsert/" + key).then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/cuckoo/cfcount/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().queryParam("nocreate", true).body("a,c").when()
                .post("/lettuce/cuckoo/cfinsertnx/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(false, true)));

        // insert into a brand-new key creates the filter with the given capacity
        String created = getKey("cf-insert-create");
        RestAssured.given().queryParam("capacity", 50).body("x,y,x").when()
                .post("/lettuce/cuckoo/cfinsertnx/" + created).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));
        RestAssured.given().queryParam("values", "x,y,q").when().get("/lettuce/cuckoo/cfmexists/" + created).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));

        // NOCREATE on a missing key is refused by the server
        RestAssured.given().queryParam("nocreate", true).body("a").when()
                .post("/lettuce/cuckoo/cfinsert/" + getKey("cf-insert-missing")).then()
                .statusCode(500);
    }

    @Test
    public void cuckooReactive() {
        String key = getKey("cf-reactive");

        RestAssured.given().when().get("/lettuce/cuckoo/reactive/cfexists/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("a").when().post("/lettuce/cuckoo/reactive/cfadd/" + key).then().statusCode(204);
        RestAssured.given().body("a").when().post("/lettuce/cuckoo/reactive/cfaddnx/" + key).then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().body("b").when().post("/lettuce/cuckoo/reactive/cfaddnx/" + key).then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().get("/lettuce/cuckoo/reactive/cfcount/" + key + "/a").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().queryParam("values", "a,b,z").when()
                .get("/lettuce/cuckoo/reactive/cfmexists/" + key).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of(true, true, false)));
        // blocking and reactive views agree on the same key
        RestAssured.given().when().get("/lettuce/cuckoo/cfexists/" + key + "/b").then()
                .statusCode(200).body(CoreMatchers.is("true"));
    }

    @Test
    public void countMinIncrByAndQuery() {
        String key = getKey("cms-sync");
        String probKey = getKey("cms-prob");

        RestAssured.given().when().post("/lettuce/countmin/init/" + key + "/100/5").then().statusCode(204);
        RestAssured.given().when().post("/lettuce/countmin/initbyprob/" + probKey + "/0.001/0.01").then().statusCode(204);
        // re-initialising an existing sketch is a server-side error
        RestAssured.given().when().post("/lettuce/countmin/init/" + key + "/100/5").then().statusCode(500);

        RestAssured.given().when().post("/lettuce/countmin/incrby/" + key + "/leia/10").then()
                .statusCode(200).body(CoreMatchers.is("10"));
        RestAssured.given().body("leia=2,luke=5,anakin=3").when().post("/lettuce/countmin/incrby/" + key).then()
                .statusCode(200)
                .body("leia", CoreMatchers.is(12))
                .body("luke", CoreMatchers.is(5))
                .body("anakin", CoreMatchers.is(3));

        RestAssured.given().when().get("/lettuce/countmin/query/" + key + "/anakin").then()
                .statusCode(200).body(CoreMatchers.is("3"));
        RestAssured.given().queryParam("items", "leia,luke").when().get("/lettuce/countmin/query/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[12,5]"));
        // an item never seen has a zero count
        RestAssured.given().when().get("/lettuce/countmin/query/" + probKey + "/leia").then()
                .statusCode(200).body(CoreMatchers.is("0"));
    }

    @Test
    public void countMinMerge() {
        String key1 = getKey("cms-merge-1");
        String key2 = getKey("cms-merge-2");
        String dest = getKey("cms-merge-dest");
        String weighted = getKey("cms-merge-weighted");

        for (String k : List.of(key1, key2, dest, weighted)) {
            RestAssured.given().when().post("/lettuce/countmin/init/" + k + "/100/5").then().statusCode(204);
        }
        RestAssured.given().when().post("/lettuce/countmin/incrby/" + key1 + "/leia/2").then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().body("leia=2,luke=5,anakin=10").when().post("/lettuce/countmin/incrby/" + key2).then()
                .statusCode(200);

        // without weights every source counts once
        RestAssured.given().when().post("/lettuce/countmin/merge/" + dest + "/" + key1 + "/" + key2).then()
                .statusCode(204);
        RestAssured.given().queryParam("items", "leia,luke,anakin").when().get("/lettuce/countmin/query/" + dest).then()
                .statusCode(200).body(CoreMatchers.is("[4,5,10]"));

        // with weights the first source is doubled
        RestAssured.given().queryParam("weights", "2,1").when()
                .post("/lettuce/countmin/merge/" + weighted + "/" + key1 + "/" + key2).then()
                .statusCode(204);
        RestAssured.given().queryParam("items", "leia,luke,anakin").when().get("/lettuce/countmin/query/" + weighted)
                .then().statusCode(200).body(CoreMatchers.is("[6,5,10]"));
    }

    @Test
    public void countMinReactive() {
        String key = getKey("cms-reactive");

        RestAssured.given().when().post("/lettuce/countmin/init/" + key + "/100/5").then().statusCode(204);
        RestAssured.given().when().post("/lettuce/countmin/reactive/incrby/" + key + "/x/4").then()
                .statusCode(200).body(CoreMatchers.is("4"));
        RestAssured.given().when().post("/lettuce/countmin/reactive/incrby/" + key + "/x/1").then()
                .statusCode(200).body(CoreMatchers.is("5"));
        RestAssured.given().when().get("/lettuce/countmin/reactive/query/" + key + "/x").then()
                .statusCode(200).body(CoreMatchers.is("5"));
    }

    @Test
    public void withTransactionCountMin() {
        String key = getKey("tx-cms");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/countmin/" + key)
                .then().statusCode(200).extract().asString();
        // 3x init -> null (discarded), incrby(a,3) -> 3, incrby(other: a=2,b=4) -> [2, 4] as a raw list like Vert.x,
        // merge(2*key + 1*other) -> null (discarded), query(merged: a,b) -> [3*2+2, 4]
        assertThat(body).isEqualTo("false,7,true,3,[2, 4],true,[8, 4]");
        RestAssured.given().when().get("/lettuce/countmin/query/" + key + "-merged/a").then()
                .statusCode(200).body(CoreMatchers.is("8"));
    }

    @Test
    public void pubSubChannels() {
        String first = getKey("pubsub-first");
        String second = getKey("pubsub-second");
        String id = RestAssured.given().queryParam("channels", first + "," + second).when()
                .post("/lettuce/pubsub/subscribe").then().statusCode(200).extract().asString();
        // The blocking subscribe returns once Redis confirmed, so both channels are active right away.
        assertThat(pubSubChannelNames()).contains(first, second);

        publish(first, "luke");
        publish(second, "leia");
        awaitMessages(id, 2);
        assertThat(messages(id)).isEqualTo(List.of(first + ":luke", second + ":leia"));
        assertThat(state(id).getBoolean("onDuplicatedContext")).as("onDuplicatedContext").isTrue();
        assertThat(state(id).getBoolean("ended")).as("ended").isFalse();

        // Unsubscribing one channel keeps the subscription, and its connection, alive for the other.
        RestAssured.given().queryParam("names", first).when().delete("/lettuce/pubsub/subscription/" + id).then()
                .statusCode(204);
        List<String> channels = pubSubChannelNames();
        assertThat(channels).doesNotContain(first);
        assertThat(channels).contains(second);
        publish(first, "ignored");
        publish(second, "han");
        awaitMessages(id, 3);
        assertThat(messages(id).get(2)).isEqualTo(second + ":han");
        assertThat(state(id).getBoolean("ended")).as("ended").isFalse();

        RestAssured.given().when().delete("/lettuce/pubsub/subscription/" + id).then().statusCode(204);
        await("onEnd after the last unsubscribe").atMost(TIMEOUT).until(() -> state(id).getBoolean("ended"));
        assertThat(pubSubChannelNames()).doesNotContain(second);
    }

    @Test
    public void pubSubPatterns() {
        String prefix = getKey("pubsub-pattern-");
        String id = RestAssured.given().queryParam("patterns", prefix + "*").when()
                .post("/lettuce/pubsub/psubscribe").then().statusCode(200).extract().asString();
        assertThat(pubSubNumPat()).isGreaterThanOrEqualTo(1);

        publish(getKey("pubsub-unrelated"), "ignored");
        publish(prefix + "a", "luke");
        awaitMessages(id, 1);
        // The callback receives the channel the message was published to, not the pattern.
        assertThat(messages(id)).isEqualTo(List.of(prefix + "a:luke"));

        RestAssured.given().when().delete("/lettuce/pubsub/subscription/" + id).then().statusCode(204);
        await("onEnd after unsubscribing the pattern").atMost(TIMEOUT).until(() -> state(id).getBoolean("ended"));
    }

    @Test
    public void pubSubReactiveStream() {
        String channel = getKey("pubsub-reactive");
        String id = RestAssured.given().queryParam("channels", channel).when()
                .post("/lettuce/pubsub/reactive/subscribe").then().statusCode(200).extract().asString();
        // The Multi subscribes asynchronously: wait for the server to see the channel before publishing.
        await("reactive subscription to be established").atMost(TIMEOUT).until(() -> pubSubChannelNames().contains(channel));

        RestAssured.given().body("luke").when().post("/lettuce/pubsub/reactive/publish/" + channel).then()
                .statusCode(204);
        awaitMessages(id, 1);
        assertThat(messages(id)).isEqualTo(List.of(channel + ":luke"));
        assertThat(state(id).getBoolean("onDuplicatedContext")).as("onDuplicatedContext").isTrue();

        // Cancelling the stream unsubscribes and closes the connection.
        RestAssured.given().when().delete("/lettuce/pubsub/subscription/" + id).then().statusCode(204);
        await("channel to be released after cancellation").atMost(TIMEOUT).until(() -> !pubSubChannelNames().contains(channel));
    }

    private static void publish(String channel, String message) {
        RestAssured.given().body(message).when().post("/lettuce/pubsub/publish/" + channel).then().statusCode(204);
    }

    private static JsonPath state(String id) {
        return RestAssured.given().when().get("/lettuce/pubsub/subscription/" + id).then().statusCode(200)
                .extract().jsonPath();
    }

    private static List<String> messages(String id) {
        return state(id).getList("messages", String.class);
    }

    private static List<String> pubSubChannelNames() {
        return Arrays.asList(RestAssured.given().when().get("/lettuce/pubsub/channels").then().statusCode(200)
                .extract().as(String[].class));
    }

    private static int pubSubNumPat() {
        return Integer.parseInt(
                RestAssured.given().when().get("/lettuce/pubsub/numpat").then().statusCode(200).extract().asString());
    }

    private static void awaitMessages(String id, int count) {
        await(count + " message(s) on subscription " + id).atMost(TIMEOUT).until(() -> messages(id).size() >= count);
    }

    @Test
    public void topKAddAndList() {
        String key = getKey("topk-sync");
        String customKey = getKey("topk-custom");

        // adding to a key that was not reserved is a server-side error
        RestAssured.given().when().post("/lettuce/topk/add/" + key + "/luke").then().statusCode(500);

        RestAssured.given().when().post("/lettuce/topk/reserve/" + key + "/2").then().statusCode(204);
        RestAssured.given().when().post("/lettuce/topk/reserve/" + customKey + "/100/2/4/0.5").then().statusCode(204);
        // re-reserving an existing key is a server-side error
        RestAssured.given().when().post("/lettuce/topk/reserve/" + key + "/2").then().statusCode(500);

        RestAssured.given().when().post("/lettuce/topk/add/" + key + "/luke").then()
                .statusCode(200).body(CoreMatchers.is("null"));
        RestAssured.given().when().post("/lettuce/topk/add/" + key + "/luke").then()
                .statusCode(200).body(CoreMatchers.is("null"));
        RestAssured.given().when().post("/lettuce/topk/add/" + key + "/leia").then()
                .statusCode(200).body(CoreMatchers.is("null"));
        // the list is full (k=2): anakin evicts leia
        RestAssured.given().when().post("/lettuce/topk/add/" + key + "/anakin").then()
                .statusCode(200).body(CoreMatchers.is("leia"));
        RestAssured.given().body("luke,luke,leia,leia,leia,luke").when().post("/lettuce/topk/add/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[null,null,\"anakin\",null,null,null]"));

        // TOPK.LIST replies most frequent first
        RestAssured.given().when().get("/lettuce/topk/list/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[\"luke\",\"leia\"]"));
        RestAssured.given().when().get("/lettuce/topk/list/" + key + "/withcount").then()
                .statusCode(200).body(CoreMatchers.is("{\"luke\":5,\"leia\":4}"));

        RestAssured.given().when().post("/lettuce/topk/incrby/" + key + "/anakin/6").then()
                .statusCode(200).body(CoreMatchers.is("leia"));
        RestAssured.given().when().get("/lettuce/topk/list/" + key + "/withcount").then()
                .statusCode(200).body(CoreMatchers.is("{\"anakin\":7,\"luke\":5}"));
        // leia (20) evicts luke (5), then luke (25) evicts anakin (7)
        RestAssured.given().body("leia=20,luke=20").when().post("/lettuce/topk/incrby/" + key).then()
                .statusCode(200).body(CoreMatchers.is("{\"leia\":\"luke\",\"luke\":\"anakin\"}"));

        RestAssured.given().when().get("/lettuce/topk/query/" + key + "/anakin").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().when().get("/lettuce/topk/query/" + key + "/luke").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().queryParam("items", "luke,leia,anakin").when().get("/lettuce/topk/query/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[true,true,false]"));
    }

    @Test
    public void topKReactive() {
        String key = getKey("topk-reactive");

        RestAssured.given().when().post("/lettuce/topk/reserve/" + key + "/1").then().statusCode(204);
        RestAssured.given().when().post("/lettuce/topk/reactive/add/" + key + "/x").then()
                .statusCode(200).body(CoreMatchers.is("null"));
        RestAssured.given().when().post("/lettuce/topk/reactive/add/" + key + "/x").then()
                .statusCode(200).body(CoreMatchers.is("null"));
        RestAssured.given().when().get("/lettuce/topk/reactive/list/" + key + "/withcount").then()
                .statusCode(200).body(CoreMatchers.is("{\"x\":2}"));
        RestAssured.given().when().get("/lettuce/topk/reactive/query/" + key + "/x").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().get("/lettuce/topk/reactive/query/" + key + "/y").then()
                .statusCode(200).body(CoreMatchers.is("false"));
    }

    @Test
    public void withTransactionTopK() {
        String key = getKey("tx-topk");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/topk/" + key)
                .then().statusCode(200).extract().asString();
        // reserve(3) -> null, add(12 items) -> "c" evicted by the third "d", incrby(c,10) -> "c" re-enters and evicts "b",
        // incrby(d=2,e=20) -> "d" (5) stays, "e" evicts the least frequent "a" (4), query(a) -> false,
        // query(a,b,e) -> [false,false,true], list -> [e, c, d], listWithCount -> {e=20, c=12, d=5}
        assertThat(body).isEqualTo("false,8,true,[null, null, null, null, null, null, null, null, null, null, c, null],b,"
                + "{d=null, e=a},false,[false, false, true],[e, c, d],{e=20, c=12, d=5}");
        RestAssured.given().when().get("/lettuce/topk/list/" + key).then()
                .statusCode(200).body(CoreMatchers.is("[\"e\",\"c\",\"d\"]"));
    }

    @Test
    public void autoSuggestAddGetDel() {
        String key = getKey("sug-sync");

        RestAssured.given().body("hello world").when().post("/lettuce/autosuggest/add/" + key + "/1").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        // INCR adds to the score of an existing entry instead of creating a new one
        RestAssured.given().queryParam("incr", true).body("hello world").when()
                .post("/lettuce/autosuggest/add/" + key + "/3").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().body("bonjour").when().post("/lettuce/autosuggest/add/" + key + "/3").then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().body("bonjourno").when().post("/lettuce/autosuggest/add/" + key + "/1").then()
                .statusCode(200).body(CoreMatchers.is("3"));

        RestAssured.given().when().get("/lettuce/autosuggest/len/" + key).then()
                .statusCode(200).body(CoreMatchers.is("3"));
        RestAssured.given().when().delete("/lettuce/autosuggest/" + key + "/bonjourno").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().delete("/lettuce/autosuggest/" + key + "/missing").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().when().get("/lettuce/autosuggest/len/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));

        RestAssured.given().body("hell").when().post("/lettuce/autosuggest/add/" + key + "/3").then()
                .statusCode(200).body(CoreMatchers.is("3"));

        RestAssured.given().when().get("/lettuce/autosuggest/get/" + key + "/hell").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("$", CoreMatchers.hasItems("hell", "hello world"));
        // MAX 1 WITHSCORES: exactly one entry, with its score attached
        RestAssured.given().queryParam("max", 1).queryParam("withScores", true).when()
                .get("/lettuce/autosuggest/get/" + key + "/hel").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.startsWith("hell:"));

        RestAssured.given().body("hill").when().post("/lettuce/autosuggest/add/" + key + "/3").then()
                .statusCode(200).body(CoreMatchers.is("4"));
        RestAssured.given().queryParam("fuzzy", true).when().get("/lettuce/autosuggest/get/" + key + "/hell").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("$", CoreMatchers.hasItems("hell", "hello world", "hill"));
    }

    @Test
    public void autoSuggestReactive() {
        String key = getKey("sug-reactive");

        RestAssured.given().body("alpha").when().post("/lettuce/autosuggest/reactive/add/" + key + "/1").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().body("alphabet").when().post("/lettuce/autosuggest/reactive/add/" + key + "/2").then()
                .statusCode(200).body(CoreMatchers.is("2"));

        RestAssured.given().when().get("/lettuce/autosuggest/reactive/get/" + key + "/alp").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("$", CoreMatchers.hasItems("alpha", "alphabet"));
        RestAssured.given().queryParam("withScores", true).when()
                .get("/lettuce/autosuggest/reactive/get/" + key + "/alp").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("$", CoreMatchers.everyItem(CoreMatchers.containsString(":")));
    }

    @Test
    public void withTransactionCuckoo() {
        String key = getKey("tx-cf");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/cuckoo/" + key)
                .then().statusCode(200).extract().asString();
        // cfinsertnx(a,b,c,d,a) -> 4 true + 1 false, cfadd(x) -> null, cfexists(a) -> true,
        // cfmexists(a,b,z) -> true,true,false, cfinsert(v,w,b) -> null, cfadd(a) -> null,
        // cfcount(a) -> 2, cfdel(a) -> true, cfcount(a) -> 1
        assertThat(body).isEqualTo("false;9;[true, true, true, true, false];true;true;[true, true, false];true;2;true;1");
        RestAssured.given().when().get("/lettuce/cuckoo/cfcount/" + key + "/b").then()
                .statusCode(200).body(CoreMatchers.is("2"));
    }

    @Test
    public void withTransactionCuckooReactive() {
        String key = getKey("tx-cf-reactive");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/reactive/cuckoo/" + key)
                .then().statusCode(200).extract().asString();
        // cfinsertnx(a,b,c) -> 3 true, cfadd(a) -> null, cfcount(a) -> 2, cfexists(z) -> false
        assertThat(body).isEqualTo("false;4;[true, true, true];true;2;false");
    }

    @Test
    public void withTransactionAutoSuggest() {
        String key = getKey("tx-sug");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/autosuggest/" + key)
                .then().statusCode(200).extract().asString();
        // 4x add -> 1..4, del(boo) -> true, len -> 3, sugget(abcd) -> [abcd, abcde],
        // sugget(ab, MAX 1 WITHSCORES) -> the single best match with its score
        assertThat(body).isEqualTo("false,8,1,4,true,3,[abcd, abcde],[abcde:1.0]");
        RestAssured.given().when().get("/lettuce/autosuggest/len/" + key).then()
                .statusCode(200).body(CoreMatchers.is("3"));
    }

    private static final String MOVIE_SCHEMA = "title:TEXT:sortable,release_year:NUMERIC:sortable,"
            + "rating:NUMERIC:sortable,genre:TAG:sortable";

    private static void hset(String key, Map<String, String> fields) {
        fields.forEach((field, value) -> RestAssured.given().body(value).when()
                .post("/lettuce/hash/" + key + "/" + field).then().statusCode(200));
    }

    /** Creates the movie index over four hashes with the given key prefix, and waits until they are indexed. */
    private static void createMovieIndex(String index, String prefix) {
        // an index left over by a previous run against the same server would make FT.CREATE fail
        RestAssured.given().queryParam("dd", true).when().delete("/lettuce/search/index/" + index);
        RestAssured.given().queryParam("prefix", prefix).body(MOVIE_SCHEMA).when()
                .post("/lettuce/search/index/" + index).then().statusCode(204);
        hset(prefix + "11002", Map.of("title", "Star Wars: Episode V - The Empire Strikes Back",
                "plot", "After the Rebels are brutally overpowered by the Empire on the ice planet Hoth, ...",
                "release_year", "1972", "genre", "Action", "rating", "8.7"));
        hset(prefix + "11003", Map.of("title", "The Godfather",
                "plot", "The aging patriarch of an organized crime dynasty transfers control of his ...",
                "release_year", "1972", "genre", "Drama", "rating", "9.2"));
        hset(prefix + "11004", Map.of("title", "Heat",
                "plot", "A group of professional bank robbers start to feel the heat ...",
                "release_year", "1995", "genre", "Thriller", "rating", "8.2"));
        hset(prefix + "11005", Map.of("title", "Star Wars: Episode VI - Return of the Jedi",
                "plot", "The Rebels dispatch to Endor to destroy the second Empire's Death Star.",
                "release_year", "1983", "genre", "Action", "rating", "8.3"));
        awaitIndexed(index, "*", 4);
    }

    private static int searchCount(String index, String query) {
        return RestAssured.given().queryParam("q", query).when().get("/lettuce/search/query/" + index)
                .then().statusCode(200).extract().jsonPath().getInt("count");
    }

    /** Indexing runs in the background: polls until {@code query} matches {@code expected} documents. */
    private static void awaitIndexed(String index, String query, int expected) {
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(searchCount(index, query))
                .as("documents matching '" + query + "' in " + index).isEqualTo(expected));
    }

    @Test
    public void searchCreateQueryDrop() {
        String index = getKey("idx-movie");
        String prefix = getKey("movie") + ":";
        createMovieIndex(index, prefix);

        RestAssured.given().when().get("/lettuce/search/list").then()
                .statusCode(200).body("$", CoreMatchers.hasItem(index));

        RestAssured.given().queryParam("q", "war").when().get("/lettuce/search/query/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(2))
                .body("documents.key", CoreMatchers.hasItems(prefix + "11002", prefix + "11005"))
                // without WITHSCORES every score is reported as 1.0
                .body("documents.score", CoreMatchers.everyItem(CoreMatchers.is(1.0f)))
                .body("documents.properties.genre", CoreMatchers.everyItem(CoreMatchers.is("Action")));

        // RETURN with an alias, sorted on the sortable year: Heat (1995) comes first
        RestAssured.given().queryParam("q", "*").queryParam("return", "title,release_year=year")
                .queryParam("sortBy", "release_year").queryParam("desc", true)
                .when().get("/lettuce/search/query/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(4))
                .body("documents[0].key", CoreMatchers.is(prefix + "11004"))
                .body("documents[0].properties.year", CoreMatchers.is("1995"))
                .body("documents[0].properties.genre", CoreMatchers.nullValue());

        // LIMIT 0 0 only counts
        RestAssured.given().queryParam("q", "*").queryParam("offset", 0).queryParam("count", 0)
                .when().get("/lettuce/search/query/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(4))
                .body("documents.size()", CoreMatchers.is(0));

        // NOCONTENT returns the keys only
        RestAssured.given().queryParam("q", "@genre:{Thriller}").queryParam("noContent", true)
                .when().get("/lettuce/search/query/" + index).then()
                .statusCode(200)
                .body("documents.key", CoreMatchers.equalTo(List.of(prefix + "11004")))
                .body("documents[0].properties.size()", CoreMatchers.is(0));

        // PARAMS (dialect 2) and WITHSCORES
        RestAssured.given().queryParam("q", "@genre:{$GENRE}").queryParam("param", "GENRE=Action")
                .when().get("/lettuce/search/query/" + index).then()
                .statusCode(200).body("count", CoreMatchers.is(2));
        RestAssured.given().queryParam("q", "war").queryParam("withScores", true)
                .when().get("/lettuce/search/query/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(2))
                .body("documents.score", CoreMatchers.everyItem(Matchers.greaterThan(0.0f)));

        // DROPINDEX DD removes the index and its documents
        RestAssured.given().queryParam("dd", true).when().delete("/lettuce/search/index/" + index).then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/search/list").then()
                .statusCode(200).body("$", CoreMatchers.not(CoreMatchers.hasItem(index)));
        await("the documents of " + index + " to be deleted with it").atMost(TIMEOUT)
                .untilAsserted(() -> RestAssured.given().when().get("/lettuce/key/exists/" + prefix + "11002")
                        .then().statusCode(200).body(CoreMatchers.is("false")));
    }

    @Test
    public void searchAggregateAndCursor() {
        String index = getKey("idx-aggregate");
        String prefix = getKey("aggregate") + ":";
        createMovieIndex(index, prefix);

        // GROUPBY genre REDUCE COUNT, most frequent first: the TAG values come back normalised
        RestAssured.given().queryParam("q", "*").queryParam("groupBy", "@genre").queryParam("reduce", "COUNT:count")
                .queryParam("sortBy", "@count").queryParam("desc", true)
                .when().get("/lettuce/search/aggregate/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(3))
                .body("cursor", CoreMatchers.is(-1))
                .body("documents[0].properties.genre", CoreMatchers.is("action"))
                .body("documents[0].properties.count", CoreMatchers.is("2"))
                .body("documents.properties.genre", CoreMatchers.hasItems("drama", "thriller"));

        // LOAD with an alias and APPLY, sorted on the computed property
        List<String> doubled = RestAssured.given().queryParam("q", "@genre:{Action}").queryParam("load", "rating=score")
                .queryParam("apply", "doubled=@score * 2").queryParam("sortBy", "@doubled")
                .when().get("/lettuce/search/aggregate/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(2))
                .extract().jsonPath().getList("documents.properties.doubled", String.class);
        assertThat(Double.parseDouble(doubled.get(0))).isCloseTo(16.6, within(0.01));
        assertThat(Double.parseDouble(doubled.get(1))).isCloseTo(17.4, within(0.01));

        // WITHCURSOR COUNT 1: one page at a time
        String page = RestAssured.given().queryParam("q", "*").queryParam("load", "*").queryParam("cursor", 1)
                .when().get("/lettuce/search/aggregate/" + index).then()
                .statusCode(200).body("count", CoreMatchers.is(1)).extract().asString();
        long cursor = new JsonObject(page).getLong("cursor");
        assertThat(cursor).as(page).isPositive();

        String next = RestAssured.given().when().get("/lettuce/search/cursor/" + index + "/" + cursor).then()
                .statusCode(200).body("count", CoreMatchers.is(1)).extract().asString();
        assertThat(new JsonObject(next).getLong("cursor")).isEqualTo(cursor);

        RestAssured.given().when().delete("/lettuce/search/cursor/" + index + "/" + cursor).then().statusCode(204);
        // the deleted cursor is gone on the server
        RestAssured.given().when().get("/lettuce/search/cursor/" + index + "/" + cursor).then().statusCode(500);
    }

    @Test
    public void searchAliases() {
        String index = getKey("idx-alias");
        String alias = getKey("alias-movie");
        createMovieIndex(index, getKey("alias") + ":");

        RestAssured.given().when().post("/lettuce/search/alias/" + alias + "/" + index).then().statusCode(204);
        assertThat(searchCount(alias, "war")).isEqualTo(2);
        // adding an existing alias fails, updating it does not
        RestAssured.given().when().post("/lettuce/search/alias/" + alias + "/" + index).then().statusCode(500);
        RestAssured.given().queryParam("update", true).when().post("/lettuce/search/alias/" + alias + "/" + index)
                .then().statusCode(204);

        RestAssured.given().when().delete("/lettuce/search/alias/" + alias).then().statusCode(204);
        RestAssured.given().queryParam("q", "war").when().get("/lettuce/search/query/" + alias).then().statusCode(500);
    }

    @Test
    public void searchAlterSchema() {
        String index = getKey("idx-alter");
        createMovieIndex(index, getKey("alter") + ":");
        assertThat(searchCount(index, "brutally")).isEqualTo(0);

        // the plot was stored in the hashes all along, but is only indexed once the schema has the field
        RestAssured.given().body("plot:TEXT").when().post("/lettuce/search/alter/" + index).then().statusCode(204);
        awaitIndexed(index, "brutally", 1);
    }

    @Test
    public void searchSynonymsDictionariesSpellCheck() {
        String index = getKey("idx-spell");
        String dict = getKey("dict");
        createMovieIndex(index, getKey("spell") + ":");

        // synonyms: the existing documents are re-indexed, so "battle" now matches the two "Star Wars" titles. A group
        // expands the exact indexed token, "wars", not the stem "war" a query would be reduced to
        RestAssured.given().when().get("/lettuce/search/synonyms/" + index).then()
                .statusCode(200).body("size()", CoreMatchers.is(0));
        RestAssured.given().body("wars,battle").when().post("/lettuce/search/synonyms/" + index + "/conflict").then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/search/synonyms/" + index).then()
                .statusCode(200).body("conflict", CoreMatchers.equalTo(List.of("battle", "wars")));
        awaitIndexed(index, "battle", 2);

        // dictionaries are global: clear the words of a previous run first
        RestAssured.given().queryParam("words", "hello,bonjour").when().delete("/lettuce/search/dict/" + dict).then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/search/dict/" + dict).then()
                .statusCode(200).body("size()", CoreMatchers.is(0));
        RestAssured.given().body("hello,bonjour").when().post("/lettuce/search/dict/" + dict).then().statusCode(204);
        RestAssured.given().when().get("/lettuce/search/dict/" + dict).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of("bonjour", "hello")));
        RestAssured.given().queryParam("words", "hello").when().delete("/lettuce/search/dict/" + dict).then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/search/dict/" + dict).then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of("bonjour")));

        // spell check against the terms of the index, then with the dictionary included
        RestAssured.given().queryParam("q", "godfathr").when().get("/lettuce/search/spellcheck/" + index).then()
                .statusCode(200)
                .body("correct", CoreMatchers.is(false))
                .body("suggestions.godfathr", CoreMatchers.equalTo(List.of("godfather")));
        RestAssured.given().queryParam("q", "bonjour").when().get("/lettuce/search/spellcheck/" + index).then()
                .statusCode(200)
                .body("correct", CoreMatchers.is(false))
                .body("suggestions.bonjour.size()", CoreMatchers.is(0));
        RestAssured.given().queryParam("q", "bonjour").queryParam("include", dict)
                .when().get("/lettuce/search/spellcheck/" + index).then()
                .statusCode(200).body("correct", CoreMatchers.is(true));
    }

    @Test
    public void searchTagVals() {
        String index = getKey("idx-tagvals");
        createMovieIndex(index, getKey("tagvals") + ":");

        RestAssured.given().when().get("/lettuce/search/tagvals/" + index + "/genre").then()
                .statusCode(200).body("$", CoreMatchers.equalTo(List.of("action", "drama", "thriller")));
        // TAGVALS is only valid on a TAG field
        RestAssured.given().when().get("/lettuce/search/tagvals/" + index + "/title").then().statusCode(500);
    }

    @Test
    public void searchJsonIndex() {
        String index = getKey("idx-json");
        String prefix = getKey("item") + ":";
        RestAssured.given().queryParam("dd", true).when().delete("/lettuce/search/index/" + index);
        RestAssured.given().queryParam("prefix", prefix).queryParam("json", true)
                .body("$.name=name:TEXT,$.price=price:NUMERIC")
                .when().post("/lettuce/search/index/" + index).then().statusCode(204);
        String headphones = "{\"name\":\"Noise-cancelling Bluetooth headphones\",\"price\":99.98}";
        String earbuds = "{\"name\":\"Wireless earbuds\",\"price\":64.99}";
        jsonSet(prefix + "1", headphones);
        jsonSet(prefix + "2", earbuds);
        awaitIndexed(index, "*", 2);

        // a JSON index returns the whole document under "$"
        String body = RestAssured.given().queryParam("q", "@name:(earbuds)").when()
                .get("/lettuce/search/query/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(1))
                .body("documents[0].key", CoreMatchers.is(prefix + "2"))
                .extract().asString();
        String document = new JsonObject(body).getJsonArray("documents").getJsonObject(0)
                .getJsonObject("properties").getString("$");
        assertThat(new JsonObject(document)).isEqualTo(new JsonObject(earbuds));

        RestAssured.given().queryParam("q", "@price:[0 70]").queryParam("return", "name")
                .when().get("/lettuce/search/query/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(1))
                .body("documents[0].properties.name", CoreMatchers.is("Wireless earbuds"));
    }

    @Test
    public void searchReactive() {
        String index = getKey("idx-reactive");
        createMovieIndex(index, getKey("reactive") + ":");

        RestAssured.given().when().get("/lettuce/search/reactive/list").then()
                .statusCode(200).body("$", CoreMatchers.hasItem(index));
        RestAssured.given().queryParam("q", "%gdfather%").when().get("/lettuce/search/reactive/query/" + index).then()
                .statusCode(200)
                .body("count", CoreMatchers.is(1))
                .body("documents[0].properties.title", CoreMatchers.is("The Godfather"));
    }

    @Test
    public void withTransactionSearch() {
        String index = getKey("tx-search");
        String prefix = getKey("tx-movie") + ":";
        createMovieIndex(index, prefix);

        String body = RestAssured.given().when().post("/lettuce/with-transaction/search/" + index)
                .then().statusCode(200).extract().asString();
        // ft_list contains the index, tagvals -> the normalised genres, aliasadd -> null, syndump -> the group added
        // just before, dictdump after the del -> [bonjour], dropindex -> null
        assertThat(body).isEqualTo("false,11,true,[action, drama, thriller],true,[greetings],[hello, world],[bonjour],true");
        RestAssured.given().when().get("/lettuce/search/list").then()
                .statusCode(200).body("$", CoreMatchers.not(CoreMatchers.hasItem(index)));
        await("the documents of " + index + " to be deleted with it").atMost(TIMEOUT)
                .untilAsserted(() -> RestAssured.given().when().get("/lettuce/key/exists/" + prefix + "11002")
                        .then().statusCode(200).body(CoreMatchers.is("false")));
    }

    @Test
    public void streamAddLenRangeDel() {
        String key = getKey("stream-basic");
        RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);

        RestAssured.given().queryParam("id", "1-0").body("b=2,a=1").when().post("/lettuce/stream/add/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1-0"));
        RestAssured.given().queryParam("id", "2-0").body("a=3").when().post("/lettuce/stream/add/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2-0"));
        // auto-generated id: <millis>-<sequence>
        String generated = RestAssured.given().body("a=4").when().post("/lettuce/stream/add/" + key).then()
                .statusCode(200).extract().asString();
        assertThat(generated).matches("\\d+-\\d+");

        RestAssured.given().when().get("/lettuce/stream/len/" + key).then()
                .statusCode(200).body(CoreMatchers.is("3"));

        RestAssured.given().when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("[0]", CoreMatchers.is(key + ":1-0:a=1,b=2"))
                .body("[1]", CoreMatchers.is(key + ":2-0:a=3"))
                .body("[2]", CoreMatchers.is(key + ":" + generated + ":a=4"));
        RestAssured.given().queryParam("from", "2-0").when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is(key + ":2-0:a=3"));
        RestAssured.given().queryParam("count", 1).when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":1-0:a=1,b=2"));
        // XREVRANGE takes the bounds from the highest to the lowest
        RestAssured.given().queryParam("rev", true).queryParam("from", "2-0").queryParam("to", "1-0").when()
                .get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is(key + ":2-0:a=3"))
                .body("[1]", CoreMatchers.is(key + ":1-0:a=1,b=2"));
        RestAssured.given().queryParam("rev", true).queryParam("from", "+").queryParam("to", "-").queryParam("count", 1)
                .when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":" + generated + ":a=4"));

        // XDEL counts only the ids that existed
        RestAssured.given().queryParam("id", "1-0").queryParam("id", "9-0").when().delete("/lettuce/stream/" + key)
                .then().statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/stream/len/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));

        // MAXLEN trims the stream down to the newest entries
        RestAssured.given().queryParam("maxlen", 1).body("a=5").when().post("/lettuce/stream/add/" + key).then()
                .statusCode(200);
        RestAssured.given().when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.endsWith(":a=5"));

        // NOMKSTREAM does not create a missing stream: no id is returned
        String missing = getKey("stream-basic-missing");
        RestAssured.given().when().delete("/lettuce/key/" + missing).then().statusCode(200);
        RestAssured.given().queryParam("nomkstream", true).body("a=1").when().post("/lettuce/stream/add/" + missing)
                .then().statusCode(204);
        RestAssured.given().when().get("/lettuce/key/exists/" + missing).then()
                .statusCode(200).body(CoreMatchers.is("false"));
    }

    @Test
    public void streamTrim() {
        String key = getKey("stream-trim");
        RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);
        for (int i = 1; i <= 5; i++) {
            RestAssured.given().queryParam("id", i + "-0").body("a=" + i).when().post("/lettuce/stream/add/" + key)
                    .then().statusCode(200);
        }
        RestAssured.given().queryParam("maxlen", 3).when().post("/lettuce/stream/trim/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("[0]", CoreMatchers.is(key + ":3-0:a=3"));
        // the plain threshold is a MINID: entries with a lower id are removed
        RestAssured.given().queryParam("minid", "5-0").when().post("/lettuce/stream/trim/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":5-0:a=5"));
    }

    @Test
    public void streamRead() {
        String key1 = getKey("stream-read-1");
        String key2 = getKey("stream-read-2");
        String empty = getKey("stream-read-empty");
        for (String key : List.of(key1, key2, empty)) {
            RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);
        }
        RestAssured.given().queryParam("id", "1-0").body("a=1").when().post("/lettuce/stream/add/" + key1).then()
                .statusCode(200);
        RestAssured.given().queryParam("id", "2-0").body("a=2").when().post("/lettuce/stream/add/" + key1).then()
                .statusCode(200);
        RestAssured.given().queryParam("id", "1-0").body("b=1").when().post("/lettuce/stream/add/" + key2).then()
                .statusCode(200);

        RestAssured.given().when().get("/lettuce/stream/read/" + key1).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is(key1 + ":1-0:a=1"))
                .body("[1]", CoreMatchers.is(key1 + ":2-0:a=2"));
        // only the entries after the given id
        RestAssured.given().queryParam("id", "1-0").when().get("/lettuce/stream/read/" + key1).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key1 + ":2-0:a=2"));
        RestAssured.given().queryParam("count", 1).when().get("/lettuce/stream/read/" + key1).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key1 + ":1-0:a=1"));
        // nothing after the last id
        RestAssured.given().queryParam("id", "2-0").when().get("/lettuce/stream/read/" + key1).then()
                .statusCode(200).body("size()", CoreMatchers.is(0));

        // several streams at once, COUNT applying per stream
        RestAssured.given().queryParam("stream", key1 + ":0-0").queryParam("stream", key2 + ":0-0").when()
                .get("/lettuce/stream/read").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("$", CoreMatchers.hasItems(key1 + ":1-0:a=1", key1 + ":2-0:a=2", key2 + ":1-0:b=1"));
        RestAssured.given().queryParam("stream", key1 + ":0-0").queryParam("stream", key2 + ":0-0")
                .queryParam("count", 1).when().get("/lettuce/stream/read").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("$", CoreMatchers.hasItems(key1 + ":1-0:a=1", key2 + ":1-0:b=1"));

        // a blocking read on a stream with no new entries times out with an empty result
        long start = System.nanoTime();
        RestAssured.given().queryParam("id", "$").queryParam("block", 200).when()
                .get("/lettuce/stream/read/" + empty).then()
                .statusCode(200).body("size()", CoreMatchers.is(0));
        assertThat(System.nanoTime() - start).isGreaterThanOrEqualTo(TimeUnit.MILLISECONDS.toNanos(150));
    }

    @Test
    public void streamReadBlockingIsServedWhileTheSharedConnectionStaysFree() {
        String key = getKey("stream-read-blocking");
        RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);
        // the XADD goes through while the XREAD blocks on a pooled connection, which then completes with the message
        RestAssured.given().body("a=1").when().post("/lettuce/stream/read/blocking/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.startsWith(key + ":"))
                .body("[0]", CoreMatchers.endsWith(":a=1"));
    }

    @Test
    public void streamConsumerGroups() {
        String key = getKey("stream-groups");
        RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);

        // MKSTREAM creates the stream along with the group; the second group then needs no MKSTREAM
        RestAssured.given().queryParam("mkstream", true).when().post("/lettuce/stream/group/" + key + "/g1").then()
                .statusCode(204);
        RestAssured.given().queryParam("from", "0").when().post("/lettuce/stream/group/" + key + "/g2").then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/key/type/" + key).then()
                .statusCode(200).body(CoreMatchers.is("STREAM"));
        for (int i = 1; i <= 3; i++) {
            RestAssured.given().queryParam("id", i + "-0").body("a=" + i).when().post("/lettuce/stream/add/" + key)
                    .then().statusCode(200);
        }

        RestAssured.given().queryParam("count", 1).when().get("/lettuce/stream/readgroup/" + key + "/g1/c1").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":1-0:a=1"));
        RestAssured.given().when().get("/lettuce/stream/readgroup/" + key + "/g1/c2").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is(key + ":2-0:a=2"))
                .body("[1]", CoreMatchers.is(key + ":3-0:a=3"));
        // nothing new is left for the group
        RestAssured.given().when().get("/lettuce/stream/readgroup/" + key + "/g1/c2").then()
                .statusCode(200).body("size()", CoreMatchers.is(0));

        RestAssured.given().when().get("/lettuce/stream/pending/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("3,1-0,3-0,{c1=1, c2=2}"));
        RestAssured.given().when().get("/lettuce/stream/pending/" + key + "/g1/range").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("[0]", CoreMatchers.is("1-0:c1:1"))
                .body("[1]", CoreMatchers.is("2-0:c2:1"))
                .body("[2]", CoreMatchers.is("3-0:c2:1"));
        RestAssured.given().queryParam("consumer", "c2").queryParam("count", 1).when()
                .get("/lettuce/stream/pending/" + key + "/g1/range").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is("2-0:c2:1"));
        // nothing has been idle for an hour
        RestAssured.given().queryParam("idle", 3_600_000).when().get("/lettuce/stream/pending/" + key + "/g1/range")
                .then().statusCode(200).body("size()", CoreMatchers.is(0));

        // reading the history (an explicit id instead of ">") returns the consumer's own pending entries
        RestAssured.given().queryParam("id", "0-0").when().get("/lettuce/stream/readgroup/" + key + "/g1/c2").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is(key + ":2-0:a=2"));

        RestAssured.given().body("2-0,3-0").when().post("/lettuce/stream/ack/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().body("2-0,3-0").when().post("/lettuce/stream/ack/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("0"));
        RestAssured.given().when().get("/lettuce/stream/pending/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("1,1-0,1-0,{c1=1}"));
        RestAssured.given().queryParam("id", "0-0").when().get("/lettuce/stream/readgroup/" + key + "/g1/c2").then()
                .statusCode(200).body("size()", CoreMatchers.is(0));

        // NOACK: delivered without being added to the pending list
        RestAssured.given().queryParam("noack", true).when().get("/lettuce/stream/readgroup/" + key + "/g2/c1").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("[0]", CoreMatchers.is(key + ":1-0:a=1"));
        RestAssured.given().when().get("/lettuce/stream/pending/" + key + "/g2").then()
                .statusCode(200).body(CoreMatchers.is("0,null,null,{}"));

        // consumers: created once, deleting one returns its number of pending entries
        RestAssured.given().when().post("/lettuce/stream/group/" + key + "/g1/consumer/c3").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().post("/lettuce/stream/group/" + key + "/g1/consumer/c3").then()
                .statusCode(200).body(CoreMatchers.is("false"));
        RestAssured.given().when().delete("/lettuce/stream/group/" + key + "/g1/consumer/c1").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/stream/pending/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("0,null,null,{}"));

        // SETID rewinds the group: everything is delivered again
        RestAssured.given().queryParam("from", "0").when().post("/lettuce/stream/group/" + key + "/g1/setid").then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/stream/readgroup/" + key + "/g1/c3").then()
                .statusCode(200).body("size()", CoreMatchers.is(3));

        RestAssured.given().when().delete("/lettuce/stream/group/" + key + "/g2").then()
                .statusCode(200).body(CoreMatchers.is("true"));
        RestAssured.given().when().delete("/lettuce/stream/group/" + key + "/g2").then()
                .statusCode(200).body(CoreMatchers.is("false"));
    }

    @Test
    public void streamReadGroupMultipleStreams() {
        String key1 = getKey("stream-groups-multi-1");
        String key2 = getKey("stream-groups-multi-2");
        for (String key : List.of(key1, key2)) {
            RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);
            RestAssured.given().queryParam("mkstream", true).queryParam("from", "0").when()
                    .post("/lettuce/stream/group/" + key + "/g").then().statusCode(204);
            RestAssured.given().queryParam("id", "1-0").body("a=1").when().post("/lettuce/stream/add/" + key).then()
                    .statusCode(200);
            RestAssured.given().queryParam("id", "2-0").body("a=2").when().post("/lettuce/stream/add/" + key).then()
                    .statusCode(200);
        }
        RestAssured.given().queryParam("stream", key1 + ":>").queryParam("stream", key2 + ":>").queryParam("count", 1)
                .when().get("/lettuce/stream/readgroup/g/c").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("$", CoreMatchers.hasItems(key1 + ":1-0:a=1", key2 + ":1-0:a=1"));
        RestAssured.given().queryParam("stream", key1 + ":>").queryParam("stream", key2 + ":>").when()
                .get("/lettuce/stream/readgroup/g/c").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("$", CoreMatchers.hasItems(key1 + ":2-0:a=2", key2 + ":2-0:a=2"));
        // a blocking read with nothing new times out with an empty result
        RestAssured.given().queryParam("stream", key1 + ":>").queryParam("stream", key2 + ":>")
                .queryParam("block", 200).when().get("/lettuce/stream/readgroup/g/c").then()
                .statusCode(200).body("size()", CoreMatchers.is(0));
    }

    @Test
    public void streamClaim() {
        String key = getKey("stream-claim");
        RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);
        RestAssured.given().queryParam("mkstream", true).queryParam("from", "0").when()
                .post("/lettuce/stream/group/" + key + "/g1").then().statusCode(204);
        for (int i = 1; i <= 3; i++) {
            RestAssured.given().queryParam("id", i + "-0").body("a=" + i).when().post("/lettuce/stream/add/" + key)
                    .then().statusCode(200);
        }
        RestAssured.given().when().get("/lettuce/stream/readgroup/" + key + "/g1/c1").then()
                .statusCode(200).body("size()", CoreMatchers.is(3));

        // XCLAIM moves the entry to the new consumer and counts another delivery; JUSTID returns no payload and
        // does not count a delivery
        RestAssured.given().queryParam("minIdle", 0).body("1-0").when().post("/lettuce/stream/claim/" + key + "/g1/c2")
                .then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":1-0:a=1"));
        RestAssured.given().queryParam("minIdle", 0).queryParam("justId", true).body("2-0").when()
                .post("/lettuce/stream/claim/" + key + "/g1/c2").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":2-0:"));
        // an id that is not pending is skipped
        RestAssured.given().queryParam("minIdle", 0).body("9-0").when().post("/lettuce/stream/claim/" + key + "/g1/c2")
                .then().statusCode(200).body("size()", CoreMatchers.is(0));
        RestAssured.given().when().get("/lettuce/stream/pending/" + key + "/g1/range").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("[0]", CoreMatchers.is("1-0:c2:2"))
                .body("[1]", CoreMatchers.is("2-0:c2:1"))
                .body("[2]", CoreMatchers.is("3-0:c1:1"));

        // XAUTOCLAIM scans the pending entries from the start id: the first element is where to continue from
        RestAssured.given().queryParam("minIdle", 0).queryParam("count", 2).when()
                .post("/lettuce/stream/autoclaim/" + key + "/g1/c3").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(3))
                .body("[0]", CoreMatchers.is("3-0"))
                .body("[1]", CoreMatchers.is(key + ":1-0:a=1"))
                .body("[2]", CoreMatchers.is(key + ":2-0:a=2"));
        RestAssured.given().queryParam("minIdle", 0).queryParam("start", "3-0").queryParam("count", 10)
                .queryParam("justId", true).when().post("/lettuce/stream/autoclaim/" + key + "/g1/c3").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is("0-0"))
                .body("[1]", CoreMatchers.is(key + ":3-0:"));
        RestAssured.given().when().get("/lettuce/stream/pending/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("3,1-0,3-0,{c3=3}"));
        // nothing has been idle for an hour: nothing to claim
        RestAssured.given().queryParam("minIdle", 3_600_000).when()
                .post("/lettuce/stream/autoclaim/" + key + "/g1/c1").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is("0-0"));
    }

    @Test
    public void streamReactive() {
        String key = getKey("stream-reactive");
        RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);

        RestAssured.given().queryParam("id", "1-0").body("a=1").when().post("/lettuce/stream/reactive/add/" + key)
                .then().statusCode(200).body(CoreMatchers.is("1-0"));
        String generated = RestAssured.given().body("a=2").when().post("/lettuce/stream/reactive/add/" + key).then()
                .statusCode(200).extract().asString();
        assertThat(generated).matches("\\d+-\\d+");
        RestAssured.given().when().get("/lettuce/stream/reactive/len/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2"));
        RestAssured.given().when().get("/lettuce/stream/reactive/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is(key + ":1-0:a=1"))
                .body("[1]", CoreMatchers.is(key + ":" + generated + ":a=2"));
        RestAssured.given().queryParam("id", "1-0").when().get("/lettuce/stream/reactive/read/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":" + generated + ":a=2"));
        // a blocking read with nothing new times out with an empty result
        RestAssured.given().queryParam("id", "$").queryParam("block", 200).when()
                .get("/lettuce/stream/reactive/read/" + key).then()
                .statusCode(200).body("size()", CoreMatchers.is(0));

        RestAssured.given().queryParam("from", "0").when().post("/lettuce/stream/group/" + key + "/g1").then()
                .statusCode(204);
        RestAssured.given().when().get("/lettuce/stream/reactive/readgroup/" + key + "/g1/c1").then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(2))
                .body("[0]", CoreMatchers.is(key + ":1-0:a=1"));
        RestAssured.given().when().get("/lettuce/stream/reactive/pending/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("2,1-0," + generated + ",{c1=2}"));
        RestAssured.given().body("1-0").when().post("/lettuce/stream/reactive/ack/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("1"));
        RestAssured.given().when().get("/lettuce/stream/reactive/pending/" + key + "/g1").then()
                .statusCode(200).body(CoreMatchers.is("1," + generated + "," + generated + ",{c1=1}"));
    }

    @Test
    public void withTransactionStream() {
        String key = getKey("tx-stream");
        RestAssured.given().when().delete("/lettuce/key/" + key).then().statusCode(200);
        String body = RestAssured.given().when().post("/lettuce/with-transaction/stream/" + key)
                .then().statusCode(200).extract().asString();
        // group create -> null, 2x add -> the ids, len -> 2, range / read (BLOCK is ignored inside MULTI) /
        // readgroup -> both entries, pending -> 2 for c1, ack(1-0) -> 1, del of a missing id -> 0, trim MAXLEN 1 -> 1
        String entries = "[" + key + ":1-0:a=1, " + key + ":2-0:a=1]";
        assertThat(body)
                .isEqualTo("false,11,true,1-0,2-0,2," + entries + "," + entries + "," + entries + ",2,1-0,2-0,{c1=2},1,0,1");
        RestAssured.given().when().get("/lettuce/stream/range/" + key).then()
                .statusCode(200)
                .body("size()", CoreMatchers.is(1))
                .body("[0]", CoreMatchers.is(key + ":2-0:a=1"));
    }

    @Test
    public void withTransactionBloom() {
        String key = getKey("tx-bloom");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/bloom/" + key)
                .then().statusCode(200).extract().asString();
        // bfmadd(a,b,c,d,a) -> 4 true + 1 false, bfadd(x) -> true, bfexists(a) -> true,
        // bfmexists(a,b,z) -> true,true,false, bfinsert(v,w,b) -> true,true,false
        assertThat(body).isEqualTo("false;5;[true, true, true, true, false];true;true;[true, true, false];[true, true, false]");
        RestAssured.given().when().get("/lettuce/bloom/bfexists/" + key + "/v").then()
                .statusCode(200).body(CoreMatchers.is("true"));
    }

    @Test
    public void withTransactionBloomReactive() {
        String key = getKey("tx-bloom-reactive");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/reactive/bloom/" + key)
                .then().statusCode(200).extract().asString();
        // bfmadd(a,b,c) -> 3 true, bfexists(a) -> true, bfexists(z) -> false
        assertThat(body).isEqualTo("false;3;[true, true, true];true;false");
    }

    @Test
    public void timeSeriesCreateAddGetRange() {
        String key = getKey("ts-sync");

        RestAssured.given().queryParam("retention", 0).body("sensor=" + key + ",room=kitchen")
                .when().post("/lettuce/timeseries/create/" + key).then().statusCode(204);
        // re-creating an existing series is a server-side error
        RestAssured.given().when().post("/lettuce/timeseries/create/" + key).then().statusCode(500);
        RestAssured.given().when().post("/lettuce/timeseries/alter/" + key + "/86400000").then().statusCode(204);

        RestAssured.given().when().post("/lettuce/timeseries/add/" + key + "/1000/26").then().statusCode(204);
        RestAssured.given().when().post("/lettuce/timeseries/add/" + key + "/2000/27.5").then().statusCode(204);
        RestAssured.given().body(key + ":3000:28," + key + ":4000:30").when().post("/lettuce/timeseries/madd").then()
                .statusCode(204);
        // the default duplicate policy (BLOCK) rejects a second sample at an existing timestamp
        RestAssured.given().when().post("/lettuce/timeseries/add/" + key + "/4000/31").then().statusCode(500);
        RestAssured.given().queryParam("onDuplicate", "LAST").when().post("/lettuce/timeseries/add/" + key + "/4000/31")
                .then().statusCode(204);

        RestAssured.given().when().get("/lettuce/timeseries/get/" + key).then()
                .statusCode(200).body(CoreMatchers.is("4000:31.0"));
        // reading a series that does not exist is a server-side error
        RestAssured.given().when().get("/lettuce/timeseries/get/" + key + "-missing").then().statusCode(500);

        RestAssured.given().when().get("/lettuce/timeseries/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1000:26.0;2000:27.5;3000:28.0;4000:31.0"));
        RestAssured.given().queryParam("from", 1500).queryParam("to", 3000).when()
                .get("/lettuce/timeseries/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2000:27.5;3000:28.0"));
        RestAssured.given().queryParam("to", 2000).when().get("/lettuce/timeseries/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1000:26.0;2000:27.5"));
        RestAssured.given().queryParam("from", 3000).when().get("/lettuce/timeseries/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("3000:28.0;4000:31.0"));
        RestAssured.given().queryParam("min", 27).queryParam("max", 28).when()
                .get("/lettuce/timeseries/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2000:27.5;3000:28.0"));
        RestAssured.given().queryParam("count", 2).when().get("/lettuce/timeseries/revrange/" + key).then()
                .statusCode(200).body(CoreMatchers.is("4000:31.0;3000:28.0"));
        // AVG over 2s buckets aligned at 1000: [1000,3000) -> 26.75, [3000,5000) -> 29.5
        RestAssured.given().queryParam("aggregation", "AVG").queryParam("bucket", 2000).queryParam("align", 1000)
                .when().get("/lettuce/timeseries/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1000:26.75;3000:29.5"));
        RestAssured.given().queryParam("aggregation", "MAX").queryParam("bucket", 10000)
                .when().get("/lettuce/timeseries/revrange/" + key).then()
                .statusCode(200).body(CoreMatchers.is("0:31.0"));

        RestAssured.given().when().delete("/lettuce/timeseries/del/" + key + "/2000/3000").then().statusCode(204);
        RestAssured.given().when().get("/lettuce/timeseries/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1000:26.0;4000:31.0"));
    }

    @Test
    public void timeSeriesAddNowIncrDecr() {
        String key = getKey("ts-incr");
        String nowKey = getKey("ts-now");

        // TS.INCRBY creates the series when it does not exist
        RestAssured.given().queryParam("timestamp", 1000).when().post("/lettuce/timeseries/incrby/" + key + "/2.5").then()
                .statusCode(200).body(CoreMatchers.is("1000:2.5"));
        RestAssured.given().queryParam("timestamp", 2000).when().post("/lettuce/timeseries/decrby/" + key + "/1").then()
                .statusCode(200).body(CoreMatchers.is("2000:1.5"));
        // an increment stamped before the latest sample is a server-side error
        RestAssured.given().queryParam("timestamp", 1000).when().post("/lettuce/timeseries/incrby/" + key + "/1").then()
                .statusCode(500);
        // without an explicit timestamp the increment is stamped by the server, well after the fixed timestamps above
        String incremented = RestAssured.given().when().post("/lettuce/timeseries/incrby/" + key + "/3").then()
                .statusCode(200).extract().asString();
        assertThat(incremented).endsWith(":4.5");
        assertThat(Long.parseLong(incremented.substring(0, incremented.indexOf(':')))).as(incremented)
                .isGreaterThan(1_600_000_000_000L);

        String now = RestAssured.given().when().post("/lettuce/timeseries/addnow/" + nowKey + "/5").then()
                .statusCode(200).extract().asString();
        assertThat(now).endsWith(":5.0");
        assertThat(Long.parseLong(now.substring(0, now.indexOf(':')))).as(now).isGreaterThan(1_600_000_000_000L);
    }

    @Test
    public void timeSeriesCompactionRules() {
        String key = getKey("ts-rule");
        String sum = getKey("ts-rule-sum");

        RestAssured.given().when().post("/lettuce/timeseries/create/" + key).then().statusCode(204);
        RestAssured.given().when().post("/lettuce/timeseries/create/" + sum).then().statusCode(204);
        RestAssured.given().when().post("/lettuce/timeseries/rule/" + key + "/" + sum + "/SUM/1000").then()
                .statusCode(204);

        RestAssured.given().body(key + ":1000:1," + key + ":1500:2," + key + ":2000:3," + key + ":2500:4," + key
                + ":3000:5").when().post("/lettuce/timeseries/madd").then().statusCode(204);

        // the bucket is written to the destination once a sample lands in the next bucket
        RestAssured.given().when().get("/lettuce/timeseries/range/" + sum).then()
                .statusCode(200).body(CoreMatchers.is("1000:3.0;2000:7.0"));

        RestAssured.given().when().delete("/lettuce/timeseries/rule/" + key + "/" + sum).then().statusCode(204);
        // deleting a rule that no longer exists is a server-side error
        RestAssured.given().when().delete("/lettuce/timeseries/rule/" + key + "/" + sum).then().statusCode(500);
        RestAssured.given().when().post("/lettuce/timeseries/add/" + key + "/4000/6").then().statusCode(204);
        RestAssured.given().when().get("/lettuce/timeseries/range/" + sum).then()
                .statusCode(200).body(CoreMatchers.is("1000:3.0;2000:7.0"));
    }

    @Test
    public void timeSeriesMultiKeyQueries() {
        String a = getKey("ts-multi-a");
        String b = getKey("ts-multi-b");
        String tag = getKey("multi");

        RestAssured.given().body("tag=" + tag + ",name=a,room=kitchen").when().post("/lettuce/timeseries/create/" + a)
                .then().statusCode(204);
        RestAssured.given().body("tag=" + tag + ",name=b,room=study").when().post("/lettuce/timeseries/create/" + b)
                .then().statusCode(204);
        RestAssured.given().body(a + ":1000:10," + a + ":2000:20," + b + ":1000:1," + b + ":2000:2," + b + ":3000:3")
                .when().post("/lettuce/timeseries/madd").then().statusCode(204);

        RestAssured.given().queryParam("filter", "tag=" + tag).when().get("/lettuce/timeseries/queryindex").then()
                .statusCode(200).body(CoreMatchers.is("[\"" + a + "\",\"" + b + "\"]"));
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("filter", "room=study").when()
                .get("/lettuce/timeseries/queryindex").then()
                .statusCode(200).body(CoreMatchers.is("[\"" + b + "\"]"));

        RestAssured.given().queryParam("filter", "tag=" + tag).when().get("/lettuce/timeseries/mget").then()
                .statusCode(200).body(CoreMatchers.is(a + "{}[2000:20.0]|" + b + "{}[3000:3.0]"));
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("withLabels", true).when()
                .get("/lettuce/timeseries/mget").then()
                .statusCode(200).body(CoreMatchers.is(a + "{name=a, room=kitchen, tag=" + tag + "}[2000:20.0]|"
                        + b + "{name=b, room=study, tag=" + tag + "}[3000:3.0]"));
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("selectedLabel", "room").when()
                .get("/lettuce/timeseries/mget").then()
                .statusCode(200).body(CoreMatchers.is(a + "{room=kitchen}[2000:20.0]|" + b + "{room=study}[3000:3.0]"));

        RestAssured.given().queryParam("filter", "tag=" + tag).when().get("/lettuce/timeseries/mrange").then()
                .statusCode(200)
                .body(CoreMatchers.is(a + "{}[1000:10.0;2000:20.0]|" + b + "{}[1000:1.0;2000:2.0;3000:3.0]"));
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("from", 2000).queryParam("reverse", true)
                .queryParam("selectedLabel", "name").when().get("/lettuce/timeseries/mrange").then()
                .statusCode(200)
                .body(CoreMatchers.is(a + "{name=a}[2000:20.0]|" + b + "{name=b}[3000:3.0;2000:2.0]"));
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("min", 2).queryParam("max", 10).when()
                .get("/lettuce/timeseries/mrange").then()
                .statusCode(200).body(CoreMatchers.is(a + "{}[1000:10.0]|" + b + "{}[2000:2.0;3000:3.0]"));
        // SUM over 10s buckets
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("aggregation", "SUM")
                .queryParam("bucket", 10000).when().get("/lettuce/timeseries/mrange").then()
                .statusCode(200).body(CoreMatchers.is(a + "{}[0:30.0]|" + b + "{}[0:6.0]"));
        // GROUPBY tag REDUCE MAX folds both series into one group keyed "tag=<value>"; without WITHLABELS the group
        // carries no labels
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("groupBy", "tag")
                .queryParam("reducer", "MAX").when().get("/lettuce/timeseries/mrange").then()
                .statusCode(200)
                .body(CoreMatchers.is("tag=" + tag + "{}[1000:10.0;2000:20.0;3000:3.0]"));
        // with WITHLABELS each group carries its grouping label
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("groupBy", "room")
                .queryParam("reducer", "SUM").queryParam("withLabels", true).when().get("/lettuce/timeseries/mrange")
                .then().statusCode(200)
                .body(CoreMatchers.is("room=kitchen{room=kitchen}[1000:10.0;2000:20.0]|"
                        + "room=study{room=study}[1000:1.0;2000:2.0;3000:3.0]"));
    }

    @Test
    public void timeSeriesReactive() {
        String key = getKey("ts-reactive");
        String tag = getKey("reactive");

        RestAssured.given().body("tag=" + tag).when().post("/lettuce/timeseries/reactive/add/" + key + "/1000/1.5")
                .then().statusCode(204);
        RestAssured.given().when().post("/lettuce/timeseries/reactive/add/" + key + "/2000/2.5").then()
                .statusCode(204);

        RestAssured.given().when().get("/lettuce/timeseries/reactive/get/" + key).then()
                .statusCode(200).body(CoreMatchers.is("2000:2.5"));
        RestAssured.given().queryParam("to", 1500).when().get("/lettuce/timeseries/reactive/range/" + key).then()
                .statusCode(200).body(CoreMatchers.is("1000:1.5"));
        RestAssured.given().queryParam("filter", "tag=" + tag).queryParam("withLabels", true).when()
                .get("/lettuce/timeseries/reactive/mrange").then()
                .statusCode(200).body(CoreMatchers.is(key + "{tag=" + tag + "}[1000:1.5;2000:2.5]"));
        RestAssured.given().queryParam("filter", "tag=" + tag).when().get("/lettuce/timeseries/reactive/queryindex")
                .then().statusCode(200).body(CoreMatchers.is("[\"" + key + "\"]"));
    }

    @Test
    public void withTransactionTimeSeries() {
        String key = getKey("tx-ts");
        String label = getKey("tx");
        String body = RestAssured.given().when().post("/lettuce/with-transaction/timeseries/" + key + "/" + label)
                .then().statusCode(200).extract().asString();
        // 16 queued commands; the writes reply with null and the reads are decoded by the transaction:
        // get -> 40:10 (9 incremented by 1), get(other) -> 30:3, range(0..25) -> 10:5;20:7, revrange count 2 -> 40:10;30:9,
        // mget withlabels -> both series with their labels, mrange selected "name" -> both series,
        // mrange groupby tx sum -> one group summing both series, queryindex -> both keys, range after del(1..15) -> 3 left
        assertThat(body).isEqualTo("false;16;40:10.0;30:3.0;10:5.0;20:7.0;40:10.0;30:9.0;"
                + key + "{name=a, tx=" + label + "}[40:10.0]|" + key + "-other{name=b, tx=" + label + "}[30:3.0];"
                + key + "{name=a}[10:5.0;20:7.0;30:9.0;40:10.0]|" + key + "-other{name=b}[10:1.0;30:3.0];"
                + "tx=" + label + "{}[10:6.0;20:7.0;30:12.0;40:10.0];"
                + "[" + key + ", " + key + "-other];20:7.0;30:9.0;40:10.0");
        RestAssured.given().when().get("/lettuce/timeseries/get/" + key).then()
                .statusCode(200).body(CoreMatchers.is("40:10.0"));
    }

    @Test
    public void withTransactionTimeSeriesReactive() {
        String key = getKey("tx-ts-reactive");
        String label = getKey("tx-reactive");
        String body = RestAssured.given().when()
                .post("/lettuce/with-transaction/reactive/timeseries/" + key + "/" + label)
                .then().statusCode(200).extract().asString();
        // add, add, get -> 20:7, range -> both samples, mget -> the single labelled series
        assertThat(body).isEqualTo("false;5;20:7.0;10:5.0;20:7.0;" + key + "{}[20:7.0]");
    }

}
