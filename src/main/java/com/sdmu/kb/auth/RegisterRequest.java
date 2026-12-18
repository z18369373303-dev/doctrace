package com.sdmu.kb.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 学生注册请求体。
 */
public record RegisterRequest(
        @NotBlank(message = "请输入学号")
        @Size(max = 32, message = "学号长度不合法")
        String loginId,

        @NotBlank(message = "请输入姓名")
        @Size(max = 64, message = "姓名长度不合法")
        String name,

        @Email(message = "邮箱格式不合法")
        @Size(max = 128, message = "邮箱长度不合法")
        String email,

        @NotBlank(message = "请输入密码")
        @Size(min = 6, max = 64, message = "密码长度 6-64 字符")
        String password
) {
}
