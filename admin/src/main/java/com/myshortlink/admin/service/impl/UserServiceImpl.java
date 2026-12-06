package com.myshortlink.admin.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.myshortlink.admin.common.biz.user.UserContext;
import com.myshortlink.admin.dao.entity.User;
import com.myshortlink.admin.dao.mapper.UserMapper;
import com.myshortlink.admin.dto.req.UserLoginReqDTO;
import com.myshortlink.admin.dto.req.UserRegisterReqDTO;
import com.myshortlink.admin.dto.req.UserUpdateReqDTO;
import com.myshortlink.admin.dto.resp.UserActualRespDTO;
import com.myshortlink.admin.dto.resp.UserLoginRespDTO;
import com.myshortlink.admin.dto.resp.UserRespDTO;
import com.myshortlink.admin.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private static final String USER_LOGIN_KEY = "short-link:login:";
    private static final long LOGIN_TTL_MINUTES = 30L;

    private final UserMapper userMapper;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Override
    public boolean hasUsername(String username) {
        validateText(username, 256, "Username", true);
        return userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getUsername, username)) == 0;
    }

    @Override
    public void register(UserRegisterReqDTO request) {
        validateText(request.getUsername(), 256, "Username", true);
        validatePassword(request.getPassword());
        validateText(request.getRealName(), 256, "Real name", false);
        validateText(request.getPhone(), 128, "Phone", false);
        validateText(request.getMail(), 512, "Mail", false);

        User user = new User();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRealName(request.getRealName());
        user.setPhone(request.getPhone());
        user.setMail(request.getMail());
        try {
            if (userMapper.insert(user) != 1) {
                throw new IllegalStateException("User registration failed");
            }
        } catch (DuplicateKeyException exception) {
            throw new IllegalArgumentException("Username already exists", exception);
        }
    }

    @Override
    public UserRespDTO getUserByUsername(String username) {
        User user = findActiveUserByUsername(username);
        UserRespDTO response = new UserRespDTO();
        BeanUtils.copyProperties(user, response);
        return response;
    }

    @Override
    public UserActualRespDTO getActualUserByUsername(String username) {
        User user = findActiveUserByUsername(username);
        UserActualRespDTO response = new UserActualRespDTO();
        BeanUtils.copyProperties(user, response);
        return response;
    }

    @Override
    public void update(UserUpdateReqDTO request) {
        validateText(request.getUsername(), 256, "Username", true);
        if (!Objects.equals(request.getUsername(), UserContext.getUsername())) {
            throw new IllegalArgumentException("Current user does not match update target");
        }
        validateText(request.getRealName(), 256, "Real name", false);
        validateText(request.getPhone(), 128, "Phone", false);
        validateText(request.getMail(), 512, "Mail", false);

        User updateUser = new User();
        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            validatePassword(request.getPassword());
            updateUser.setPassword(passwordEncoder.encode(request.getPassword()));
        }
        updateUser.setRealName(request.getRealName());
        updateUser.setPhone(request.getPhone());
        updateUser.setMail(request.getMail());

        LambdaUpdateWrapper<User> updateWrapper = Wrappers.lambdaUpdate(User.class)
                .eq(User::getUsername, request.getUsername())
                .eq(User::getDelFlag, 0);
        if (userMapper.update(updateUser, updateWrapper) == 0) {
            throw new IllegalArgumentException("User not found");
        }
    }

    @Override
    public UserLoginRespDTO login(UserLoginReqDTO request) {
        validateText(request.getUsername(), 256, "Username", true);
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new IllegalArgumentException("Password is invalid");
        }
        // 根据用户名查出数据库中的用户信息
        User user = userMapper.selectOne(Wrappers.<User>lambdaQuery()
                .eq(User::getUsername, request.getUsername())
                .eq(User::getDelFlag, 0));
        // 使用相同的盐加密请求中的密码然后与数据库中已经加密的密码进行比较(不可逆加密)
        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new IllegalArgumentException("Invalid username or password");
        }

        String loginKey = USER_LOGIN_KEY + request.getUsername();
        Map<Object, Object> existingLogins = stringRedisTemplate.opsForHash().entries(loginKey);
        if (existingLogins != null && !existingLogins.isEmpty()) {
            // 如果redis中已经存在用户的登陆信息就进行刷新,30min的过期时间
            stringRedisTemplate.expire(loginKey, LOGIN_TTL_MINUTES, TimeUnit.MINUTES);
            String existingToken = existingLogins.keySet().stream()
                    .findFirst()
                    .map(Object::toString)
                    .orElseThrow(() -> new IllegalStateException("User login state invalid"));
            return new UserLoginRespDTO(existingToken);
        }
        // 首次登陆生成token返回给前端,前端保存token下次请求的时候携带token
        String token = UUID.randomUUID().toString();
        Map<String, Object> sessionUser = new LinkedHashMap<>();
        sessionUser.put("id", user.getId());
        sessionUser.put("username", user.getUsername());
        sessionUser.put("realName", user.getRealName());
        stringRedisTemplate.opsForHash().put(loginKey, token, objectMapper.writeValueAsString(sessionUser));
        stringRedisTemplate.expire(loginKey, LOGIN_TTL_MINUTES, TimeUnit.MINUTES);
        return new UserLoginRespDTO(token);
    }

    @Override
    public Boolean checkLogin(String username, String token) {
        // 传入的username或者token为空
        if (username == null || username.isBlank() || token == null || token.isBlank()) {
            return false;
        }
        return stringRedisTemplate.opsForHash().get(USER_LOGIN_KEY + username, token) != null;
    }

    @Override
    public void logout(String username, String token) {
        // 用户必须先登录才可以登出
        if (Boolean.TRUE.equals(checkLogin(username, token))) {
            stringRedisTemplate.delete(USER_LOGIN_KEY + username);
            return;
        }
        throw new IllegalArgumentException("User token does not exist or user is not logged in");
    }

    private User findActiveUserByUsername(String username) {
        validateText(username, 256, "Username", true);
        User user = userMapper.selectOne(Wrappers.<User>lambdaQuery()
                .eq(User::getUsername, username)
                .eq(User::getDelFlag, 0));
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        return user;
    }

    private void validatePassword(String password) {
        if (password == null || password.isBlank()
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must be non-blank and at most 72 UTF-8 bytes");
        }
    }

    private void validateText(String value, int maxLength, String field, boolean required) {
        if ((required && (value == null || value.isBlank()))
                || (value != null && value.codePointCount(0, value.length()) > maxLength)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }
}
