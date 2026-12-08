package com.myshortlink.admin.service;

import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.dto.req.RecycleBinRequest;
import com.myshortlink.admin.dto.req.ShortLinkBatchCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkUpdateRequest;
import com.myshortlink.admin.dto.resp.ShortLinkBatchCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkPageResponse;

public interface ShortLinkAdminService {

    Result<ShortLinkCreateResponse> createShortLink(ShortLinkCreateRequest request);

    Result<ShortLinkBatchCreateResponse> batchCreateShortLinks(ShortLinkBatchCreateRequest request);

    Result<ShortLinkPageResponse> pageShortLinks(String gid, int current, int size, String orderTag);

    Result<Void> updateShortLink(ShortLinkUpdateRequest request);

    Result<Void> recycleShortLink(RecycleBinRequest request);

    Result<ShortLinkPageResponse> pageRecycleBin(int current, int size);

    Result<Void> recoverShortLink(RecycleBinRequest request);

    Result<Void> removeShortLink(RecycleBinRequest request);
}
