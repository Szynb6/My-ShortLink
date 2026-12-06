package com.myshortlink.admin.dto.req;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record ShortLinkCreateRequest(
        String originUrl,
        String gid,
        String domain,
        Integer createdType,
        Integer validDateType,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime validDate,
        String describe
) {
}
