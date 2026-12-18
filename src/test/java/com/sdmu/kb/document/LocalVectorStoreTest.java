package com.sdmu.kb.document;

import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class LocalVectorStoreTest {
    @Test
    void visibleMatchesSurviveThirtyHigherScoringHiddenMatches() {
        LocalVectorStore store = new LocalVectorStore();
        float[] query = {1, 0};
        for (int i = 0; i < 30; i++) {
            store.add("hidden-" + i, query, TextSegment.from("hidden"));
        }
        for (int i = 0; i < 6; i++) {
            store.add("visible-" + i, new float[]{1, 1}, TextSegment.from("visible"));
        }
        var oldCandidates = store.search(query, 30, 0.5);
        assertTrue(oldCandidates.stream().noneMatch(hit -> hit.segment().text().equals("visible")));
        var hits = store.search(query, 6, 0.5, segment -> segment.text().equals("visible"));
        assertEquals(6, hits.size());
        assertTrue(hits.stream().allMatch(hit -> hit.id().startsWith("visible-")));
    }

    @Test
    void thresholdRankingAndLimitApplyWithinVisibleSet() {
        LocalVectorStore store = new LocalVectorStore();
        float[] query = {1, 0};
        for (int i = 0; i < 3; i++) {
            store.add("doc-" + i, new float[]{1, i}, TextSegment.from("text"));
        }
        assertEquals(List.of("doc-0"), store.search(query, 1, 0, s -> true)
                .stream().map(LocalVectorStore.Hit::id).toList());
        assertEquals(2, store.search(query, 6, 0.5, s -> true).size());
        assertTrue(store.search(query, 6, 0, s -> false).isEmpty());
    }
}
