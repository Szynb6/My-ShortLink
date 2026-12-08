package com.myshortlink.project;

import com.jayway.jsonpath.JsonPath;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import com.myshortlink.project.dao.entity.ShortLink;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.mockito.Answers;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "spring.flyway.enabled=false"
})
class ShortLinkApplicationTest {

    @MockitoBean
    private ShortLinkMapper shortLinkMapper;

    @MockitoBean
    private RBloomFilter<String> shortUriBloomFilter;

    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
    private RedissonClient redissonClient;

    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
    private StringRedisTemplate stringRedisTemplate;

    @LocalServerPort
    private int port;

    @Test
    void healthEndpointReturnsUp() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(), "$.status")).isEqualTo("UP");
    }

    @Test
    void createEndpointReturnsCreatedShortCode() throws IOException, InterruptedException {
        when(shortLinkMapper.insert(any(ShortLink.class))).thenReturn(1);
        HttpResponse<String> response = createLink("""
                {"originUrl":"https://example.com/path","gid":"demo"}
                """);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("0");
        assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$")).containsEntry("message", null);
        assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$")).containsEntry("requestId", null);
        assertThat(JsonPath.<Boolean>read(response.body(), "$.success")).isTrue();
        assertThat(JsonPath.<String>read(response.body(), "$.data.shortUri")).matches("[0-9A-Za-z]{6}");
        assertThat(JsonPath.<String>read(response.body(), "$.data.originUrl")).isEqualTo("https://example.com/path");
        assertThat(JsonPath.<String>read(response.body(), "$.data.gid")).isEqualTo("demo");
        verify(shortLinkMapper).insert(any(ShortLink.class));
    }

    @Test
    void createEndpointRejectsInvalidOrUnsupportedInput() throws IOException, InterruptedException {
        HttpResponse<String> invalid = createLink("{\"originUrl\":\"ftp://example.com\",\"gid\":\"demo\"}");
        HttpResponse<String> unsupported = createLink("{\"originUrl\":\"https://example.com\",\"gid\":\"demo\",\"unknownField\":1}");
        HttpResponse<String> missingDate = createLink("{\"originUrl\":\"https://example.com\",\"gid\":\"demo\",\"validDateType\":1}");
        HttpResponse<String> missing = createLink("null");
        for (HttpResponse<String> response : List.of(invalid, unsupported, missingDate, missing)) {
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("A000001");
            assertThat(JsonPath.<String>read(response.body(), "$.message")).isNotBlank();
            assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$")).containsEntry("data", null);
            assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$")).containsEntry("requestId", null);
            assertThat(JsonPath.<Boolean>read(response.body(), "$.success")).isFalse();
        }
        verify(shortLinkMapper, never()).insert(any(ShortLink.class));
    }

    @Test
    void createEndpointReturnsUnifiedServerError() throws IOException, InterruptedException {
        when(shortLinkMapper.insert(any(ShortLink.class))).thenThrow(new IllegalStateException("database details"));
        HttpResponse<String> response = createLink("{\"originUrl\":\"https://example.com\",\"gid\":\"demo\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("B000001");
        assertThat(JsonPath.<String>read(response.body(), "$.message")).isEqualTo("Internal server error");
        assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$")).containsEntry("data", null);
        assertThat(JsonPath.<Boolean>read(response.body(), "$.success")).isFalse();
    }

    @Test
    void frameworkRoutingErrorsReturnResultWithSuccessfulHttpStatus() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest wrongMethod = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/short-link/v1/create"))
                .GET().build();
        HttpRequest missingRoute = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/short-link/v1/missing"))
                .GET().build();
        for (HttpRequest request : List.of(wrongMethod, missingRoute)) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("A000001");
            assertThat(JsonPath.<Boolean>read(response.body(), "$.success")).isFalse();
        }
    }

    private HttpResponse<String> createLink(String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/short-link/v1/create"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
