package com.sdmu.kb.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

/**
 * 修改个人资料请求体（可选字段，只传需要改的）。
 */
public record UpdateProfileRequest(
        @Size(max = 64, message = "姓名长度不合法")
        String name,

        @Email(message = "邮箱格式不合法")
        @Size(max = 128, message = "邮箱长度不合法")
        String email
) {
}
