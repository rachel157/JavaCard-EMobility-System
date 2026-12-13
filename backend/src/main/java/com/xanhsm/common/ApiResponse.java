package com.xanhsm.common;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

public class ApiResponse<T> {

    private final boolean ok;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final T data;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String error;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Map<String, String> fieldErrors;

    private ApiResponse(boolean ok, T data, String error, Map<String, String> fieldErrors) {
        this.ok = ok;
        this.data = data;
        this.error = error;
        this.fieldErrors = fieldErrors;
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null);
    }

    public static <T> ApiResponse<T> error(String error) {
        return new ApiResponse<>(false, null, error, null);
    }

    public static <T> ApiResponse<T> fieldError(String error, Map<String, String> fieldErrors) {
        return new ApiResponse<>(false, null, error, fieldErrors);
    }

    public boolean isOk() {
        return ok;
    }

    public T getData() {
        return data;
    }

    public String getError() {
        return error;
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
