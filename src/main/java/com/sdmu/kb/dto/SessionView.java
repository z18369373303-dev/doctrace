package com.sdmu.kb.dto;

import java.time.LocalDateTime;

/**
 * 会话列表视图。
 */
public record SessionView(
        String id,
        String title,
        int questionCount,
        LocalDateTime updatedAt
) {
}
