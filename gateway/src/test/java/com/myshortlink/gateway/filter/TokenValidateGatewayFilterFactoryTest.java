package com.myshortlink.gateway.filter;

import com.myshortlink.gateway.config.Config;
import cn.hutool.json.JSONException;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class TokenValidateGatewayFilterFactoryTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final TokenValidateGatewayFilterFactory factory = new TokenValidateGatewayFilterFactory(redisTemplate);

    @Test
    void allowsWhitelistedPathWithoutCheckingRedis() {
        Config config = new Config();
        config.setWhitePathList(List.of("/api/short-link/admin/v1/user/login"));
        GatewayFilter filter = factory.apply(config);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/short-link/admin/v1/user/login").build()
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        assertThat(forwarded.get()).isNotNull();
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void allowsUserRegistrationPostWithoutCheckingRedis() {
        GatewayFilter filter = factory.apply(new Config());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.POST, "/api/short-link/admin/v1/user").build()
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        assertThat(forwarded.get()).isNotNull();
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void returnsResultWhenTokenIsInvalid() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("short-link:login:alice", "bad-token")).thenReturn(null);
        GatewayFilter filter = factory.apply(new Config());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/short-link/v1/create")
                        .header("username", "alice")
                        .header("token", "bad-token")
                        .build()
        );
        GatewayFilterChain chain = ex -> Mono.error(new AssertionError("Should not forward"));

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(exchange.getResponse().getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        String body = exchange.getResponse().getBodyAsString().block();
        JsonNode result = objectMapper.readTree(body);
        assertThat(result.path("code").asString()).isEqualTo("A000001");
        assertThat(result.path("message").asString()).isEqualTo("Token validation error");
        assertThat(result.has("data")).isTrue();
        assertThat(result.path("data").isNull()).isTrue();
        assertThat(result.has("requestId")).isTrue();
        assertThat(result.path("requestId").isNull()).isTrue();
        assertThat(result.has("success")).isTrue();
        assertThat(result.path("success").asBoolean()).isFalse();
        assertThat(result.size()).isEqualTo(5);
    }

    @Test
    void rejectsMissingCredentialsWithoutCheckingRedis() {
        GatewayFilter filter = factory.apply(new Config());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/short-link/v1/create").build());

        filter.filter(exchange, ex -> Mono.error(new AssertionError("Should not forward"))).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode result = objectMapper.readTree(exchange.getResponse().getBodyAsString().block());
        assertThat(result.path("code").asString()).isEqualTo("A000001");
        assertThat(result.path("success").asBoolean()).isFalse();
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void forwardsAndInjectsUserHeadersWhenTokenValid() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("short-link:login:alice", "valid-token"))
                .thenReturn("{\"id\":\"1001\",\"realName\":\"张三\"}");
        GatewayFilter filter = factory.apply(new Config());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/short-link/v1/create")
                        .header("username", "alice")
                        .header("token", "valid-token")
                        .build()
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        ServerWebExchange mutated = forwarded.get();
        assertThat(mutated).isNotNull();
        assertThat(mutated.getRequest().getHeaders().getFirst("userId")).isEqualTo("1001");
        assertThat(URLDecoder.decode(mutated.getRequest().getHeaders().getFirst("realName"), StandardCharsets.UTF_8))
                .isEqualTo("张三");
    }

    @Test
    void usesEmptyHeadersWhenUserFieldsAreMissingOrNull() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("short-link:login:alice", "valid-token"))
                .thenReturn("{\"realName\":null}");
        GatewayFilter filter = factory.apply(new Config());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/short-link/v1/create")
                        .header("username", "alice")
                        .header("token", "valid-token")
                        .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, ex -> {
            forwarded.set(ex);
            return Mono.empty();
        }).block();

        assertThat(forwarded.get().getRequest().getHeaders().getFirst("userId")).isEmpty();
        assertThat(forwarded.get().getRequest().getHeaders().getFirst("realName")).isEmpty();
    }

    @Test
    void rejectsMalformedUserInfo() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("short-link:login:alice", "valid-token")).thenReturn("{bad");
        GatewayFilter filter = factory.apply(new Config());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/short-link/v1/create")
                        .header("username", "alice")
                        .header("token", "valid-token")
                        .build());

        assertThatThrownBy(() -> filter.filter(exchange, ex -> Mono.error(new AssertionError("Should not forward"))).block())
                .isInstanceOf(JSONException.class);
    }

}
