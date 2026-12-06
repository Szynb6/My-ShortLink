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
        assertThat(redirect(shortUri)).isEqualTo("https://example.com/start");
        verify(mapper, never()).findByShortUri(shortUri);

        post("/internal/short-links/update", """
                {"shortUri":"%s","originGid":"unrelated-group","gid":"%s","originUrl":"https://example.com/invalid"}
                """.formatted(shortUri, gid), "A000001");
        assertThat(bucket(shortUri).get()).isEqualTo("https://example.com/start");

        post("/internal/short-links/update", """
                {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/start",
                 "validDateType":1,"validDate":"2000-01-01 00:00:00"}
                """.formatted(shortUri, gid, gid));
        assertThat(bucket(shortUri).get()).isNull();
        assertThat(redirect(shortUri)).isEqualTo("/page/notfound");
        assertThat(bucket(shortUri).get()).isEqualTo("-");

        post("/internal/short-links/update", """
                {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/new"}
                """.formatted(shortUri, gid, gid));
        assertThat(bucket(shortUri).get()).isNull();
        assertThat(redirect(shortUri)).isEqualTo("https://example.com/new");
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
        var instance = new ShortLinkRedirectCache(mapper, bloom, redis, 100, Duration.ofSeconds(30));
        bucket(shortUri).set("https://example.com/from-redis", Duration.ofSeconds(2));

        assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/from-redis"));
        bucket(shortUri).delete();
        assertThat(instance.findRedirect(shortUri)).contains(URI.create("https://example.com/from-redis"));
        verify(mapper, never()).findByShortUri(shortUri);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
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
        var anotherInstance = new ShortLinkRedirectCache(mapper, bloom, redis, 100, Duration.ofSeconds(30));
        anotherInstance.subscribeToInvalidations();
        try {
            assertThat(anotherInstance.findRedirect(shortUri)).contains(URI.create("https://example.com/old"));
            post("/internal/short-links/update", """
                    {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/updated"}
                    """.formatted(shortUri, gid, gid));

            assertThat(redirect(shortUri)).isEqualTo("https://example.com/updated");
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                    assertThat(anotherInstance.findRedirect(shortUri)).contains(URI.create("https://example.com/updated")));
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
        var response = http.send(request(path).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo(code);
        return response.body();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
    }

    private RBucket<String> bucket(String shortUri) {
        return redis.getBucket("my-shortlink:redirect:" + shortUri, StringCodec.INSTANCE);
    }
}
