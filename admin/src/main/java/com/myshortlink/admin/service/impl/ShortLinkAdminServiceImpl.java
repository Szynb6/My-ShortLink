package com.myshortlink.admin.service.impl;

import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.dto.req.RecycleBinRequest;
import com.myshortlink.admin.dto.req.ShortLinkBatchCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkCreateRequest;
import com.myshortlink.admin.dto.req.ShortLinkUpdateRequest;
import com.myshortlink.admin.dto.resp.ShortLinkBatchCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkCreateResponse;
import com.myshortlink.admin.dto.resp.ShortLinkPageResponse;
import com.myshortlink.admin.remote.ShortLinkManagementClient;
import com.myshortlink.admin.service.GroupService;
import com.myshortlink.admin.service.ShortLinkAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ShortLinkAdminServiceImpl implements ShortLinkAdminService {

    private final GroupService groupService;
    private final ShortLinkManagementClient projectClient;

    @Override
    public Result<ShortLinkCreateResponse> createShortLink(ShortLinkCreateRequest request) {
        String gid = groupService.requireOwnedGroup(request.gid());
        int createdType = request.createdType() == null ? 1 : request.createdType();
        return requireResult(projectClient.createShortLink(new ShortLinkCreateRequest(
                request.originUrl(), gid, request.domain(), createdType, request.validDateType(),
                request.validDate(), request.describe())));
    }

    @Override
    public Result<ShortLinkBatchCreateResponse> batchCreateShortLinks(ShortLinkBatchCreateRequest request) {
        String gid = groupService.requireOwnedGroup(request.gid());
        // createdType 表示创建类型,0表示直接通过api接口创建,1表示通过admin远程调用project的接口创建
        int createdType = request.createdType() == null ? 1 : request.createdType();
        return requireResult(projectClient.batchCreateShortLinks(new ShortLinkBatchCreateRequest(
                request.originUrls(), request.describes(), gid, request.domain(), createdType,
                request.validDateType(), request.validDate())));
    }

    @Override
    public Result<ShortLinkPageResponse> pageShortLinks(String gid, int current, int size, String orderTag) {
        return requireResult(projectClient.pageShortLinks(groupService.requireOwnedGroup(gid), current, size, orderTag));
    }

    @Override
    public Result<Void> updateShortLink(ShortLinkUpdateRequest request) {
        String originGid = groupService.requireOwnedGroup(request.originGid());
        String gid = groupService.requireOwnedGroup(request.gid());
        return requireResult(projectClient.updateShortLink(new ShortLinkUpdateRequest(
                request.shortUri(), request.fullShortUrl(), originGid, gid, request.originUrl(),
                request.validDateType(), request.validDate(), request.describe())));
    }

    @Override
    public Result<Void> recycleShortLink(RecycleBinRequest request) {
        return requireResult(projectClient.recycleShortLink(ownedRecycleBinRequest(request)));
    }

    @Override
    public Result<ShortLinkPageResponse> pageRecycleBin(int current, int size) {
        return requireResult(projectClient.pageRecycleBin(groupService.listOwnedGroupIds(), current, size));
    }

    @Override
    public Result<Void> recoverShortLink(RecycleBinRequest request) {
        return requireResult(projectClient.recoverShortLink(ownedRecycleBinRequest(request)));
    }

    @Override
    public Result<Void> removeShortLink(RecycleBinRequest request) {
        return requireResult(projectClient.removeShortLink(ownedRecycleBinRequest(request)));
    }

    private RecycleBinRequest ownedRecycleBinRequest(RecycleBinRequest request) {
        return new RecycleBinRequest(groupService.requireOwnedGroup(request.gid()), request.fullShortUrl(), request.shortUri());
    }

    private static <T> Result<T> requireResult(Result<T> result) {
        if (result == null) {
            throw new IllegalStateException("Project returned no result");
        }
        return result;
    }
}
