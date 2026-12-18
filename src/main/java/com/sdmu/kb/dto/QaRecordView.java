package com.sdmu.kb.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端问答记录视图。
 */
public record QaRecordView(
        Long id,
        String sessionId,
        String loginId,
        String userName,
        String departmentName,
        String question,
        String answer,
        List<SourceRef> sources,
        int latencyMs,
        LocalDateTime createdAt
) {
}
