package com.myshortlink.admin.common.result;

import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class Result<T> {
    private String code;
    private String message;
    private T data;
    private String requestId;

    public boolean isSuccess() {
        return "0".equals(code);
    }
}
