package com.myshortlink.admin.dto.resp;

public record ShortLinkCreateResponse(String shortUri, String originUrl, String gid, String fullShortUrl) {
}
