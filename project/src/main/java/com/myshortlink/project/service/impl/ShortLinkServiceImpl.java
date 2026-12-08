package com.myshortlink.project.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.myshortlink.project.dao.entity.ShortLink;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import com.myshortlink.project.dto.req.ShortLinkBatchCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkUpdateReqDTO;
import com.myshortlink.project.dto.resp.ShortLinkBatchCreateRespDTO.Failure;
import com.myshortlink.project.service.ShortLinkService;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.client.RedisException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Slf4j
@Service
public class ShortLinkServiceImpl implements ShortLinkService {

    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int SHORT_CODE_LENGTH = 6;
    private static final int MAX_ATTEMPTS = 10;
    private static final int MAX_BATCH_SIZE = 100;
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
        int createdType = resolveCreatedType(request.getCreatedType());
        LocalDateTime validDate = resolveValidDate(request.getValidDateType(), request.getValidDate());
        validateDescription(request.getDescribe());
        return persistShortLink(request.getOriginUrl(), request.getGid(), createdType, validDate, request.getDescribe());
    }

    @Override
    public ShortLinkBatch batchCreateShortLinks(ShortLinkBatchCreateReqDTO request) {
        // 获取全部的原始链接
        List<String> urls = request.originUrls();
        // 获取全部的短链描述
        List<String> descriptions = request.describes();
        // 参数校验
        if (urls == null || urls.isEmpty() || urls.size() > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("A batch must contain 1 to 100 origin URLs");
        }
        if (descriptions != null && descriptions.size() != urls.size()) {
            throw new IllegalArgumentException("Descriptions must match the number of origin URLs");
        }
        // 校验gid是否合法
        validateGid(request.gid());
        int createdType = resolveCreatedType(request.createdType());
        LocalDateTime validDate = resolveValidDate(request.validDateType(), request.validDate());

        List<ShortLink> links = new ArrayList<>(urls.size());
        List<Failure> failures = new ArrayList<>();
        boolean stopped = false;
        for (int i = 0; i < urls.size(); i++) {
            int index = i + 1;
            if (stopped) {
                failures.add(new Failure(index, "Not attempted after a creation failure"));
                continue;
            }
            String originUrl = urls.get(i);
            String description = descriptions == null ? null : descriptions.get(i);
            try {
                validateOriginUrl(originUrl);
                validateDescription(description);
            } catch (IllegalArgumentException exception) {
                failures.add(new Failure(index, exception.getMessage()));
                continue;
            }
            try {
                links.add(persistShortLink(originUrl, request.gid(), createdType, validDate, description));
            } catch (DataAccessException | RedisException | IllegalStateException exception) {
                log.warn("Short link batch stopped at item {} ({})", index, exception.getClass().getSimpleName());
                failures.add(new Failure(index, "Creation could not be confirmed"));
                stopped = true;
            }
        }
        return new ShortLinkBatch(links, failures);
    }

    private ShortLink persistShortLink(String originUrl, String gid, int createdType, LocalDateTime validDate,
                                       String description) {
        // 设置最大重试次数
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            // 获取短码
            String shortUri = generateRandomShortUri();
            if (shortUriBloomFilter.contains(shortUri)) {
                continue;
            }

            // An extra Bloom entry is harmless if insertion fails; adding first avoids
            // reporting a failed creation after the database has already committed.
            shortUriBloomFilter.add(shortUri);

            ShortLink shortLink = new ShortLink();
            shortLink.setShortUri(shortUri);
            shortLink.setOriginUrl(originUrl);
            shortLink.setGid(gid);
            shortLink.setCreatedType(createdType);
            shortLink.setValidDateType(validDate == null ? 0 : 1);
            shortLink.setValidDate(validDate);
            shortLink.setDescription(description);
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
        validatePage(current, size);
        // 支持按照创建时间排序
        if (orderTag != null && !orderTag.isBlank() && !"createTime".equals(orderTag)) {
            throw new IllegalArgumentException("Only creation-time ordering is supported");
        }
        long offset = ((long) current - 1) * size;
        long total = shortLinkMapper.selectCount(Wrappers.lambdaQuery(ShortLink.class)
                .eq(ShortLink::getGid, gid)
                .eq(ShortLink::getStatus, ShortLink.ACTIVE));
        List<ShortLink> records = offset < total ? shortLinkMapper.findPageByGid(gid, size, offset) : List.of();
        return new ShortLinkPage(records, total);
    }

    @Override
    public void updateShortLink(String shortUri, ShortLinkUpdateReqDTO request) {
        // TODO 后续分表需要进行短链接更新逻辑的修改
        validateShortUri(shortUri);
        validateOriginUrl(request.originUrl());
        validateGid(request.originGid());
        validateGid(request.gid());
        LocalDateTime validDate = resolveValidDate(request.validDateType(), request.validDate());
        validateDescription(request.describe());
        // 封装对某条短链接的分布式锁的操作
        int updated = redirectCache.withLock(shortUri, () -> {
            // 首先判断更新后的短链接是否已经存在于数据库中
            if (!shortLinkMapper.exists(Wrappers.lambdaQuery(ShortLink.class)
                    .eq(ShortLink::getShortUri, shortUri)
                    .eq(ShortLink::getGid, request.originGid())
                    .eq(ShortLink::getStatus, ShortLink.ACTIVE))) {
                return 0;
            }
            // 更新短链接的时候需要同步删除本地内存和Redis中的缓存
            redirectCache.invalidate(shortUri);
            return shortLinkMapper.update(null, Wrappers.lambdaUpdate(ShortLink.class)
                    .eq(ShortLink::getShortUri, shortUri)
                    .eq(ShortLink::getGid, request.originGid())
                    .eq(ShortLink::getStatus, ShortLink.ACTIVE)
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
    public void recycleShortLink(String shortUri, String gid) {
        // 短链接一共具有三个status,0表示正常使用,1表示进入回收站,2表示彻底删除
        changeStatus(shortUri, gid, ShortLink.ACTIVE, ShortLink.RECYCLED);
    }

    @Override
    @Transactional(readOnly = true)
    // 分页查询处于回收站中的短链接
    public ShortLinkPage pageRecycleBin(List<String> gids, int current, int size) {
        validatePage(current, size);
        if (gids == null || gids.isEmpty()) {
            return new ShortLinkPage(List.of(), 0);
        }
        gids.forEach(this::validateGid);
        long offset = ((long) current - 1) * size;
        long total = shortLinkMapper.selectCount(Wrappers.lambdaQuery(ShortLink.class)
                .in(ShortLink::getGid, gids)
                .eq(ShortLink::getStatus, ShortLink.RECYCLED));
        List<ShortLink> records = offset < total ? shortLinkMapper.findRecycleBinPage(gids, size, offset) : List.of();
        return new ShortLinkPage(records, total);
    }

    @Override
    // 从回收站中移出短链接,使其恢复使用
    public void recoverShortLink(String shortUri, String gid) {
        changeStatus(shortUri, gid, ShortLink.RECYCLED, ShortLink.ACTIVE);
    }

    @Override
    // 从回收站中删除短链接
    public void removeShortLink(String shortUri, String gid) {
        changeStatus(shortUri, gid, ShortLink.RECYCLED, ShortLink.DELETED);
    }

    private void changeStatus(String shortUri, String gid, int expectedStatus, int targetStatus) {
        validateShortUri(shortUri);
        validateGid(gid);
        // 放入回收站更改状态的时候也是用的跟跳转时候的同一把分布式锁
        redirectCache.withLock(shortUri, () -> {
            ShortLink link = shortLinkMapper.selectOne(Wrappers.lambdaQuery(ShortLink.class)
                    .select(ShortLink::getStatus)
                    .eq(ShortLink::getShortUri, shortUri)
                    .eq(ShortLink::getGid, gid));
            if (link == null) {
                throw new IllegalArgumentException("Short link not found in the group");
            }
            if (link.getStatus() == targetStatus) {
                return null;
            }
            if (link.getStatus() != expectedStatus) {
                throw new IllegalArgumentException("Short link is not in the required state");
            }
            // Cache misses take the same lock and refill from MySQL after the state change commits.
            redirectCache.invalidate(shortUri);
            int updated = shortLinkMapper.update(null, Wrappers.lambdaUpdate(ShortLink.class)
                    .eq(ShortLink::getShortUri, shortUri)
                    .eq(ShortLink::getGid, gid)
                    .eq(ShortLink::getStatus, expectedStatus)
                    .set(ShortLink::getStatus, targetStatus)
                    .setSql(targetStatus == ShortLink.RECYCLED, "recycled_at = CURRENT_TIMESTAMP(3)")
                    .set(targetStatus == ShortLink.ACTIVE, ShortLink::getRecycledAt, null));
            if (updated != 1) {
                throw new IllegalArgumentException("Short link is not in the required state");
            }
            return null;
        });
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

    private void validateShortUri(String shortUri) {
        if (shortUri == null || !SHORT_URI_PATTERN.matcher(shortUri).matches()) {
            throw new IllegalArgumentException("Invalid short code");
        }
    }

    private void validatePage(int current, int size) {
        if (current < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Current must be positive and size must be between 1 and 100");
        }
    }

    private int resolveCreatedType(Integer requestedType) {
        int createdType = requestedType == null ? 0 : requestedType;
        if (createdType != 0 && createdType != 1) {
            throw new IllegalArgumentException("Invalid creation type");
        }
        return createdType;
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
