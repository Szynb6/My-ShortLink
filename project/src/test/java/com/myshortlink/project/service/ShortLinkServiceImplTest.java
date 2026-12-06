package com.myshortlink.project.service;

import com.myshortlink.project.dao.entity.ShortLink;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import com.myshortlink.project.service.impl.ShortLinkServiceImpl;
import com.myshortlink.project.service.impl.ShortLinkRedirectCache;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShortLinkServiceImplTest {

    private final ShortLinkMapper mapper = mock(ShortLinkMapper.class);
    private final RBloomFilter<String> bloomFilter = mock(RBloomFilter.class);
    private final RedissonClient redis = mock(RedissonClient.class, RETURNS_DEEP_STUBS);
    private final ShortLinkService service =
            new ShortLinkServiceImpl(mapper, bloomFilter,
                    new ShortLinkRedirectCache(mapper, bloomFilter, redis, 100, Duration.ofSeconds(2)));

    @Test
    void createsLinkAndPreservesOriginalUrl() {
        when(mapper.insert(any(ShortLink.class))).thenReturn(1);
        ShortLink result = service.createShortLink("https://example.com/a?x=1&y=2", "demo");

        assertThat(result.getShortUri()).matches("[0-9A-Za-z]{6}");
        assertThat(result.getOriginUrl()).isEqualTo("https://example.com/a?x=1&y=2");
        assertThat(result.getGid()).isEqualTo("demo");
        verify(mapper).insert(result);
        verify(bloomFilter).add(result.getShortUri());
    }

    @Test
    void retriesCollisionAndReturnsPersistedLink() {
        when(mapper.insert(any(ShortLink.class)))
                .thenThrow(new DuplicateKeyException("collision"))
                .thenReturn(1);

        ShortLink result = service.createShortLink("https://example.com", "demo");

        verify(mapper, times(2)).insert(any(ShortLink.class));
        assertThat(result.getShortUri()).matches("[0-9A-Za-z]{6}");
    }

    @Test
    void rejectsCandidatesWhenBloomFilterIsFull() {
        when(bloomFilter.contains(any(String.class))).thenReturn(true);

        assertThatThrownBy(() -> service.createShortLink("https://example.com", "demo"))
                .isInstanceOf(IllegalStateException.class);
        verify(bloomFilter, times(10)).contains(any(String.class));
        verifyNoInteractions(mapper);
    }

    @Test
    void doesNotInsertWhenBloomFilterFails() {
        when(bloomFilter.add(any(String.class))).thenThrow(new IllegalStateException("Redis unavailable"));

        assertThatThrownBy(() -> service.createShortLink("https://example.com", "demo"))
                .hasMessage("Redis unavailable");
        verifyNoInteractions(mapper);
    }

    @Test
    void stopsAfterRepeatedCollisions() {
        when(mapper.insert(any(ShortLink.class))).thenThrow(new DuplicateKeyException("collision"));

        assertThatThrownBy(() -> service.createShortLink("https://example.com", "demo"))
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(DuplicateKeyException.class);
        verify(mapper, times(10)).insert(any(ShortLink.class));
    }

    @Test
    void rejectsInvalidInputBeforeInserting() {
        for (String url : new String[]{"", "ftp://example.com", "https://", "https://example.com:99999", "https://user@example.com"}) {
            assertThatThrownBy(() -> service.createShortLink(url, "demo"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> service.createShortLink("https://example.com", " "))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(mapper);
    }
}
