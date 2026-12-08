package com.myshortlink.project;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Answers;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "SHORTLINK_TEST_PROJECT_DB_URL", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
class ShortLinkGroupCountIntegrationTest {

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @MockitoBean
    private RBloomFilter<String> shortUriBloomFilter;
    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
    private RedissonClient redissonClient;
    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
    private StringRedisTemplate stringRedisTemplate;
    private final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("SHORTLINK_TEST_PROJECT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("SHORTLINK_TEST_PROJECT_DB_USERNAME", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SHORTLINK_TEST_PROJECT_DB_PASSWORD", ""));
    }

    @Test
    void countsOnlyRequestedGroups() throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        String group = "Ab" + unique.substring(0, 14);
        insertLink(unique.substring(0, 8), group);
        insertLink(unique.substring(8, 16), group);
        insertLinkWithStatus(unique.substring(16, 24), group, 1);
        insertLinkWithStatus(unique.substring(24, 32), group, 2);
        insertLink("Z" + unique.substring(0, 7), "Z" + group);
        assertThat(count("[\"" + group + "\",\"missing-" + unique.substring(0, 8) + "\"]"))
                .containsExactlyEntriesOf(Map.of(group.toLowerCase(Locale.ROOT), 2));
        assertThat(count("[]")).isEmpty();
        assertThat(result(send("GET", "/internal/groups/" + group + "/non-deleted-count", null), "0")
                .<Integer>read("$.data")).isEqualTo(3);
        assertThat(result(send("GET", "/internal/groups/missing/non-deleted-count", null), "0")
                .<Integer>read("$.data")).isZero();
    }

    @Test
    void createsListsMovesAndRedirectsShortLinks() throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        String source = "old" + unique.substring(0, 12);
        String target = "new" + unique.substring(0, 12);
        String legacyCode = "X" + unique.substring(12, 19);
        insertLink(legacyCode, source);
        assertThat(send("GET", "/" + legacyCode, null).headers().firstValue("Location"))
                .contains("https://example.com");
        var missing = send("GET", "/" + legacyCode.toLowerCase(Locale.ROOT), null);
        assertThat(missing.statusCode()).isEqualTo(302);
        assertThat(missing.headers().firstValue("Location")).contains("/page/notfound");
        var notFoundPage = send("GET", "/page/notfound", null);
        assertThat(notFoundPage.statusCode()).isEqualTo(200);
        assertThat(notFoundPage.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("text/html"));
        assertThat(notFoundPage.body()).contains("此短链接不存在或已过期。");

        var created = result(send("POST", "/api/short-link/v1/create", """
                {"originUrl":"https://example.com/start","gid":"%s","validDateType":1,
                 "validDate":"2099-01-01 12:00:00","describe":"start"}
                """.formatted(source)), "0");
        String shortUri = created.read("$.data.shortUri");
        String fullShortUrl = created.read("$.data.fullShortUrl");
        assertThat(fullShortUrl).endsWith("/" + shortUri);
        var redirect = send("GET", "/" + shortUri, null);
        assertThat(redirect.statusCode()).isEqualTo(302);
        assertThat(redirect.headers().firstValue("Location")).contains("https://example.com/start");
        assertThat(redirect.headers().firstValue("Cache-Control")).contains("no-store");

        String pagePath = "/internal/short-links/page?gid=" + source + "&size=1";
        var page = result(send("GET", pagePath, null), "0");
        assertThat(page.<Integer>read("$.data.total")).isEqualTo(2);
        assertThat(page.<Integer>read("$.data.pages")).isEqualTo(2);
        assertThat(page.<String>read("$.data.records[0].shortUri")).isEqualTo(shortUri);
        assertThat(page.<String>read("$.data.records[0].validDate")).isEqualTo("2099-01-01 12:00:00");
        assertThat(result(send("GET", pagePath + "&current=2", null), "0")
                .<String>read("$.data.records[0].shortUri")).isEqualTo(legacyCode);
        assertThat(result(send("GET", pagePath + "&current=3", null), "0")
                .<List<?>>read("$.data.records")).isEmpty();

        String updatePath = "/internal/short-links/update";
        String move = """
                {"fullShortUrl":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/changed",
                 "validDateType":1,"validDate":"2000-01-01 00:00:00","describe":"moved"}
                """;
        result(send("POST", updatePath, move.formatted(fullShortUrl, source, target)), "A000001");
        result(send("PUT", updatePath, move.formatted(fullShortUrl, target, source)), "A000001");
        result(send("PUT", updatePath, move.formatted(fullShortUrl, source, target)), "0");
        var expired = send("GET", "/" + shortUri, null);
        assertThat(expired.statusCode()).isEqualTo(302);
        assertThat(expired.headers().firstValue("Location")).contains("/page/notfound");
        assertThat(expired.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(result(send("GET", pagePath, null), "0").<Integer>read("$.data.total")).isEqualTo(1);
        assertThat(result(send("GET", "/internal/short-links/page?gid=" + target, null), "0")
                .<String>read("$.data.records[0].describe")).isEqualTo("moved");

        result(send("PUT", updatePath, """
                {"shortUri":"%s","originGid":"%s","gid":"%s","originUrl":"https://example.com/changed","validDateType":0}
                """.formatted(shortUri, target, target)), "0");
        var restored = send("GET", "/" + shortUri, null);
        assertThat(restored.statusCode()).isEqualTo(302);
        assertThat(restored.headers().firstValue("Location")).contains("https://example.com/changed");
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private DocumentContext result(HttpResponse<String> response, String code) {
        assertThat(response.statusCode()).isEqualTo(200);
        DocumentContext json = JsonPath.parse(response.body());
        assertThat(json.<String>read("$.code")).isEqualTo(code);
        return json;
    }

    private void insertLink(String shortUri, String gid) {
        jdbcTemplate.update("INSERT INTO short_link (short_uri, origin_url, gid) VALUES (?, ?, ?)",
                shortUri, "https://example.com", gid);
    }

    private void insertLinkWithStatus(String shortUri, String gid, int status) {
        jdbcTemplate.update("INSERT INTO short_link (short_uri, origin_url, gid, status) VALUES (?, ?, ?, ?)",
                shortUri, "https://example.com", gid, status);
    }

    private Map<String, Integer> count(String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/internal/groups/short-link-counts"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("0");
        return JsonPath.read(response.body(), "$.data");
    }
}
