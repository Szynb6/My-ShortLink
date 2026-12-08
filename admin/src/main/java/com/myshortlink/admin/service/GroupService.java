package com.myshortlink.admin.service;

import com.myshortlink.admin.dto.req.GroupSortRequest;
import com.myshortlink.admin.dto.resp.GroupResponse;

import java.util.List;

public interface GroupService {

    void saveGroup(String name);

    void saveGroup(String username, String name);

    List<GroupResponse> listGroups();
    List<String> listOwnedGroupIds();

    void updateGroup(String gid, String name);

    void deleteGroup(String gid);

    void sortGroups(List<GroupSortRequest> requestedOrder);

    String requireOwnedGroup(String gid);
}
