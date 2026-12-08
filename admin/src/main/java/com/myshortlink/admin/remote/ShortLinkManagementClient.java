package com.myshortlink.admin.remote;

import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.dto.req.RecycleBinRequest;
import com.myshortlink.admin.dto.req.ShortLinkBatchCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkUpdateRequest;
import com.myshortlink.admin.dto.resp.ShortLinkBatchCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkPageResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@FeignClient(name = "short-link-project", contextId = "short-link-management", url = "${short-link.project-uri}")
public interface ShortLinkManagementClient {

    @PostMapping(value = "/api/short-link/v1/create", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<ShortLinkCreateResponse> createShortLink(@RequestBody ShortLinkCreateRequest request);

    @PostMapping(value = "/internal/short-links/create/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<ShortLinkBatchCreateResponse> batchCreateShortLinks(@RequestBody ShortLinkBatchCreateRequest request);

    @GetMapping("/internal/short-links/page")
    Result<ShortLinkPageResponse> pageShortLinks(@RequestParam("gid") String gid,
                                                @RequestParam("current") int current,
                                                @RequestParam("size") int size,
                                                @RequestParam("orderTag") String orderTag);

    @PutMapping(value = "/internal/short-links/update", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<Void> updateShortLink(@RequestBody ShortLinkUpdateRequest request);

    @PostMapping(value = "/internal/short-links/recycle-bin/save", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<Void> recycleShortLink(@RequestBody RecycleBinRequest request);

    @GetMapping("/internal/short-links/recycle-bin/page")
    Result<ShortLinkPageResponse> pageRecycleBin(@RequestParam("gidList") List<String> gids,
                                                @RequestParam("current") int current,
                                                @RequestParam("size") int size);

    @PostMapping(value = "/internal/short-links/recycle-bin/recover", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<Void> recoverShortLink(@RequestBody RecycleBinRequest request);

    @PostMapping(value = "/internal/short-links/recycle-bin/remove", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<Void> removeShortLink(@RequestBody RecycleBinRequest request);
}
