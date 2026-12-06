package com.myshortlink.admin.service;

import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.dto.req.ShortLinkCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkUpdateRequest;
import com.myshortlink.admin.dto.resp.ShortLinkCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkPageResponse;

public interface ShortLinkAdminService {

    Result<ShortLinkCreateResponse> createShortLink(ShortLinkCreateRequest request);

    Result<ShortLinkPageResponse> pageShortLinks(String gid, int current, int size, String orderTag);

    Result<Void> updateShortLink(ShortLinkUpdateRequest request);
}
