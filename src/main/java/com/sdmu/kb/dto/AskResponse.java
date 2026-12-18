package com.sdmu.kb.dto;

import java.util.List;

/**
 * 提问响应。
 */
public record AskResponse(
        String sessionId,
        String answer,
        List<SourceRef> sources,
        long messageId,
        Integer remainingQuota,
        String mode,
        long latencyMs
) {
}
