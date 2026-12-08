package com.myshortlink.admin.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.myshortlink.admin.common.biz.user.UserContext;
import com.myshortlink.admin.common.biz.user.UserInfoDTO;
import com.myshortlink.admin.common.result.Result;
import com.myshortlink.admin.common.result.Results;
import com.myshortlink.admin.dao.entity.Group;
import com.myshortlink.admin.dao.mapper.GroupMapper;
import com.myshortlink.admin.dao.mapper.UserMapper;
import com.myshortlink.admin.remote.ShortLinkGroupCountClient;
import com.myshortlink.admin.service.impl.GroupServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GroupServiceImplTest {

    private final GroupMapper groupMapper = mock(GroupMapper.class);
    private final UserMapper userMapper = mock(UserMapper.class);
    private final ShortLinkGroupCountClient countClient = mock(ShortLinkGroupCountClient.class);
    private final GroupServiceImpl groupService = new GroupServiceImpl(groupMapper, userMapper, countClient, 20);

    @BeforeAll
    static void initMybatisPlusTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Group.class);
    }

    @BeforeEach
    void setUserContext() {
        UserContext.setUser(new UserInfoDTO("1", "alice", "Alice"));
    }

    @AfterEach
    void clearUserContext() {
        UserContext.removeUser();
    }

    @Test
    void deletesEmptyOwnedGroup() {
        Group owned = new Group();
        owned.setGid("Ab1234");
        when(groupMapper.selectOne(any())).thenReturn(owned);
        when(countClient.countNonDeletedByGid("Ab1234")).thenReturn(Results.success(0L));
        when(groupMapper.update(any())).thenReturn(1);

        groupService.deleteGroup("Ab1234");

        verify(countClient).countNonDeletedByGid("Ab1234");
        verify(groupMapper).update(any());
    }

    @Test
    void rejectsDeleteWhenGroupStillHasNonDeletedShortLinks() {
        Group owned = new Group();
        owned.setGid("Ab1234");
        when(groupMapper.selectOne(any())).thenReturn(owned);
        when(countClient.countNonDeletedByGid("Ab1234")).thenReturn(Results.success(2L));

        assertThatThrownBy(() -> groupService.deleteGroup("Ab1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Group still contains active or recycled short links");

        verify(groupMapper, never()).update(any());
    }

    @Test
    void rejectsDeleteWhenGroupNotOwnedOrMissing() {
        when(groupMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> groupService.deleteGroup("Ab1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Group not found");

        verifyNoInteractions(countClient);
        verify(groupMapper, never()).update(any());
    }

    @Test
    void failsWhenProjectCountCheckFails() {
        Group owned = new Group();
        owned.setGid("Ab1234");
        when(groupMapper.selectOne(any())).thenReturn(owned);
        when(countClient.countNonDeletedByGid("Ab1234"))
                .thenReturn(new Result<Long>().setCode("B000001").setMessage("error"));

        assertThatThrownBy(() -> groupService.deleteGroup("Ab1234"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify group short links");

        verify(groupMapper, never()).update(any());
    }
}
