package com.sdmu.kb.common;

import lombok.Getter;

/**
 * 统一错误码。ApiResponse.fail() / GlobalExceptionHandler 都用它。
 * 格式：3 位数字 —— 前 1 位 = 模块，后 2 位 = 具体错误。
 */
@Getter
public enum ErrorCode {

    OK(0, "ok"),

    // ===== 1xx 参数 & 验证 =====
    BAD_REQUEST(100, "请求参数错误"),
    VALIDATION_FAILED(101, "数据校验失败"),
    INVALID_FILE_TYPE(102, "不支持的文件类型"),
    FILE_TOO_LARGE(103, "文件大小超出限制"),
    EMPTY_CONTENT(104, "内容为空"),

    // ===== 2xx 认证 =====
    UNAUTHORIZED(200, "未登录"),
    LOGIN_FAILED(201, "用户名或密码错误"),
    TOKEN_EXPIRED(202, "登录态已过期"),
    ACCOUNT_DISABLED(203, "账号已禁用"),

    // ===== 3xx 权限 =====
    FORBIDDEN(300, "无权限访问"),
    KB_ACCESS_DENIED(301, "无权访问该知识库"),
    DOC_ACCESS_DENIED(302, "无权查看该文档"),

    // ===== 4xx 资源 =====
    NOT_FOUND(400, "资源不存在"),
    DOCUMENT_NOT_FOUND(401, "文档不存在"),
    SESSION_NOT_FOUND(402, "会话不存在"),
    CHUNK_NOT_FOUND(403, "片段不存在"),

    // ===== 5xx 配额 & 限流 =====
    QUOTA_EXCEEDED(500, "今日问答次数已用完"),
    RATE_LIMITED(501, "请求过于频繁，请稍后再试"),
    UPLOAD_LIMIT(502, "上传请求过于频繁"),

    // ===== 6xx 中间件 =====
    REDIS_UNAVAILABLE(600, "Redis 暂时不可用，已自动降级"),
    RABBITMQ_UNAVAILABLE(601, "RabbitMQ 暂时不可用，已回退同步处理"),
    OLLAMA_UNAVAILABLE(602, "本地大模型未启动，已降级纯检索模式"),
    VECTOR_STORE_ERROR(603, "向量库读写错误"),

    // ===== 9xx 系统 =====
    INTERNAL_ERROR(900, "系统繁忙，请稍后再试"),
    IO_ERROR(901, "文件读写错误"),
    PARSE_FAILED(902, "文档解析失败"),
    INDEX_FAILED(903, "索引构建失败");

    private final int code;
    private final String defaultMessage;

    ErrorCode(int code, String defaultMessage) {
        this.code = code;
        this.defaultMessage = defaultMessage;
    }
}
