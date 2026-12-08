package com.myshortlink.admin.controller;

import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.dto.req.RecycleBinRequest;
import com.myshortlink.admin.dto.req.ShortLinkBatchCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkUpdateRequest;
import com.myshortlink.admin.dto.resp.ShortLinkBatchCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkPageResponse;
import com.myshortlink.admin.service.ShortLinkAdminService;
import com.myshortlink.admin.toolkit.ShortLinkBatchExcel;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
@RequestMapping("/api/short-link/admin/v1")
@RequiredArgsConstructor
public class ShortLinkController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ShortLinkAdminService shortLinkService;

    /** 在当前用户的分组中创建短链。 */
    @PostMapping("/create")
    public Result<ShortLinkCreateResponse> createShortLink(@RequestBody ShortLinkCreateRequest request) {
        return shortLinkService.createShortLink(request);
    }

    /** 批量创建短链并下载 Excel 结果。 */
    @PostMapping("/create/batch")
    public ResponseEntity<?> batchCreateShortLinks(@RequestBody ShortLinkBatchCreateRequest request) throws IOException {
        Result<ShortLinkBatchCreateResponse> result = shortLinkService.batchCreateShortLinks(request);
        if (!result.isSuccess()) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(result);
        }
        byte[] workbook = ShortLinkBatchExcel.write(result.getData());
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment;filename*=utf-8''short-links.xlsx")
                .body(workbook);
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
    @PutMapping("/update")
    public Result<Void> updateShortLink(@RequestBody ShortLinkUpdateRequest request) {
        return shortLinkService.updateShortLink(request);
    }

    /** 停用当前用户分组下的短链并移入回收站。 */
    @PostMapping("/recycle-bin/save")
    public Result<Void> recycleShortLink(@RequestBody RecycleBinRequest request) {
        return shortLinkService.recycleShortLink(request);
    }

    /** 分页查询当前用户所有有效分组下的回收站短链。 */
    @GetMapping("/recycle-bin/page")
    public Result<ShortLinkPageResponse> pageRecycleBin(
            @RequestParam(value = "current", defaultValue = "1") int current,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        return shortLinkService.pageRecycleBin(current, size);
    }

    /** 恢复当前用户分组下的回收站短链。 */
    @PostMapping("/recycle-bin/recover")
    public Result<Void> recoverShortLink(@RequestBody RecycleBinRequest request) {
        return shortLinkService.recoverShortLink(request);
    }

    /** 彻底删除当前用户分组下的回收站短链。 */
    @PostMapping("/recycle-bin/remove")
    public Result<Void> removeShortLink(@RequestBody RecycleBinRequest request) {
        return shortLinkService.removeShortLink(request);
    }
}
