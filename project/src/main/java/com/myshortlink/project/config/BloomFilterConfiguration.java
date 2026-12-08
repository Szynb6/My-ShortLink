package com.myshortlink.project.config;

import org.redisson.Redisson;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.spring.data.connection.RedissonConnectionFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
public class BloomFilterConfiguration {

    @Bean(destroyMethod = "shutdown")
    @Lazy
    RedissonClient redissonClient(@Value("${short-link.redis.address:redis://127.0.0.1:6379}") String address,
                                  @Value("${short-link.redis.password:}") String password) {
        Config config = new Config();
        config.useSingleServer().setAddress(address);
        if (!password.isBlank()) {
            config.setPassword(password);
        }
        return Redisson.create(config);
    }

    @Bean
    RedisConnectionFactory redisConnectionFactory(RedissonClient redissonClient) {
        return new RedissonConnectionFactory(redissonClient);
    }

    @Bean
    StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    @Bean
    RBloomFilter<String> shortUriBloomFilter(
            RedissonClient redissonClient,
            @Value("${short-link.bloom-filter.name:my-shortlink:short-uri-create}") String name,
            @Value("${short-link.bloom-filter.expected-insertions:100000000}") long expectedInsertions,
            @Value("${short-link.bloom-filter.false-probability:0.001}") double falseProbability) {
        RBloomFilter<String> filter = redissonClient.getBloomFilter(name);
        filter.tryInit(expectedInsertions, falseProbability);
        return filter;
    }
}
