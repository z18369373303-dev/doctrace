package com.sdmu.kb.dto;

import java.util.List;

/**
 * 管理端首页统计数据。
 */
public record AdminOverview(
        long userCount,
        long documentCount,
        long chunkCount,
        long todayQuestions,
        long totalQuestions,
        long failedDocuments,
        List<HotQuestionView> hotQuestions,
        List<QaRecordView> recentRecords
) {
}
