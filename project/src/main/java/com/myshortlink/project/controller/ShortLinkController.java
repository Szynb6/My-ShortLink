package com.myshortlink.project.controller;

import com.myshortlink.project.common.result.Result;
import com.myshortlink.project.common.result.Results;
import com.myshortlink.project.dao.entity.ShortLink;
import com.myshortlink.project.dto.req.RecycleBinRequest;
import com.myshortlink.project.dto.req.ShortLinkBatchCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkUpdateReqDTO;
import com.myshortlink.project.dto.resp.ShortLinkBatchCreateRespDTO;
import com.myshortlink.project.dto.resp.ShortLinkCreateRespDTO;
import com.myshortlink.project.dto.resp.ShortLinkPageRespDTO;
import com.myshortlink.project.service.ShortLinkService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.util.List;

@RestController
public class ShortLinkController {

    private static final String NOT_FOUND_PATH = "/page/notfound";

    private final ShortLinkService shortLinkService;
    private final String publicBaseUrl;
    private final String publicAddress;

    public ShortLinkController(ShortLinkService shortLinkService,
                               @Value("${short-link.public-base-url}") String publicBaseUrl) {
        this.shortLinkService = shortLinkService;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
        this.publicAddress = this.publicBaseUrl.replaceFirst("(?i)^https?://", "");
    }

    @PostMapping("/api/short-link/v1/create")
    public Result<ShortLinkCreateRespDTO> createShortLink(@RequestBody ShortLinkCreateReqDTO request) {
        ShortLink link = shortLinkService.createShortLink(request);
        return Results.success(new ShortLinkCreateRespDTO(
                link.getShortUri(), link.getOriginUrl(), link.getGid(), fullShortUrl(link.getShortUri())));
    }

    /** 在同一分组内批量创建短链，并返回每一条失败的位置和原因。 */
    @PostMapping("/internal/short-links/create/batch")
    public Result<ShortLinkBatchCreateRespDTO> batchCreateShortLinks(@RequestBody ShortLinkBatchCreateReqDTO request) {
        ShortLinkService.ShortLinkBatch batch = shortLinkService.batchCreateShortLinks(request);
        List<ShortLinkBatchCreateRespDTO.Link> links = batch.links().stream()
                .map(link -> new ShortLinkBatchCreateRespDTO.Link(
                        link.getDescription(), fullShortUrl(link.getShortUri()), link.getOriginUrl()))
                .toList();
        return Results.success(new ShortLinkBatchCreateRespDTO(links.size(), links, batch.failures()));
    }

    @GetMapping("/{shortUri:[0-9A-Za-z]+}")
    public void restoreUrl(@PathVariable("shortUri") String shortUri, HttpServletResponse response) throws IOException {
        String destination = shortLinkService.findRedirect(shortUri)
                .map(URI::toASCIIString)
                .orElse(NOT_FOUND_PATH);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.sendRedirect(destination);
    }

    @GetMapping(value = NOT_FOUND_PATH, produces = MediaType.TEXT_HTML_VALUE)
    public Resource notFoundPage() {
        return new ClassPathResource("pages/short-link-notfound.html");
    }

    @GetMapping("/internal/short-links/page")
    public Result<ShortLinkPageRespDTO> pageShortLinks(
            @RequestParam("gid") String gid,
            @RequestParam(value = "current", defaultValue = "1") int current,
            @RequestParam(value = "size", defaultValue = "10") int size,
            @RequestParam(value = "orderTag", required = false) String orderTag) {
        return pageResponse(shortLinkService.pageShortLinks(gid, current, size, orderTag), current, size);
    }

    @PutMapping("/internal/short-links/update")
    public Result<Void> updateShortLink(@RequestBody ShortLinkUpdateReqDTO request) {
        shortLinkService.updateShortLink(resolveShortUri(request.fullShortUrl(), request.shortUri()), request);
        return Results.success(null);
    }

    /** 停用短链并移入回收站。 */
    @PostMapping("/internal/short-links/recycle-bin/save")
    public Result<Void> recycleShortLink(@RequestBody RecycleBinRequest request) {
        shortLinkService.recycleShortLink(resolveShortUri(request.fullShortUrl(), request.shortUri()), request.gid());
        return Results.success(null);
    }

    /** 分页查询指定分组的回收站短链。 */
    @GetMapping("/internal/short-links/recycle-bin/page")
    public Result<ShortLinkPageRespDTO> pageRecycleBin(
            @RequestParam(value = "gidList", required = false) List<String> gids,
            @RequestParam(value = "current", defaultValue = "1") int current,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        return pageResponse(shortLinkService.pageRecycleBin(gids, current, size), current, size);
    }

    /** 恢复回收站短链，保留原业务有效期。 */
    @PostMapping("/internal/short-links/recycle-bin/recover")
    public Result<Void> recoverShortLink(@RequestBody RecycleBinRequest request) {
        shortLinkService.recoverShortLink(resolveShortUri(request.fullShortUrl(), request.shortUri()), request.gid());
        return Results.success(null);
    }

    /** 将回收站短链标记为已删除。 */
    @PostMapping("/internal/short-links/recycle-bin/remove")
    public Result<Void> removeShortLink(@RequestBody RecycleBinRequest request) {
        shortLinkService.removeShortLink(resolveShortUri(request.fullShortUrl(), request.shortUri()), request.gid());
        return Results.success(null);
    }

    private Result<ShortLinkPageRespDTO> pageResponse(ShortLinkService.ShortLinkPage page, int current, int size) {
        long pages = page.total() / size + (page.total() % size == 0 ? 0 : 1);
        return Results.success(new ShortLinkPageRespDTO(
                page.records().stream().map(this::pageItem).toList(), page.total(), current, size, pages));
    }

    private ShortLinkPageRespDTO.Item pageItem(ShortLink link) {
        return new ShortLinkPageRespDTO.Item(link.getId(), publicBaseUrl, link.getShortUri(), fullShortUrl(link.getShortUri()),
                link.getOriginUrl(), link.getGid(), link.getCreatedType(), link.getValidDateType(), link.getValidDate(),
                link.getCreatedAt(), link.getDescription());
    }

    private String resolveShortUri(String fullShortUrl, String requestedShortUri) {
        if (fullShortUrl == null) {
            if (requestedShortUri == null) {
                throw new IllegalArgumentException("Short code or full short URL is required");
            }
            return requestedShortUri;
        }

        String address = fullShortUrl.replaceFirst("(?i)^https?://", "");
        if (!address.startsWith(publicAddress + "/")) {
            throw new IllegalArgumentException("Short link does not match the configured public address");
        }
        String shortUri = address.substring(publicAddress.length() + 1);
        if (requestedShortUri != null && !requestedShortUri.equals(shortUri)) {
            throw new IllegalArgumentException("Short code does not match the full short URL");
        }
        return shortUri;
    }

    private String fullShortUrl(String shortUri) {
        return publicBaseUrl + "/" + shortUri;
    }
}
