package com.myshortlink.project.service;

import com.myshortlink.project.dao.entity.ShortLink;
import com.myshortlink.project.dto.req.ShortLinkBatchCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkCreateReqDTO;
import com.myshortlink.project.dto.req.ShortLinkUpdateReqDTO;
import com.myshortlink.project.dto.resp.ShortLinkBatchCreateRespDTO;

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

    ShortLinkBatch batchCreateShortLinks(ShortLinkBatchCreateReqDTO request);

    ShortLinkPage pageShortLinks(String gid, int current, int size, String orderTag);

    void updateShortLink(String shortUri, ShortLinkUpdateReqDTO request);

    void recycleShortLink(String shortUri, String gid);

    ShortLinkPage pageRecycleBin(List<String> gids, int current, int size);

    void recoverShortLink(String shortUri, String gid);

    void removeShortLink(String shortUri, String gid);

    Optional<URI> findRedirect(String shortUri);

    record ShortLinkBatch(List<ShortLink> links, List<ShortLinkBatchCreateRespDTO.Failure> failures) {
    }

    record ShortLinkPage(List<ShortLink> records, long total) {
    }
}
