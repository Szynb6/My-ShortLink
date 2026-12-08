package com.myshortlink.project.controller;

import com.myshortlink.project.common.result.Result;
import com.myshortlink.project.common.result.Results;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ShortLinkGroupCountController {

    private final ShortLinkMapper shortLinkMapper;

    @PostMapping("/internal/groups/short-link-counts")
    public Result<Map<String, Long>> countByGids(@RequestBody List<String> gids) {
        return Results.success(shortLinkMapper.countByGids(gids));
    }

    @GetMapping("/internal/groups/{gid}/non-deleted-count")
    public Result<Long> countNonDeletedByGid(@PathVariable("gid") String gid) {
        if (gid == null || !gid.matches("[0-9A-Za-z]{1,32}")) {
            throw new IllegalArgumentException("Invalid group ID");
        }
        return Results.success(shortLinkMapper.countNonDeletedByGid(gid));
    }
}
