package com.myshortlink.project.common.result;

public final class Results {

    private Results() {
    }

    public static <T> Result<T> success(T data) {
        return new Result<T>().setCode(Result.SUCCESS_CODE).setData(data);
    }

    public static Result<Void> failure(String code, String message) {
        return new Result<Void>().setCode(code).setMessage(message);
    }
}
