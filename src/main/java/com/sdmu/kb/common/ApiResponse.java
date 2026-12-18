package com.sdmu.kb.common;

/**
 * 统一接口响应体（带 errorCode）。
 * 格式：
 *   成功：{ success: true,  message: "ok",    code: 0,   data: {...} }
 *   失败：{ success: false, message: "...",    code: 501, data: null }
 */
public record ApiResponse<T>(boolean success, String message, int code, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, ErrorCode.OK.getDefaultMessage(), ErrorCode.OK.getCode(), data);
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, message, ErrorCode.OK.getCode(), data);
    }

    public static <T> ApiResponse<T> fail(String message) {
        return new ApiResponse<>(false, message, ErrorCode.INTERNAL_ERROR.getCode(), null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode code) {
        return new ApiResponse<>(false, code.getDefaultMessage(), code.getCode(), null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode code, String message) {
        return new ApiResponse<>(false, message, code.getCode(), null);
    }
}
