package com.myshortlink.admin.service;

import com.myshortlink.admin.dto.req.UserLoginReqDTO;
import com.myshortlink.admin.dto.req.UserRegisterReqDTO;
import com.myshortlink.admin.dto.req.UserUpdateReqDTO;
import com.myshortlink.admin.dto.resp.UserActualRespDTO;
import com.myshortlink.admin.dto.resp.UserLoginRespDTO;
import com.myshortlink.admin.dto.resp.UserRespDTO;

public interface UserService {

    boolean hasUsername(String username);

    void register(UserRegisterReqDTO request);

    UserRespDTO getUserByUsername(String username);

    UserActualRespDTO getActualUserByUsername(String username);

    void update(UserUpdateReqDTO request);

    UserLoginRespDTO login(UserLoginReqDTO request);

    Boolean checkLogin(String username, String token);

    void logout(String username, String token);
}
