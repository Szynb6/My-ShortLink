package com.myshortlink.admin.common.result;

public final class Results {
    private Results() {
    }

    public static <T> Result<T> success(T data) {
        return new Result<T>().setCode("0").setData(data);
    }

    public static Result<Void> failure(String code, String message) {
        return new Result<Void>().setCode(code).setMessage(message);
    }
}
