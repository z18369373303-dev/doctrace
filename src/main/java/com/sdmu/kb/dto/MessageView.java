package com.sdmu.kb.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 消息视图。
 */
public record MessageView(
        Long id,
        String role,
        String content,
        List<SourceRef> sources,
        LocalDateTime createdAt
) {
}
