package com.myshortlink.gateway.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GatewayErrorResult {

    private String code;
    private String message;
    private Object data;
    private String requestId;

    public boolean isSuccess() {
        return "0".equals(code);
    }
}
