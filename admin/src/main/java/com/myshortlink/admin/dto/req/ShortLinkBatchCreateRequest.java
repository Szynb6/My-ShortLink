package com.myshortlink.admin.dto.req;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;

public record ShortLinkBatchCreateRequest(
        List<String> originUrls,
        List<String> describes,
        String gid,
        String domain,
        Integer createdType,
        Integer validDateType,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime validDate
) {
}
