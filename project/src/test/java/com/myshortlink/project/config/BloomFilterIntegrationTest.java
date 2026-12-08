package com.myshortlink.project.config;

import com.jayway.jsonpath.JsonPath;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import com.myshortlink.project.service.impl.ShortLinkRedirectCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@EnabledIfEnvironmentVariable(named = "SHORTLINK_TEST_REDIS_ADDRESS", matches = ".+")
@EnabledIfEnvironmentVariable(named = "SHORTLINK_TEST_PROJECT_DB_URL", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "short-link.bloom-filter.expected-insertions=100000",
        "short-link.bloom-filter.name=my-shortlink-test:redirect-bloom"
})
class BloomFilterIntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private RedissonClient redis;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private RBloomFilter<String> bloom;
    @Autowired
    private ShortLinkRedirectCache redirectCache;
    @MockitoSpyBean
    private ShortLinkMapper mapper;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("SHORTLINK_TEST_PROJECT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("SHORTLINK_TEST_PROJECT_DB_USERNAME", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SHORTLINK_TEST_PROJECT_DB_PASSWORD", ""));
        registry.add("short-link.redis.address", () -> System.getenv("SHORTLINK_TEST_REDIS_ADDRESS"));
        registry.add("short-link.redis.password", () -> System.getenv().getOrDefault("SHORTLINK_TEST_REDIS_PASSWORD", ""));
    }

    @Test
    void backfillsAnExistingCodeAndLoadsItOnceDuringConcurrentRedirects() {
        String shortUri = testCode();
        insertLegacyLink(shortUri);
        assertThat(bloom.contains(shortUri)).isFalse();
        redirectCache.backfillBloomFilter();
        assertThat(bloom.contains(shortUri)).isTrue();

        List<CompletableFuture<HttpResponse<String>>> calls = IntStream.range(0, 12)
                .mapToObj(index -> http.sendAsync(request("/" + shortUri).GET().build(), HttpResponse.BodyHandlers.ofString()))
                .toList();
        for (var call : calls) {
            var response = call.join();
            assertThat(response.statusCode()).isEqualTo(302);
            assertThat(response.headers().firstValue("Location")).contains("https://example.com/legacy");
        }
        verify(mapper).findByShortUri(shortUri);
        assertThat(bucket(shortUri).get()).isEqualTo("https://example.com/legacy");
    }

    @Test
    void rejectsBloomMissesAndCachesNegativeDatabaseLookups() throws Exception {
        String absent = testCode();
        assertThat(bloom.contains(absent)).isFalse();
        assertThat(redirect(absent)).isEqualTo("/page/notfound");
        verify(mapper, never()).findByShortUri(absent);

        bloom.add(absent);
        assertThat(redirect(absent)).isEqualTo("/page/notfound");
        assertThat(redirect(absent)).isEqualTo("/page/notfound");
        verify(mapper).findByShortUri(absent);
        assertThat(bucket(absent).remainTimeToLive()).isBetween(1L, Duration.ofMinutes(30).toMillis());
    }

    @Test
    void warmsCreatedLinksAndInvalidatesBothCacheStatesOnUpdate() throws Exception {
        String gid = "cache" + UUID.randomUUID().toString().substring(0, 8);
        String date = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusMinutes(2)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String created = post("/api/short-link/v1/create", """
                {"originUrl":"https://example.com/start","gid":"%s","validDateType":1,"validDate":"%s"}
                """.formatted(gid, date));
        String shortUri = JsonPath.read(created, "$.data.shortUri");

        assertThat(bucket(shortUri).remainTimeToLive()).isBetween(1L, Duration.ofMinutes(2).toMillis());
        assertThat(customExpiryBucket(shortUri).get()).isEqualTo("1");
        assertThat(redirect(shortUri)).isEqualTo("https://example.com/start");
        verify(mapper, never()).findByShortUri(shortUri);

        sendJson("PUT", "/internal/short-links/update", """
                {"shortUri":"%s","originGid":"unrelated-group","gid":"%s","originUrl":"https://example.com/invalid"}
                """.formatted(shortUri, gid), "A000001");
        assertThat(bucket(shortUri).get()).isEqualTo("https://example.com/start");

        sendJson("PUT", "/internal/short-links/update", """
                {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/start",
                 "validDateType":1,"validDate":"2000-01-01 00:00:00"}
                """.formatted(shortUri, gid, gid), "0");
        assertThat(bucket(shortUri).get()).isNull();
        assertThat(customExpiryBucket(shortUri).get()).isNull();
        assertThat(redirect(shortUri)).isEqualTo("/page/notfound");
        assertThat(bucket(shortUri).get()).isEqualTo("-");

        sendJson("PUT", "/internal/short-links/update", """
                {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/new"}
                """.formatted(shortUri, gid, gid), "0");
        assertThat(bucket(shortUri).get()).isNull();
        assertThat(redirect(shortUri)).isEqualTo("https://example.com/new");
    }

    @Test
    void createsValidBatchRowsAndReportsInvalidRowsInInputOrder() throws Exception {
        String path = "/internal/short-links/create/batch";
        String gid = "batch" + UUID.randomUUID().toString().substring(0, 8);
        post(path, """
                {"gid":"%s","originUrls":[]}
                """.formatted(gid), "A000001");
        post(path, """
                {"gid":"%s","originUrls":["https://example.com/first"],"describes":[]}
                """.formatted(gid), "A000001");
        post(path, """
                {"gid":"%s","originUrls":["https://example.com/first"],"validDateType":1}
                """.formatted(gid), "A000001");
        String oversized = String.join(",", java.util.Collections.nCopies(101, "\"https://example.com/first\""));
        post(path, """
                {"gid":"%s","originUrls":[%s]}
                """.formatted(gid, oversized), "A000001");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM short_link WHERE gid = ?", Long.class, gid)).isZero();

        String result = post(path, """
                {"gid":"%s","validDateType":1,"validDate":"2099-01-01 12:00:00","createdType":1,
                 "domain":"ignored.example",
                 "originUrls":["https://example.com/first","ftp://example.com/bad","https://example.com/last"],
                 "describes":["First","Bad","Last"]}
                """.formatted(gid));
        assertThat(JsonPath.<Integer>read(result, "$.data.total")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(result, "$.data.baseLinkInfos[*].describe")).containsExactly("First", "Last");
        assertThat(JsonPath.<List<Integer>>read(result, "$.data.failures[*].index")).containsExactly(2);
        assertThat(JsonPath.<String>read(result, "$.data.failures[0].message")).contains("HTTP or HTTPS");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM short_link
                WHERE gid = ? AND created_type = 1 AND valid_date = '2099-01-01 12:00:00'
                """, Long.class, gid)).isEqualTo(2L);

        for (String fullShortUrl : JsonPath.<List<String>>read(result, "$.data.baseLinkInfos[*].fullShortUrl")) {
            URI uri = URI.create(fullShortUrl);
            assertThat(uri.getHost()).isEqualTo("127.0.0.1");
            String code = uri.getPath().substring(1);
            assertThat(bloom.contains(code)).isTrue();
            assertThat(customExpiryBucket(code).get()).isEqualTo("1");
            assertThat(redirect(code)).isEqualTo(bucket(code).get());
        }
    }

    @Test
    void verifiesAFilterMissInMySqlIfReadinessWasLost() throws Exception {
        String shortUri = testCode();
        insertLegacyLink(shortUri);
        RBucket<String> readiness = redis.getBucket(bloom.getName() + ":redirect-ready", StringCodec.INSTANCE);
        readiness.delete();
        try {
            assertThat(bloom.contains(shortUri)).isFalse();
            assertThat(redirect(shortUri)).isEqualTo("https://example.com/legacy");
            verify(mapper).findByShortUri(shortUri);
        } finally {
            redirectCache.backfillBloomFilter();
        }
    }

    @Test
    void usesLocalCacheOnHitsAndExpiresItAtTheRedisDeadline() {
        String shortUri = testCode();
        insertLegacyLink(shortUri);
        var instance = new ShortLinkRedirectCache(mapper, bloom, redis, stringRedisTemplate, 100, Duration.ofMillis(100));
        bucket(shortUri).set("https://example.com/from-redis", Duration.ofSeconds(3));
        customExpiryBucket(shortUri).set("1", Duration.ofSeconds(3));

        assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/from-redis"));
        bucket(shortUri).delete();
        await().pollDelay(Duration.ofMillis(300)).atMost(Duration.ofSeconds(2)).untilAsserted(() ->
                assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/from-redis")));
        verify(mapper, never()).findByShortUri(shortUri);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/legacy")));
        verify(mapper).findByShortUri(shortUri);
    }

    @Test
    void usesDefaultLocalTtlForPermanentLinksEvenWhenRedisHasADeadline() throws Exception {
        String gid = "ttl" + UUID.randomUUID().toString().substring(0, 8);
        String originUrl = "https://example.com/permanent";
        String created = post("/api/short-link/v1/create", """
                {"originUrl":"%s","gid":"%s"}
                """.formatted(originUrl, gid));
        String shortUri = JsonPath.read(created, "$.data.shortUri");
        assertThat(bucket(shortUri).remainTimeToLive())
                .isBetween(Duration.ofDays(29).toMillis(), Duration.ofDays(30).toMillis());
        assertThat(customExpiryBucket(shortUri).get()).isNull();

        var instance = new ShortLinkRedirectCache(mapper, bloom, redis, stringRedisTemplate, 100, Duration.ofSeconds(1));
        URI destination = URI.create(originUrl);
        assertThat(instance.findRedirect(shortUri)).contains(destination);
        bucket(shortUri).delete();
        assertThat(instance.findRedirect(shortUri)).contains(destination);
        verify(mapper, never()).findByShortUri(shortUri);

        await().atMost(Duration.ofSeconds(4)).untilAsserted(() -> {
            assertThat(instance.findRedirect(shortUri)).contains(destination);
            verify(mapper).findByShortUri(shortUri);
        });
    }

    @Test
    void usesDefaultLocalTtlWhenRedisKeyHasNoExpiration() {
        String shortUri = testCode();
        insertLegacyLink(shortUri);
        var instance = new ShortLinkRedirectCache(mapper, bloom, redis, stringRedisTemplate, 100, Duration.ofSeconds(1));
        bucket(shortUri).set("https://example.com/from-redis");
        assertThat(bucket(shortUri).remainTimeToLive()).isEqualTo(-1);

        assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/from-redis"));
        bucket(shortUri).delete();
        assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/from-redis"));
        verify(mapper, never()).findByShortUri(shortUri);

        await().atMost(Duration.ofSeconds(4)).untilAsserted(() ->
                assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/legacy")));
        verify(mapper).findByShortUri(shortUri);
    }

    @Test
    void notifiesAnotherInstancesLocalCacheWhenUpdatingTheTarget() throws Exception {
        String gid = "local" + UUID.randomUUID().toString().substring(0, 8);
        String created = post("/api/short-link/v1/create", """
                {"originUrl":"https://example.com/old","gid":"%s"}
                """.formatted(gid));
        String shortUri = JsonPath.read(created, "$.data.shortUri");
        var anotherInstance = new ShortLinkRedirectCache(mapper, bloom, redis, stringRedisTemplate, 100, Duration.ofSeconds(30));
        anotherInstance.subscribeToInvalidations();
        try {
            assertThat(anotherInstance.findRedirect(shortUri)).contains(URI.create("https://example.com/old"));
            sendJson("PUT", "/internal/short-links/update", """
                    {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/updated"}
                    """.formatted(shortUri, gid, gid), "0");

            assertThat(redirect(shortUri)).isEqualTo("https://example.com/updated");
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                    assertThat(anotherInstance.findRedirect(shortUri)).contains(URI.create("https://example.com/updated")));
        } finally {
            anotherInstance.unsubscribeFromInvalidations();
        }
    }

    @Test
    void recyclesRecoversAndRemovesAShortLinkWithWarmCaches() throws Exception {
        String gid = "recycle" + UUID.randomUUID().toString().substring(0, 8);
        String originUrl = "https://example.com/recycle";
        String date = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusMinutes(10)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String created = post("/api/short-link/v1/create", """
                {"originUrl":"%s","gid":"%s","validDateType":1,"validDate":"%s"}
                """.formatted(originUrl, gid, date));
        String shortUri = JsonPath.read(created, "$.data.shortUri");
        String fullShortUrl = JsonPath.read(created, "$.data.fullShortUrl");
        String link = """
                {"gid":"%s","fullShortUrl":"%s"}
                """.formatted(gid, fullShortUrl);
        String recycle = "/internal/short-links/recycle-bin";
        String activePage = "/internal/short-links/page?gid=" + gid;
        String recyclePage = recycle + "/page?gidList=other-group&gidList=" + gid;
        String countBody = "[\"" + gid + "\"]";
        var anotherInstance = new ShortLinkRedirectCache(mapper, bloom, redis, stringRedisTemplate, 100, Duration.ofSeconds(30));
        anotherInstance.subscribeToInvalidations();

        try {
            assertThat(redirect(shortUri)).isEqualTo(originUrl);
            assertThat(anotherInstance.findRedirect(shortUri)).contains(URI.create(originUrl));
            assertThat(JsonPath.<Integer>read(get(activePage), "$.data.total")).isEqualTo(1);
            post(recycle + "/remove", link, "A000001");
            post(recycle + "/save", link.replace(gid, "other-group"), "A000001");
            post(recycle + "/save", link);
            post(recycle + "/save", link);

            assertThat(redirect(shortUri)).isEqualTo("/page/notfound");
            assertThat(bucket(shortUri).get()).isEqualTo("-");
            assertThat(customExpiryBucket(shortUri).get()).isNull();
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                    assertThat(anotherInstance.findRedirect(shortUri)).isEmpty());
            assertThat(JsonPath.<Integer>read(get(activePage), "$.data.total")).isZero();
            assertThat(JsonPath.<Integer>read(get(recycle + "/page"), "$.data.total")).isZero();
            assertThat(JsonPath.<Integer>read(get(recycle + "/page?gidList=other-group"), "$.data.total")).isZero();
            String page = get(recyclePage + "&size=1");
            assertThat(JsonPath.<Integer>read(page, "$.data.total")).isEqualTo(1);
            assertThat(JsonPath.<String>read(page, "$.data.records[0].shortUri")).isEqualTo(shortUri);
            assertThat(JsonPath.<List<?>>read(get(recyclePage + "&current=2"), "$.data.records")).isEmpty();
            assertThat(JsonPath.<String>read(get(recyclePage + "&size=101"), "$.code")).isEqualTo("A000001");
            assertThat(JsonPath.<Map<String, ?>>read(
                    post("/internal/groups/short-link-counts", countBody), "$.data")).doesNotContainKey(gid);
            sendJson("PUT", "/internal/short-links/update", """
                    {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/changed"}
                    """.formatted(shortUri, gid, gid), "A000001");

            post(recycle + "/recover", link);
            assertThat(redirect(shortUri)).isEqualTo(originUrl);
            assertThat(JsonPath.<String>read(get(activePage), "$.data.records[0].validDate")).isEqualTo(date);
            assertThat(JsonPath.<Integer>read(get(recyclePage), "$.data.total")).isZero();
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                    assertThat(anotherInstance.findRedirect(shortUri)).contains(URI.create(originUrl)));

            post(recycle + "/save", link);
            post(recycle + "/remove", link);
            post(recycle + "/remove", link);
            post(recycle + "/recover", link, "A000001");
            assertThat(redirect(shortUri)).isEqualTo("/page/notfound");
            assertThat(JsonPath.<Integer>read(get(recyclePage), "$.data.total")).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM short_link WHERE short_uri = ?", Integer.class, shortUri))
                    .isEqualTo(2);
        } finally {
            anotherInstance.unsubscribeFromInvalidations();
        }
    }

    private String testCode() {
        return "Z" + UUID.randomUUID().toString().substring(0, 7);
    }

    private void insertLegacyLink(String shortUri) {
        jdbc.update("INSERT INTO short_link (short_uri, origin_url, gid) VALUES (?, ?, ?)",
                shortUri, "https://example.com/legacy", "cache-test");
    }

    private String redirect(String shortUri) throws Exception {
        var response = http.send(request("/" + shortUri).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(302);
        return response.headers().firstValue("Location").orElseThrow();
    }

    private String post(String path, String body) throws Exception {
        return post(path, body, "0");
    }

    private String post(String path, String body, String code) throws Exception {
        return sendJson("POST", path, body, code);
    }

    private String sendJson(String method, String path, String body, String code) throws Exception {
        var response = http.send(request(path).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo(code);
        return response.body();
    }

    private String get(String path) throws Exception {
        var response = http.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
    }

    private RBucket<String> bucket(String shortUri) {
        return redis.getBucket("my-shortlink:redirect:" + shortUri, StringCodec.INSTANCE);
    }

    private RBucket<String> customExpiryBucket(String shortUri) {
        return redis.getBucket("my-shortlink:redirect:" + shortUri + ":custom-expiry", StringCodec.INSTANCE);
    }
}
