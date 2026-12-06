package com.myshortlink.admin.dto.resp;

import lombok.Data;

@Data
public class UserActualRespDTO {
    private Long id;
    private String username;
    private String realName;
    private String phone;
    private String mail;
}
