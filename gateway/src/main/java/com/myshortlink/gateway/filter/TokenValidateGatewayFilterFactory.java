package com.myshortlink.gateway.filter;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONConfig;
import cn.hutool.json.JSONUtil;
import com.myshortlink.gateway.config.Config;
import com.myshortlink.gateway.dto.GatewayErrorResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

@Component
@Slf4j
public class TokenValidateGatewayFilterFactory extends AbstractGatewayFilterFactory<Config> {

    private final StringRedisTemplate stringRedisTemplate;
    public TokenValidateGatewayFilterFactory(StringRedisTemplate stringRedisTemplate) {
        super(Config.class);
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            ServerHttpRequest request = exchange.getRequest();
            // 获取请求路径和请求方法
            String requestPath = request.getPath().toString();
            String requestMethod = request.getMethod().name();
            // 如果不在白名单里面就走校验token逻辑
            if (!isPathInWhiteList(requestPath, requestMethod, config.getWhitePathList())) {
                String username = request.getHeaders().getFirst("username");
                String token = request.getHeaders().getFirst("token");
                Object userInfo;
                if (StringUtils.hasText(username)
                        && StringUtils.hasText(token)
                        && (userInfo = stringRedisTemplate.opsForHash().get("short-link:login:" + username, token)) != null) {
                    JSONObject userInfoJson = JSONUtil.parseObj(userInfo.toString());
                    String userId = userInfoJson.getStr("id", "");
                    String realName = userInfoJson.getStr("realName", "");
                    ServerHttpRequest mutatedRequest = exchange.getRequest().mutate().headers(httpHeaders -> {
                        httpHeaders.set("userId", userId);
                        httpHeaders.set("realName", URLEncoder.encode(realName, StandardCharsets.UTF_8));
                    }).build();
                    log.info("Gateway authentication succeeded, requestId={}, method={}", request.getId(), requestMethod);
                    return chain.filter(exchange.mutate().request(mutatedRequest).build());
                }

                log.info("Gateway authentication failed, requestId={}, method={}", request.getId(), requestMethod);
                ServerHttpResponse response = exchange.getResponse();
                response.setStatusCode(HttpStatus.OK);
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                return response.writeWith(Mono.fromSupplier(() -> {
                    DataBufferFactory bufferFactory = response.bufferFactory();
                    GatewayErrorResult resultMessage = GatewayErrorResult.builder()
                            .code("A000001")
                            .message("Token validation error")
                            .build();
                    JSONObject resultJson = JSONUtil.parseObj(resultMessage, JSONConfig.create().setIgnoreNullValue(false));
                    resultJson.set("success", resultMessage.isSuccess());
                    String json = JSONUtil.toJsonStr(resultJson);
                    return bufferFactory.wrap(json.getBytes(StandardCharsets.UTF_8));
                }));
            }
            log.info("Gateway whitelist request allowed, requestId={}, method={}", request.getId(), requestMethod);
            return chain.filter(exchange);
        };
    }

    private boolean isPathInWhiteList(String requestPath, String requestMethod, List<String> whitePathList) {
        return (!CollectionUtils.isEmpty(whitePathList) && whitePathList.stream().anyMatch(requestPath::startsWith))
                || (Objects.equals(requestPath, "/api/short-link/admin/v1/user") && Objects.equals(requestMethod, "POST"));
    }
}
