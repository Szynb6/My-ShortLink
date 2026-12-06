package com.myshortlink.admin.dto.resp;

import com.myshortlink.admin.common.serialize.PhoneDesensitizationSerializer;
import lombok.Data;
import tools.jackson.databind.annotation.JsonSerialize;

@Data
public class UserRespDTO {
    private Long id;
    private String username;
    private String realName;
    // Jackson的手机号脱敏处理
    @JsonSerialize(using = PhoneDesensitizationSerializer.class)
    private String phone;
    private String mail;
}
