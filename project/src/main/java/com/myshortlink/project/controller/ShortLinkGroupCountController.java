package com.myshortlink.project.controller;

import com.myshortlink.project.common.result.Result;
import com.myshortlink.project.common.result.Results;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import lombok.RequiredArgsConstructor;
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
}
