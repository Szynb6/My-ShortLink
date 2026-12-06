package com.myshortlink.project.dto.req;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record ShortLinkUpdateReqDTO(
        String shortUri,
        String fullShortUrl,
        String originGid,
        String gid,
        String originUrl,
        Integer validDateType,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime validDate,
        String describe
) {
}
