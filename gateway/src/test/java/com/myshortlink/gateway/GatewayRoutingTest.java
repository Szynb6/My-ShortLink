package com.myshortlink.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "management.health.redis.enabled=false"
})
class GatewayRoutingTest {

    private static final HttpServer ADMIN = server("admin");
    private static final HttpServer PROJECT = server("project");

    @MockitoBean
    private StringRedisTemplate redisTemplate;
    private HashOperations<String, Object, Object> hashOperations;

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        registry.add("SHORT_LINK_ADMIN_URI", () -> "http://127.0.0.1:" + ADMIN.getAddress().getPort());
        registry.add("SHORT_LINK_PROJECT_URI", () -> "http://127.0.0.1:" + PROJECT.getAddress().getPort());
    }

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        hashOperations = mock(HashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
    }

    @AfterAll
    static void stopServers() {
        ADMIN.stop(0);
        PROJECT.stop(0);
    }

    @Test
    void adminRoutesTakePriorityAndProjectRouteStillWorks() throws Exception {
        when(hashOperations.get("short-link:login:alice", "test-token"))
                .thenReturn("{\"id\":\"1\",\"realName\":\"Alice\"}");
        assertThat(send("/api/short-link/admin/v1/user", false).body()).isEqualTo("admin");
        assertThat(send("/api/short-link/admin/v1/user/login", false).body()).isEqualTo("admin");
        assertThat(send("/api/short-link/admin/v1/private", true).body()).isEqualTo("admin");
        assertThat(send("/api/short-link/v1/create", true).body()).isEqualTo("project");
        assertThat(send("/api/short-link/admin/v1/private", false).body()).contains("A000001");
    }

    @Test
    void routesShortCodesWithoutLoginAndKeepsProjectManagementInternal() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        String gateway = "http://127.0.0.1:" + port;
        var redirect = client.send(HttpRequest.newBuilder(URI.create(gateway + "/Ab0123")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(redirect.statusCode()).isEqualTo(302);
        assertThat(redirect.headers().firstValue("Location")).contains("https://example.com/target");

        var missing = client.send(HttpRequest.newBuilder(URI.create(gateway + "/Absent")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(missing.statusCode()).isEqualTo(302);
        URI pageUri = URI.create(gateway).resolve(missing.headers().firstValue("Location").orElseThrow());
        var page = client.send(HttpRequest.newBuilder(pageUri).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).isEqualTo("short link not found");

        var internalPage = client.send(HttpRequest.newBuilder(URI.create(gateway + "/internal/short-links/page"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(internalPage.statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> send(String path, boolean authenticated) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5)).POST(HttpRequest.BodyPublishers.noBody());
        if (authenticated) {
            builder.header("username", "alice").header("token", "test-token");
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpServer server(String name) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                boolean project = "project".equals(name);
                if (project && ("/Ab0123".equals(path) || "/Absent".equals(path))) {
                    try (exchange) {
                        String location = "/Ab0123".equals(path) ? "https://example.com/target" : "/page/notfound";
                        exchange.getResponseHeaders().set("Location", location);
                        exchange.sendResponseHeaders(302, -1);
                    }
                    return;
                }
                String text = project && "/page/notfound".equals(path) ? "short link not found" : name;
                byte[] body = text.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to start routing test server", exception);
        }
    }
}
