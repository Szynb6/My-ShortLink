package com.myshortlink.project.dto.resp;

import java.util.List;

public record ShortLinkBatchCreateRespDTO(int total, List<Link> baseLinkInfos, List<Failure> failures) {

    public record Link(String describe, String fullShortUrl, String originUrl) {
    }

    public record Failure(int index, String message) {
    }
}
