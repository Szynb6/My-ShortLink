package com.myshortlink.project.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.myshortlink.project.dao.entity.ShortLink;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RLock;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Slf4j
@Component
public class ShortLinkRedirectCache {

    private static final String CACHE_PREFIX = "my-shortlink:redirect:";
    private static final String LOCK_PREFIX = "my-shortlink:redirect-lock:";
    private static final String INVALIDATION_CHANNEL = "my-shortlink:redirect:invalidate";
    private static final String MISSING = "-";
    private static final long REDIS_NO_EXPIRATION = -1;
    private static final String BLOOM_SENTINEL = "_redirect_bloom_ready_";
    private static final Duration PERMANENT_TTL = Duration.ofDays(30);
    private static final Duration MISSING_TTL = Duration.ofMinutes(30);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int BACKFILL_PAGE_SIZE = 500;
    private static final RedisScript<List> READ_REDIRECT = RedisScript.of("""
            local value = redis.call('GET', KEYS[1])
            if not value then return {} end
            return {value, redis.call('PTTL', KEYS[1]), redis.call('EXISTS', KEYS[2])}
            """, List.class);
    private static final RedisScript<Long> WRITE_REDIRECT = RedisScript.of("""
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
            if ARGV[3] == '1' then
                redis.call('SET', KEYS[2], '1', 'PX', ARGV[2])
            else
                redis.call('DEL', KEYS[2])
            end
            return 1
            """, Long.class);

    private final ShortLinkMapper mapper;
    private final RBloomFilter<String> bloomFilter;
    private final RedissonClient redis;
    private final StringRedisTemplate stringRedisTemplate;
    private final Cache<String, LocalRedirect> localCache;
    private final long defaultLocalTtlNanos;
    private final RTopic invalidations;
    private Integer invalidationListener;
    private volatile boolean bloomReady;

    public ShortLinkRedirectCache(ShortLinkMapper mapper, RBloomFilter<String> bloomFilter, RedissonClient redis,
                                  StringRedisTemplate stringRedisTemplate,
                                  @Value("${short-link.redirect.local-cache.maximum-size:10000}") long maximumSize,
                                  @Value("${short-link.redirect.local-cache.ttl:2s}") Duration localTtl) {
        this.mapper = mapper;
        this.bloomFilter = bloomFilter;
        this.redis = redis;
        this.stringRedisTemplate = stringRedisTemplate;
        this.defaultLocalTtlNanos = localTtl.toNanos();
        this.localCache = Caffeine.newBuilder()
                .maximumSize(maximumSize)
                .expireAfter(Expiry.writing((String key, LocalRedirect entry) ->
                        Duration.ofNanos(Math.max(0, entry.expiresAtNanos() - System.nanoTime()))))
                .build();
        // 创建一个主题,每一个不同的实例都是订阅相同的主题
        this.invalidations = redis.getTopic(INVALIDATION_CHANNEL, StringCodec.INSTANCE);
    }

    @PostConstruct
    public void subscribeToInvalidations() {
        // 在Bean创建完成之后并完成依赖注入之后执行下方代码
        try {
            // 为这个主题注册监听器,返回的是当前实例的监听器id
            invalidationListener = invalidations.addListener(String.class,
                    (channel, shortUri) -> localCache.invalidate(shortUri));
        } catch (RedisException exception) {
            log.warn("Unable to subscribe to local redirect cache invalidations; entries will expire by TTL", exception);
        }
    }

    @PreDestroy
    public void unsubscribeFromInvalidations() {
        // 在Bean销毁之前执行这段代码,销毁监听器
        if (invalidationListener != null) {
            invalidations.removeListener(invalidationListener);
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfillBloomFilter() {
        // 在project应用启动之后执行这段代码
        bloomReady = false;
        try {
            long lastId = 0;
            // 批量加入短链接到布隆过滤器中,每次500条
            List<ShortLink> page = mapper.findShortUrisAfter(lastId, BACKFILL_PAGE_SIZE);
            while (!page.isEmpty()) {
                bloomFilter.add(page.stream().map(ShortLink::getShortUri).toList());
                lastId = page.get(page.size() - 1).getId();
                page = mapper.findShortUrisAfter(lastId, BACKFILL_PAGE_SIZE);
            }
            bloomFilter.add(BLOOM_SENTINEL);
            stringRedisTemplate.opsForValue().set(readyKey(), "1");
            bloomReady = true;
        } catch (DataAccessException | RedisException exception) {
            log.warn("Short link Bloom backfill failed; redirects will verify misses in MySQL", exception);
        }
    }

    public Optional<URI> findRedirect(String shortUri) {
        try {
            // 首先查本地缓存Caffeine,如果本地缓存有的话就直接返回，没有的话就调用readRedis方法从Redis中获取
            LocalRedirect cached = localCache.get(shortUri, this::readRedis);
            if (cached != null) {
                // redis中有val回填到本地内存中
                return cached.destination();
            }
            // redis中也没有val,查询布隆过滤器
            if (bloomReady && !bloomFilter.contains(shortUri)
                    && readRedisValue(() -> Boolean.TRUE.equals(stringRedisTemplate.hasKey(readyKey())))
                    && bloomFilter.contains(BLOOM_SENTINEL)) {
                return Optional.empty();
            }
            // 分布式锁+双重检查回填缓存
            return withLock(shortUri, () -> {
                LocalRedirect rechecked = localCache.get(shortUri, this::readRedis);
                if (rechecked != null) {
                    return rechecked.destination();
                }
                return cacheResult(shortUri, mapper.findByShortUri(shortUri).orElse(null));
            });
        } catch (RedisException exception) {
            log.debug("Redirect Redis lookup unavailable, reading MySQL", exception);
            return destination(toCacheEntry(mapper.findByShortUri(shortUri).orElse(null)).value());
        }
    }

    <T> T withLock(String shortUri, Supplier<T> operation) {
        RLock lock = redis.getLock(LOCK_PREFIX + shortUri);
        lock.lock();
        try {
            return operation.get();
        } finally {
            try {
                lock.unlock();
            } catch (RedisException exception) {
                log.warn("Unable to release short link redirect lock", exception);
            }
        }
    }

    void invalidate(String shortUri) {
        stringRedisTemplate.delete(redirectKeys(shortUri));
        localCache.invalidate(shortUri);
        try {
            invalidations.publish(shortUri);
        } catch (RedisException exception) {
            log.warn("Unable to notify other instances to invalidate the local redirect cache", exception);
        }
    }

    void warm(ShortLink link) {
        cacheResult(link.getShortUri(), link);
    }

    private LocalRedirect readRedis(String shortUri) {
        long startedAt = System.nanoTime();
        // 一次读取跳转值、剩余 TTL 和是否设置了业务到期时间。
        List<?> result = readRedisValue(() -> stringRedisTemplate.execute(READ_REDIRECT, redirectKeys(shortUri)));
        if (result == null || result.isEmpty()) {
            return null;
        }
        long ttlMillis = ((Number) result.get(1)).longValue();
        boolean customExpiry = ((Number) result.get(2)).longValue() == 1L;
        return localEntry((String) result.get(0), ttlMillis, customExpiry, startedAt);
    }

    private <T> T readRedisValue(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (DataAccessException exception) {
            throw new RedisException("Unable to read redirect data from Redis", exception);
        }
    }

    private Optional<URI> cacheResult(String shortUri, ShortLink link) {
        long startedAt = System.nanoTime();
        CacheEntry entry = toCacheEntry(link);
        long ttlMillis = entry.ttl().toMillis();
        LocalRedirect redirect = localEntry(entry.value(), ttlMillis, entry.customExpiry(), startedAt);
        try {
            stringRedisTemplate.execute(WRITE_REDIRECT, redirectKeys(shortUri),
                    entry.value(), Long.toString(ttlMillis), entry.customExpiry() ? "1" : "0");
            localCache.put(shortUri, redirect);
        } catch (DataAccessException | RedisException exception) {
            log.debug("Unable to store short link redirect cache entry", exception);
        }
        return redirect.destination();
    }

    private LocalRedirect localEntry(String value, long ttlMillis, boolean customExpiry, long startedAt) {
        long remainingNanos = ttlMillis == REDIS_NO_EXPIRATION
                ? defaultLocalTtlNanos
                : TimeUnit.MILLISECONDS.toNanos(Math.max(0, ttlMillis));
        long localTtl = customExpiry ? remainingNanos : Math.min(defaultLocalTtlNanos, remainingNanos);
        return new LocalRedirect(destination(value), startedAt + localTtl);
    }

    private CacheEntry toCacheEntry(ShortLink link) {
        if (link == null) {
            return new CacheEntry(MISSING, MISSING_TTL, false);
        }
        if (link.getValidDate() == null) {
            return new CacheEntry(link.getOriginUrl(), PERMANENT_TTL, false);
        }
        Duration remaining = Duration.between(Instant.now(), link.getValidDate().atZone(BUSINESS_ZONE).toInstant());
        return remaining.toMillis() > 0
                ? new CacheEntry(link.getOriginUrl(), remaining, true)
                : new CacheEntry(MISSING, MISSING_TTL, false);
    }

    private Optional<URI> destination(String value) {
        return MISSING.equals(value) ? Optional.empty() : Optional.of(URI.create(value));
    }

    private List<String> redirectKeys(String shortUri) {
        String key = CACHE_PREFIX + shortUri;
        return List.of(key, key + ":custom-expiry");
    }

    private String readyKey() {
        return bloomFilter.getName() + ":redirect-ready";
    }

    private record CacheEntry(String value, Duration ttl, boolean customExpiry) {
    }

    private record LocalRedirect(Optional<URI> destination, long expiresAtNanos) {
    }
}
