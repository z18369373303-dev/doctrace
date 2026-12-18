package com.sdmu.kb.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 提问请求。
 */
public record AskRequest(
        String sessionId,

        @NotBlank(message = "请输入问题")
        @Size(max = 1000, message = "问题长度不能超过 1000 字")
        String question
) {
}
