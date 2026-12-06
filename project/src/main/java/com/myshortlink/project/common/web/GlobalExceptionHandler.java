package com.myshortlink.project.common.web;

import com.myshortlink.project.common.result.Result;
import com.myshortlink.project.common.result.Results;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public Result<Void> invalidInput(IllegalArgumentException exception) {
        return Results.failure("A000001", exception.getMessage());
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
                                                              HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.is4xxClientError()) {
            return ResponseEntity.ok(Results.failure("A000001", "Invalid request"));
        }
        log.error("Request failed", exception);
        return ResponseEntity.ok(Results.failure("B000001", "Internal server error"));
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> serverError(Exception exception) {
        log.error("Request failed", exception);
        return Results.failure("B000001", "Internal server error");
    }
}
