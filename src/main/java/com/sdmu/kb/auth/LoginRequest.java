package com.sdmu.kb.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 登录请求体。
 */
public record LoginRequest(
        @NotBlank(message = "请输入工号")
        @Size(max = 32, message = "工号长度不合法")
        String loginId,

        @NotBlank(message = "请输入密码")
        @Size(max = 64, message = "密码长度不合法")
        String password
) {
}
