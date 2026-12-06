package com.myshortlink.admin;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "SHORTLINK_TEST_ADMIN_DB_URL", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "management.health.redis.enabled=false"
})
class UserRegistrationIntegrationTest {
    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    private final HttpClient client = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("SHORTLINK_TEST_ADMIN_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("SHORTLINK_TEST_ADMIN_DB_USERNAME", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SHORTLINK_TEST_ADMIN_DB_PASSWORD", ""));
    }

    @Test
    void migratesRegistersAndRejectsConcurrentDuplicates() throws Exception {
        String username = "test_" + UUID.randomUUID().toString().replace("-", "");
        assertThat(available(username)).isTrue();
        String body = "{\"username\":\"" + username + "\",\"password\":\"test password\","
                + "\"realName\":\"Alice\",\"phone\":\"123\",\"mail\":\"a@example.com\"}";
        HttpRequest request = HttpRequest.newBuilder(uri("/api/short-link/admin/v1/user"))
                .header("Content-Type", "application/json").timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        CompletableFuture<HttpResponse<String>> first = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        CompletableFuture<HttpResponse<String>> second = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> firstResponse = first.get();
        HttpResponse<String> secondResponse = second.get();
        assertThat(firstResponse.statusCode()).isEqualTo(200);
        assertThat(secondResponse.statusCode()).isEqualTo(200);
        assertThat(java.util.List.of(JsonPath.<String>read(firstResponse.body(), "$.code"),
                JsonPath.<String>read(secondResponse.body(), "$.code")))
                .containsExactlyInAnyOrder("0", "A000001");
        assertThat(available(username)).isFalse();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM t_user WHERE username = ?", Long.class, username))
                .isEqualTo(1L);
        var stored = jdbcTemplate.queryForMap("SELECT real_name, phone, mail, del_flag, create_time, update_time FROM t_user WHERE username = ?", username);
        assertThat(stored).containsEntry("real_name", "Alice").containsEntry("phone", "123")
                .containsEntry("mail", "a@example.com");
        assertThat(((Number) stored.get("del_flag")).intValue()).isZero();
        assertThat(stored.get("create_time")).isNotNull();
        assertThat(stored.get("update_time")).isNotNull();
        String hash = jdbcTemplate.queryForObject("SELECT password FROM t_user WHERE username = ?", String.class, username);
        assertThat(hash).isNotEqualTo("test password");
        assertThat(new BCryptPasswordEncoder().matches("test password", hash)).isTrue();
    }

    @Test
    void rejectsInvalidRegistration() throws Exception {
        for (String body : java.util.List.of(
                "{\"username\":\" \",\"password\":\"password\"}",
                "{\"username\":\"example\",\"password\":\"\"}",
                "{\"username\":\"example\",\"password\":\"" + "x".repeat(73) + "\"}")) {
            HttpRequest request = HttpRequest.newBuilder(uri("/api/short-link/admin/v1/user"))
                    .header("Content-Type", "application/json").timeout(Duration.ofSeconds(5))
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("A000001");
        }
    }

    private boolean available(String username) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri("/api/short-link/admin/v1/user/has-username?username=" + username))
                .timeout(Duration.ofSeconds(5)).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("0");
        return JsonPath.read(response.body(), "$.data");
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
