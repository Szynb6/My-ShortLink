package com.myshortlink.admin.controller;

import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.common.result.Results;
import com.myshortlink.admin.dto.req.GroupSaveRequest;
import com.myshortlink.admin.dto.req.GroupSortRequest;
import com.myshortlink.admin.dto.req.GroupUpdateRequest;
import com.myshortlink.admin.dto.resp.GroupResponse;
import com.myshortlink.admin.service.GroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/short-link/admin/v1/group")
@RequiredArgsConstructor
public class GroupController {

    private final GroupService groupService;

    /**
     * 为当前登录用户新增短链接分组。
     *
     * @param request 包含分组名称的请求体
     * @return 新增结果，成功时无响应数据
     */
    @PostMapping
    public Result<Void> saveGroup(@RequestBody GroupSaveRequest request) {
        groupService.saveGroup(request.name());
        return Results.success(null);
    }

    /**
     * 查询当前用户的有效分组，按排序值降序返回，并附带各分组的短链数量。
     *
     * @return 分组列表，包含分组标识、名称、排序值和短链数量
     */
    @GetMapping
    public Result<List<GroupResponse>> listGroups() {
        return Results.success(groupService.listGroups());
    }

    /**
     * 修改当前用户指定分组的名称。
     *
     * @param request 包含分组标识和新名称的请求体
     * @return 修改结果，成功时无响应数据
     */
    @PutMapping
    public Result<Void> updateGroup(@RequestBody GroupUpdateRequest request) {
        groupService.updateGroup(request.gid(), request.name());
        return Results.success(null);
    }

    /**
     * 逻辑删除当前用户的指定分组。
     *
     * @param gid 查询参数中的分组标识
     * @return 删除结果，成功时无响应数据
     */
    @DeleteMapping
    public Result<Void> deleteGroup(@RequestParam("gid") String gid) {
        groupService.deleteGroup(gid);
        return Results.success(null);
    }

    /**
     * 批量更新当前用户的分组排序值，任一项处理失败时回滚整批更新。
     *
     * @param requestedOrder 分组标识与新排序值的列表
     * @return 排序结果，成功时无响应数据
     */
    @PostMapping("/sort")
    public Result<Void> sortGroups(@RequestBody List<GroupSortRequest> requestedOrder) {
        groupService.sortGroups(requestedOrder);
        return Results.success(null);
    }
}
