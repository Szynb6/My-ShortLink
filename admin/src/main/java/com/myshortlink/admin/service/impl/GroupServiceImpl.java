package com.myshortlink.admin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.myshortlink.admin.common.biz.user.UserContext;
import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.dao.entity.Group;
import com.myshortlink.admin.dao.mapper.GroupMapper;
import com.myshortlink.admin.dao.mapper.UserMapper;
import com.myshortlink.admin.dto.req.GroupSortRequest;
import com.myshortlink.admin.dto.resp.GroupResponse;
import com.myshortlink.admin.remote.ShortLinkGroupCountClient;
import com.myshortlink.admin.service.GroupService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class GroupServiceImpl implements GroupService {

    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int GID_LENGTH = 6;
    private static final int MAX_GID_ATTEMPTS = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GroupMapper groupMapper;
    private final UserMapper userMapper;
    private final ShortLinkGroupCountClient countClient;
    private final int maxGroups;

    public GroupServiceImpl(GroupMapper groupMapper, UserMapper userMapper, ShortLinkGroupCountClient countClient,
                            @Value("${short-link.group.max-num:20}") int maxGroups) {
        this.groupMapper = groupMapper;
        this.userMapper = userMapper;
        this.countClient = countClient;
        this.maxGroups = maxGroups;
    }

    @Override
    @Transactional
    public void saveGroup(String name) {
        saveGroup(requireUsername(), name);
    }

    @Override
    @Transactional
    public void saveGroup(String username, String name) {
        validateName(name);
        lockOwner(username);
        long groupCount = groupMapper.selectCount(Wrappers.lambdaQuery(Group.class)
                .eq(Group::getUsername, username)
                .eq(Group::getDelFlag, 0));
        // 用户允许创建的最多分组数量
        if (groupCount >= maxGroups) {
            throw new IllegalArgumentException("Maximum number of groups reached: " + maxGroups);
        }

        Group group = new Group();
        group.setName(name);
        group.setUsername(username);
        for (int attempt = 0; attempt < MAX_GID_ATTEMPTS; attempt++) {
            group.setGid(generateGid());
            try {
                groupMapper.insert(group);
                return;
            } catch (DuplicateKeyException exception) {
                if (attempt == MAX_GID_ATTEMPTS - 1) {
                    throw new IllegalStateException("Unable to generate a unique group ID", exception);
                }
            }
        }
    }

    @Override
    public List<GroupResponse> listGroups() {
        List<Group> groups = groupMapper.selectList(ownedActiveGroups(requireUsername())
                .orderByDesc(Group::getSortOrder, Group::getUpdateTime, Group::getId));
        if (groups.isEmpty()) {
            return List.of();
        }
        Result<Map<String, Long>> result = countClient.countByGids(groups.stream().map(Group::getGid).toList());
        if (result == null || !result.isSuccess() || result.getData() == null) {
            throw new IllegalStateException("Unable to load short link counts");
        }
        Map<String, Long> counts = result.getData();
        return groups.stream()
                .map(group -> new GroupResponse(group.getGid(), group.getName(), group.getSortOrder(),
                        counts.getOrDefault(group.getGid().toLowerCase(Locale.ROOT), 0L)))
                .toList();
    }

    @Override
    public void updateGroup(String gid, String name) {
        String username = requireUsername();
        validateGid(gid);
        validateName(name);
        updateActiveGroup(activeGroup(username, gid).set(Group::getName, name));
    }

    @Override
    public void deleteGroup(String gid) {
        String username = requireUsername();
        String canonicalGid = requireOwnedGroup(gid);
        Result<Long> result = countClient.countNonDeletedByGid(canonicalGid);
        if (result == null || !result.isSuccess() || result.getData() == null) {
            throw new IllegalStateException("Unable to verify group short links");
        }
        if (result.getData() > 0) {
            throw new IllegalArgumentException("Group still contains active or recycled short links");
        }
        // 删除gid的时候采用软删除,设置del_flag = 1
        updateActiveGroup(activeGroup(username, canonicalGid).set(Group::getDelFlag, 1));
    }

    @Override
    @Transactional
    public void sortGroups(List<GroupSortRequest> requestedOrder) {
        String username = requireUsername();
        Set<String> gids = new HashSet<>();
        for (GroupSortRequest group : requestedOrder) {
            if (group == null || group.sortOrder() == null) {
                throw new IllegalArgumentException("Group and sort order are required");
            }
            validateGid(group.gid());
            if (!gids.add(group.gid().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Duplicate group ID in sort request");
            }
        }
        if (requestedOrder.isEmpty()) {
            return;
        }
        lockOwner(username);
        for (GroupSortRequest group : requestedOrder) {
            updateActiveGroup(activeGroup(username, group.gid()).set(Group::getSortOrder, group.sortOrder()));
        }
    }

    @Override
    public List<String> listOwnedGroupIds() {
        return groupMapper.selectList(ownedActiveGroups(requireUsername()).select(Group::getGid))
                .stream().map(Group::getGid).toList();
    }

    @Override
    public String requireOwnedGroup(String gid) {
        String username = requireUsername();
        validateGid(gid);
        Group group = groupMapper.selectOne(ownedActiveGroups(username)
                .select(Group::getGid)
                .eq(Group::getGid, gid));
        if (group == null) {
            throw new IllegalArgumentException("Group not found");
        }
        return group.getGid();
    }

    private LambdaQueryWrapper<Group> ownedActiveGroups(String username) {
        return Wrappers.lambdaQuery(Group.class)
                .eq(Group::getUsername, username)
                .eq(Group::getDelFlag, 0);
    }

    private String requireUsername() {
        String username = UserContext.getUsername();
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("User context is missing");
        }
        return username;
    }

    private void lockOwner(String username) {
        if (userMapper.lockActiveUser(username) == null) {
            throw new IllegalArgumentException("User not found");
        }
    }

    private LambdaUpdateWrapper<Group> activeGroup(String username, String gid) {
        return Wrappers.lambdaUpdate(Group.class)
                .eq(Group::getUsername, username)
                .eq(Group::getGid, gid)
                .eq(Group::getDelFlag, 0);
    }

    private void updateActiveGroup(LambdaUpdateWrapper<Group> group) {
        if (groupMapper.update(group) == 0) {
            throw new IllegalArgumentException("Group not found");
        }
    }

    private static void validateName(String name) {
        if (name == null || name.isBlank() || name.codePointCount(0, name.length()) > 64) {
            throw new IllegalArgumentException("Group name must contain 1 to 64 characters");
        }
    }

    private static void validateGid(String gid) {
        if (gid == null || !gid.matches("[0-9A-Za-z]{1,32}")) {
            throw new IllegalArgumentException("Invalid group ID");
        }
    }

    private static String generateGid() {
        StringBuilder gid = new StringBuilder(GID_LENGTH);
        for (int index = 0; index < GID_LENGTH; index++) {
            gid.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return gid.toString();
    }
}
