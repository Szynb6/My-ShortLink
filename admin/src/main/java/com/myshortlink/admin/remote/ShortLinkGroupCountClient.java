package com.myshortlink.admin.remote;

import com.myshortlink.admin.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.Map;

@FeignClient(name = "short-link-project", url = "${short-link.project-uri}")
public interface ShortLinkGroupCountClient {

    @PostMapping(value = "/internal/groups/short-link-counts", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<Map<String, Long>> countByGids(@RequestBody List<String> gids);
}
