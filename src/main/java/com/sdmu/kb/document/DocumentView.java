package com.sdmu.kb.document;

import java.time.LocalDateTime;

/**
 * 文档列表视图对象。
 */
public record DocumentView(
        Long id,
        String title,
        String originalName,
        String fileType,
        long fileSize,
        Long departmentId,
        String departmentName,
        Long knowledgeBaseId,
        String knowledgeBaseName,
        String uploaderName,
        int version,
        String status,
        String parseStatus,
        String parseMessage,
        int chunkCount,
        LocalDateTime uploadTime,
        String groupId
) {
}
