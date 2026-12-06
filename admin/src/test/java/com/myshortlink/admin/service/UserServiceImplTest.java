package com.myshortlink.admin.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.myshortlink.admin.common.biz.user.UserContext;
import com.myshortlink.admin.common.biz.user.UserInfoDTO;
import com.myshortlink.admin.dao.entity.User;
import com.myshortlink.admin.dao.mapper.UserMapper;
import com.myshortlink.admin.dto.req.UserLoginReqDTO;
import com.myshortlink.admin.dto.req.UserUpdateReqDTO;
import com.myshortlink.admin.dto.resp.UserActualRespDTO;
import com.myshortlink.admin.dto.resp.UserLoginRespDTO;
import com.myshortlink.admin.dto.resp.UserRespDTO;
import com.myshortlink.admin.service.impl.UserServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class UserServiceImplTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final UserServiceImpl userService = new UserServiceImpl(userMapper, stringRedisTemplate, objectMapper);

    @BeforeAll
    static void initMybatisPlusTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
    }

    @Test
    void loginVerifiesBCryptAndStoresSessionInRedis() {
        User user = activeUser();
        when(userMapper.selectOne(any())).thenReturn(user);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("short-link:login:alice")).thenReturn(Map.of());

        UserLoginReqDTO req = new UserLoginReqDTO();
        req.setUsername("alice");
        req.setPassword("secret123");

        UserLoginRespDTO resp = userService.login(req);

        assertThat(resp.getToken()).isNotBlank();
        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(hashOperations).put(eq("short-link:login:alice"), eq(resp.getToken()), jsonCaptor.capture());
        assertThat(jsonCaptor.getValue())
                .contains("\"id\":1")
                .contains("\"realName\":\"Alice\"")
                .doesNotContain("secret123")
                .doesNotContain("$2a$");
        verify(stringRedisTemplate).expire("short-link:login:alice", 30L, TimeUnit.MINUTES);
    }

    @Test
    void loginReusesExistingTokenAndRefreshesTtl() {
        User user = activeUser();
        when(userMapper.selectOne(any())).thenReturn(user);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("short-link:login:alice")).thenReturn(Map.of("existing-token", "{}"));

        UserLoginReqDTO req = new UserLoginReqDTO();
        req.setUsername("alice");
        req.setPassword("secret123");

        UserLoginRespDTO resp = userService.login(req);

        assertThat(resp.getToken()).isEqualTo("existing-token");
        verify(hashOperations, never()).put(any(), any(), any());
        verify(stringRedisTemplate).expire("short-link:login:alice", 30L, TimeUnit.MINUTES);
    }

    @Test
    void loginRejectsWrongPassword() {
        when(userMapper.selectOne(any())).thenReturn(activeUser());

        UserLoginReqDTO req = new UserLoginReqDTO();
        req.setUsername("alice");
        req.setPassword("wrong-password");

        assertThatThrownBy(() -> userService.login(req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid username or password");
        verifyNoInteractions(stringRedisTemplate);
    }

    @Test
    void checkLoginAndLogoutInteractWithRedis() {
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get("short-link:login:alice", "tok-1")).thenReturn("{\"id\":1}");
        when(hashOperations.get("short-link:login:alice", "missing")).thenReturn(null);

        assertThat(userService.checkLogin("alice", "tok-1")).isTrue();
        assertThat(userService.checkLogin("alice", "missing")).isFalse();

        userService.logout("alice", "tok-1");
        verify(stringRedisTemplate).delete("short-link:login:alice");

        assertThatThrownBy(() -> userService.logout("alice", "missing"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void queryUserMasksPhoneOnlyOnDesensitizedEndpoint() {
        when(userMapper.selectOne(any())).thenReturn(activeUser());

        UserRespDTO masked = userService.getUserByUsername("alice");
        UserActualRespDTO actual = userService.getActualUserByUsername("alice");

        String maskedJson = objectMapper.writeValueAsString(masked);
        String actualJson = objectMapper.writeValueAsString(actual);

        assertThat(maskedJson).contains("\"phone\":\"138****5678\"");
        assertThat(actualJson).contains("\"phone\":\"13812345678\"");
    }

    @Test
    void updateEncodesNewPasswordWithBCrypt() {
        when(userMapper.update(any(User.class), any())).thenReturn(1);
        UserContext.setUser(new UserInfoDTO("1", "alice", "Alice"));
        try {
            UserUpdateReqDTO req = new UserUpdateReqDTO();
            req.setUsername("alice");
            req.setPassword("newSecret");
            req.setRealName("Alice Updated");
            req.setPhone("13900001111");
            req.setMail("alice@example.com");

            userService.update(req);

            ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
            verify(userMapper).update(userCaptor.capture(), any());
            User updated = userCaptor.getValue();
            assertThat(updated.getRealName()).isEqualTo("Alice Updated");
            assertThat(updated.getPassword()).isNotEqualTo("newSecret");
            assertThat(new BCryptPasswordEncoder().matches("newSecret", updated.getPassword())).isTrue();
        } finally {
            UserContext.removeUser();
        }
    }

    @Test
    void updateRejectsMismatchedCurrentUser() {
        UserContext.setUser(new UserInfoDTO("2", "bob", "Bob"));
        try {
            UserUpdateReqDTO req = new UserUpdateReqDTO();
            req.setUsername("alice");
            assertThatThrownBy(() -> userService.update(req))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Current user does not match update target");
            verifyNoInteractions(userMapper);
        } finally {
            UserContext.removeUser();
        }
    }

    private User activeUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("alice");
        user.setPassword(new BCryptPasswordEncoder().encode("secret123"));
        user.setRealName("Alice");
        user.setPhone("13812345678");
        user.setMail("alice@example.com");
        user.setDelFlag(0);
        return user;
    }
}
