package com.sdmu.kb.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 业务异常 —— 携带 HttpStatus + ErrorCode，GlobalExceptionHandler 自动映射。
 */
@Getter
public class BusinessException extends RuntimeException {

    private final HttpStatus status;
    private final ErrorCode errorCode;

    public BusinessException(String message) {
        super(message);
        this.status = HttpStatus.BAD_REQUEST;
        this.errorCode = ErrorCode.BAD_REQUEST;
    }

    public BusinessException(HttpStatus status, String message) {
        super(message);
        this.status = status;
        this.errorCode = map(status);
    }

    public BusinessException(ErrorCode code) {
        super(code.getDefaultMessage());
        this.status = map(code);
        this.errorCode = code;
    }

    public BusinessException(ErrorCode code, String message) {
        super(message);
        this.status = map(code);
        this.errorCode = code;
    }

    private static HttpStatus map(ErrorCode code) {
        return switch (code) {
            case UNAUTHORIZED, TOKEN_EXPIRED, LOGIN_FAILED, ACCOUNT_DISABLED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN, KB_ACCESS_DENIED, DOC_ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case NOT_FOUND, DOCUMENT_NOT_FOUND, SESSION_NOT_FOUND, CHUNK_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case QUOTA_EXCEEDED -> HttpStatus.TOO_MANY_REQUESTS;
            default -> HttpStatus.BAD_REQUEST;
        };
    }

    private static ErrorCode map(HttpStatus status) {
        return switch (status) {
            case UNAUTHORIZED -> ErrorCode.UNAUTHORIZED;
            case FORBIDDEN -> ErrorCode.FORBIDDEN;
            case NOT_FOUND -> ErrorCode.NOT_FOUND;
            default -> ErrorCode.BAD_REQUEST;
        };
    }
}
