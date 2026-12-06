package com.myshortlink.project.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.myshortlink.project.dao.entity.ShortLink;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import com.myshortlink.project.dto.req.ShortLinkCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkUpdateReqDTO;
import com.myshortlink.project.service.ShortLinkService;
import org.redisson.api.RBloomFilter;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class ShortLinkServiceImpl implements ShortLinkService {

    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int SHORT_CODE_LENGTH = 6;
    private static final int MAX_ATTEMPTS = 10;
    private static final int MAX_PAGE_SIZE = 100;
    private static final Pattern SHORT_URI_PATTERN = Pattern.compile("[0-9A-Za-z]{1,8}");

    private final ShortLinkMapper shortLinkMapper;
    private final RBloomFilter<String> shortUriBloomFilter;
    private final ShortLinkRedirectCache redirectCache;
    private final SecureRandom random = new SecureRandom();

    public ShortLinkServiceImpl(ShortLinkMapper shortLinkMapper, RBloomFilter<String> shortUriBloomFilter,
                                ShortLinkRedirectCache redirectCache) {
        this.shortLinkMapper = shortLinkMapper;
        this.shortUriBloomFilter = shortUriBloomFilter;
        this.redirectCache = redirectCache;
    }

    @Override
    public ShortLink createShortLink(ShortLinkCreateReqDTO request) {
        // 首先校验原始链接的合法性
        validateOriginUrl(request.getOriginUrl());
        validateGid(request.getGid());
        int createdType = request.getCreatedType() == null ? 0 : request.getCreatedType();
        if (createdType != 0 && createdType != 1) {
            throw new IllegalArgumentException("Invalid creation type");
        }
        LocalDateTime validDate = resolveValidDate(request.getValidDateType(), request.getValidDate());
        validateDescription(request.getDescribe());

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String shortUri = generateRandomShortUri();
            if (shortUriBloomFilter.contains(shortUri)) {
                continue;
            }

            // An extra Bloom entry is harmless if insertion fails; adding first avoids
            // reporting a failed creation after the database has already committed.
            shortUriBloomFilter.add(shortUri);

            ShortLink shortLink = new ShortLink();
            shortLink.setShortUri(shortUri);
            shortLink.setOriginUrl(request.getOriginUrl());
            shortLink.setGid(request.getGid());
            shortLink.setCreatedType(createdType);
            shortLink.setValidDateType(validDate == null ? 0 : 1);
            shortLink.setValidDate(validDate);
            shortLink.setDescription(request.getDescribe());
            try {
                return redirectCache.withLock(shortUri, () -> {
                    redirectCache.invalidate(shortUri);
                    shortLinkMapper.insert(shortLink);
                    redirectCache.warm(shortLink);
                    return shortLink;
                });
            } catch (DuplicateKeyException exception) {
                // 重试次数达到最大值,抛出异常
                if (attempt == MAX_ATTEMPTS - 1) {
                    throw new IllegalStateException("Unable to generate a unique short code", exception);
                }
            }
        }
        throw new IllegalStateException("Unable to generate a unique short code");
    }

    @Override
    @Transactional(readOnly = true)
    public ShortLinkPage pageShortLinks(String gid, int current, int size, String orderTag) {
        validateGid(gid);
        if (current < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Current must be positive and size must be between 1 and 100");
        }
        if (orderTag != null && !orderTag.isBlank() && !"createTime".equals(orderTag)) {
            throw new IllegalArgumentException("Only creation-time ordering is supported");
        }
        long offset = ((long) current - 1) * size;
        long total = shortLinkMapper.selectCount(Wrappers.lambdaQuery(ShortLink.class).eq(ShortLink::getGid, gid));
        List<ShortLink> records = offset < total ? shortLinkMapper.findPageByGid(gid, size, offset) : List.of();
        return new ShortLinkPage(records, total);
    }

    @Override
    public void updateShortLink(String shortUri, ShortLinkUpdateReqDTO request) {
        if (!SHORT_URI_PATTERN.matcher(shortUri).matches()) {
            throw new IllegalArgumentException("Invalid short code");
        }
        validateOriginUrl(request.originUrl());
        validateGid(request.originGid());
        validateGid(request.gid());
        LocalDateTime validDate = resolveValidDate(request.validDateType(), request.validDate());
        validateDescription(request.describe());

        int updated = redirectCache.withLock(shortUri, () -> {
            if (!shortLinkMapper.exists(Wrappers.lambdaQuery(ShortLink.class)
                    .eq(ShortLink::getShortUri, shortUri)
                    .eq(ShortLink::getGid, request.originGid()))) {
                return 0;
            }
            // Cache loaders take the same lock, so they can only refill after the update commits.
            redirectCache.invalidate(shortUri);
            return shortLinkMapper.update(null, Wrappers.lambdaUpdate(ShortLink.class)
                    .eq(ShortLink::getShortUri, shortUri)
                    .eq(ShortLink::getGid, request.originGid())
                    .set(ShortLink::getGid, request.gid())
                    .set(ShortLink::getOriginUrl, request.originUrl())
                    .set(ShortLink::getValidDateType, validDate == null ? 0 : 1)
                    .set(ShortLink::getValidDate, validDate)
                    .set(ShortLink::getDescription, request.describe()));
        });
        if (updated != 1) {
            throw new IllegalArgumentException("Short link not found in the source group");
        }
    }

    @Override
    public Optional<URI> findRedirect(String shortUri) {
        if (!SHORT_URI_PATTERN.matcher(shortUri).matches()) {
            return Optional.empty();
        }
        return redirectCache.findRedirect(shortUri);
    }

    private String generateRandomShortUri() {
        StringBuilder code = new StringBuilder(SHORT_CODE_LENGTH);
        for (int i = 0; i < SHORT_CODE_LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    private void validateGid(String gid) {
        if (gid == null || gid.isBlank() || gid.codePointCount(0, gid.length()) > 32) {
            throw new IllegalArgumentException("Group ID must contain 1 to 32 characters");
        }
    }

    private LocalDateTime resolveValidDate(Integer type, LocalDateTime date) {
        if (type == null || type == 0) {
            return null;
        }
        if (type != 1 || date == null) {
            throw new IllegalArgumentException("Custom validity requires an expiration date");
        }
        return date;
    }

    private void validateDescription(String description) {
        if (description != null && description.codePointCount(0, description.length()) > 1024) {
            throw new IllegalArgumentException("Description must contain at most 1024 characters");
        }
    }

    private void validateOriginUrl(String originUrl) {
        if (originUrl == null || originUrl.isBlank() || originUrl.length() > 1024) {
            throw new IllegalArgumentException("Origin URL must contain 1 to 1024 characters");
        }
        try {
            URI uri = new URI(originUrl);
            String scheme = uri.getScheme();
            if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getRawUserInfo() != null
                    || uri.getPort() > 65535 || uri.getRawAuthority().endsWith(":")) {
                throw new IllegalArgumentException("Origin URL must be a valid HTTP or HTTPS URL");
            }
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("Origin URL must be a valid HTTP or HTTPS URL", exception);
        }
    }
}
