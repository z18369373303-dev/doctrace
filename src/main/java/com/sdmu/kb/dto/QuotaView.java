package com.sdmu.kb.dto;

/**
 * 每日提问配额。
 */
public record QuotaView(
        int limit,
        long used,
        int remaining,
        boolean unlimited
) {
}
