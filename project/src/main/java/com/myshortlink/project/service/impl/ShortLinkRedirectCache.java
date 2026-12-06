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
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RScript;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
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
    private static final String BLOOM_SENTINEL = "_redirect_bloom_ready_";
    private static final Duration PERMANENT_TTL = Duration.ofDays(30);
    private static final Duration MISSING_TTL = Duration.ofMinutes(30);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int BACKFILL_PAGE_SIZE = 500;
    private static final String READ_VALUE_AND_TTL = """
            local value = redis.call('GET', KEYS[1])
            if not value then return {} end
            return {value, redis.call('PTTL', KEYS[1])}
            """;

    private final ShortLinkMapper mapper;
    private final RBloomFilter<String> bloomFilter;
    private final RedissonClient redis;
    private final Cache<String, LocalRedirect> localCache;
    private final long maxLocalTtlNanos;
    private final RTopic invalidations;
    private Integer invalidationListener;
    private volatile boolean bloomReady;

    public ShortLinkRedirectCache(ShortLinkMapper mapper, RBloomFilter<String> bloomFilter, RedissonClient redis,
                                  @Value("${short-link.redirect.local-cache.maximum-size:10000}") long maximumSize,
                                  @Value("${short-link.redirect.local-cache.ttl:2s}") Duration localTtl) {
        this.mapper = mapper;
        this.bloomFilter = bloomFilter;
        this.redis = redis;
        this.maxLocalTtlNanos = localTtl.toNanos();
        this.localCache = Caffeine.newBuilder()
                .maximumSize(maximumSize)
                .expireAfter(Expiry.writing((String key, LocalRedirect entry) ->
                        Duration.ofNanos(Math.max(0, entry.expiresAtNanos() - System.nanoTime()))))
                .build();
        this.invalidations = redis.getTopic(INVALIDATION_CHANNEL, StringCodec.INSTANCE);
    }

    @PostConstruct
    public void subscribeToInvalidations() {
        try {
            invalidationListener = invalidations.addListener(String.class,
                    (channel, shortUri) -> localCache.invalidate(shortUri));
        } catch (RedisException exception) {
            log.warn("Unable to subscribe to local redirect cache invalidations; entries will expire by TTL", exception);
        }
    }

    @PreDestroy
    public void unsubscribeFromInvalidations() {
        if (invalidationListener != null) {
            invalidations.removeListener(invalidationListener);
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfillBloomFilter() {
        bloomReady = false;
        try {
            long lastId = 0;
            List<ShortLink> page = mapper.findShortUrisAfter(lastId, BACKFILL_PAGE_SIZE);
            while (!page.isEmpty()) {
                bloomFilter.add(page.stream().map(ShortLink::getShortUri).toList());
                lastId = page.get(page.size() - 1).getId();
                page = mapper.findShortUrisAfter(lastId, BACKFILL_PAGE_SIZE);
            }
            bloomFilter.add(BLOOM_SENTINEL);
            readyBucket().set("1");
            bloomReady = true;
        } catch (DataAccessException | RedisException exception) {
            log.warn("Short link Bloom backfill failed; redirects will verify misses in MySQL", exception);
        }
    }

    public Optional<URI> findRedirect(String shortUri) {
        try {
            LocalRedirect cached = localCache.get(shortUri, this::readRedis);
            if (cached != null) {
                return cached.destination();
            }
            if (bloomReady && !bloomFilter.contains(shortUri)
                    && readyBucket().isExists() && bloomFilter.contains(BLOOM_SENTINEL)) {
                return Optional.empty();
            }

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
        bucket(shortUri).delete();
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
        List<Object> result = redis.getScript(StringCodec.INSTANCE).eval(
                RScript.Mode.READ_ONLY, READ_VALUE_AND_TTL, RScript.ReturnType.LIST, List.of(CACHE_PREFIX + shortUri));
        if (result == null || result.isEmpty()) {
            return null;
        }
        long ttlMillis = ((Number) result.get(1)).longValue();
        return localEntry((String) result.get(0), ttlMillis, startedAt);
    }

    private Optional<URI> cacheResult(String shortUri, ShortLink link) {
        long startedAt = System.nanoTime();
        CacheEntry entry = toCacheEntry(link);
        LocalRedirect redirect = localEntry(entry.value(), entry.ttl().toMillis(), startedAt);
        try {
            bucket(shortUri).set(entry.value(), entry.ttl());
            localCache.put(shortUri, redirect);
        } catch (RedisException exception) {
            log.debug("Unable to store short link redirect cache entry", exception);
        }
        return redirect.destination();
    }

    private LocalRedirect localEntry(String value, long ttlMillis, long startedAt) {
        long localTtl = Math.max(0, Math.min(maxLocalTtlNanos, TimeUnit.MILLISECONDS.toNanos(ttlMillis)));
        return new LocalRedirect(destination(value), startedAt + localTtl);
    }

    private CacheEntry toCacheEntry(ShortLink link) {
        if (link == null) {
            return new CacheEntry(MISSING, MISSING_TTL);
        }
        if (link.getValidDate() == null) {
            return new CacheEntry(link.getOriginUrl(), PERMANENT_TTL);
        }
        Duration remaining = Duration.between(Instant.now(), link.getValidDate().atZone(BUSINESS_ZONE).toInstant());
        return remaining.toMillis() > 0
                ? new CacheEntry(link.getOriginUrl(), remaining)
                : new CacheEntry(MISSING, MISSING_TTL);
    }

    private Optional<URI> destination(String value) {
        return MISSING.equals(value) ? Optional.empty() : Optional.of(URI.create(value));
    }

    private RBucket<String> bucket(String shortUri) {
        return redis.getBucket(CACHE_PREFIX + shortUri, StringCodec.INSTANCE);
    }

    private RBucket<String> readyBucket() {
        return redis.getBucket(bloomFilter.getName() + ":redirect-ready", StringCodec.INSTANCE);
    }

    private record CacheEntry(String value, Duration ttl) {
    }

    private record LocalRedirect(Optional<URI> destination, long expiresAtNanos) {
    }
}
