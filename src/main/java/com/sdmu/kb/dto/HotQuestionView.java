package com.sdmu.kb.dto;

/**
 * 高频问题。
 */
public record HotQuestionView(
        String question,
        long count
) {
}
