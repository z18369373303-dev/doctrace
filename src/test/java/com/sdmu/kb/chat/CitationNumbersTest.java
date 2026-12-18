package com.sdmu.kb.chat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CitationNumbersTest {
    @Test
    void acceptsOnlyCurrentSourcesOrExplicitAbstention() {
        assertTrue(ChatService.hasValidSourceNumbers("两项规定分别见 [2]、[1]。", 2));
        assertTrue(ChatService.hasValidSourceNumbers("知识库中未找到相关内容。", 2));
        assertFalse(ChatService.hasValidSourceNumbers("限额为五百元。", 2));
        assertFalse(ChatService.hasValidSourceNumbers("条款见 [1] 和 [3]。", 2));
        assertFalse(ChatService.hasValidSourceNumbers("条款见 [0]。", 2));
        assertFalse(ChatService.hasValidSourceNumbers("条款见 [1] 和 [2,9]。", 2));
        assertFalse(ChatService.hasValidSourceNumbers("条款见 [999999999999999999999]。", 2));
        assertFalse(ChatService.hasValidSourceNumbers("知识库中未找到相关内容。仍可报销。", 2));
        assertFalse(ChatService.hasValidSourceNumbers(" ", 2));
    }
}
