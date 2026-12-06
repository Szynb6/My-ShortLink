package com.myshortlink.project.dto.resp;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;

public record ShortLinkPageRespDTO(List<Item> records, long total, int current, int size, long pages) {

    public record Item(
            Long id,
            String domain,
            String shortUri,
            String fullShortUrl,
            String originUrl,
            String gid,
            Integer createdType,
            Integer validDateType,
            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime validDate,
            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createTime,
            String describe
    ) {
    }
}
