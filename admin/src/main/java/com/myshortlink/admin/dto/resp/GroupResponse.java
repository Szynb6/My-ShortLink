package com.myshortlink.admin.dto.resp;

public record GroupResponse(String gid, String name, int sortOrder, long shortLinkCount) {
}
