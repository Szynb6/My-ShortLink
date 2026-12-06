package com.myshortlink.project.service;

import com.myshortlink.project.dao.entity.ShortLink;
import com.myshortlink.project.dto.req.ShortLinkCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkUpdateReqDTO;

import java.net.URI;
import java.util.List;
import java.util.Optional;

public interface ShortLinkService {
    default ShortLink createShortLink(String originUrl, String gid) {
        ShortLinkCreateReqDTO request = new ShortLinkCreateReqDTO();
        request.setOriginUrl(originUrl);
        request.setGid(gid);
        return createShortLink(request);
    }

    ShortLink createShortLink(ShortLinkCreateReqDTO request);

    ShortLinkPage pageShortLinks(String gid, int current, int size, String orderTag);

    void updateShortLink(String shortUri, ShortLinkUpdateReqDTO request);

    Optional<URI> findRedirect(String shortUri);

    record ShortLinkPage(List<ShortLink> records, long total) {
    }
}
