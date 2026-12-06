package com.myshortlink.project.dto.resp;

public record ShortLinkCreateRespDTO(String shortUri, String originUrl, String gid, String fullShortUrl) {
}
