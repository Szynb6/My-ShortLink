package com.myshortlink.admin.controller;

import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.dto.req.ShortLinkCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkUpdateRequest;
import com.myshortlink.admin.dto.resp.ShortLinkCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkPageResponse;
import com.myshortlink.admin.service.ShortLinkAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/short-link/admin/v1")
@RequiredArgsConstructor
public class ShortLinkController {

    private final ShortLinkAdminService shortLinkService;

    /** 在当前用户的分组中创建短链。 */
    @PostMapping("/create")
    public Result<ShortLinkCreateResponse> createShortLink(@RequestBody ShortLinkCreateRequest request) {
        return shortLinkService.createShortLink(request);
    }

    /** 按分组分页查询当前用户的短链。 */
    @GetMapping("/page")
    public Result<ShortLinkPageResponse> pageShortLinks(
            @RequestParam("gid") String gid,
            @RequestParam(value = "current", defaultValue = "1") int current,
            @RequestParam(value = "size", defaultValue = "10") int size,
            @RequestParam(value = "orderTag", required = false) String orderTag) {
        return shortLinkService.pageShortLinks(gid, current, size, orderTag);
    }

    /** 修改短链的原始 URL、分组、有效期和描述。 */
    @PostMapping("/update")
    public Result<Void> updateShortLink(@RequestBody ShortLinkUpdateRequest request) {
        return shortLinkService.updateShortLink(request);
    }
}
