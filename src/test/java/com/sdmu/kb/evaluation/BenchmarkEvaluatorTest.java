package com.sdmu.kb.evaluation;

import com.sdmu.kb.document.IndexService.SearchHit;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BenchmarkEvaluator 单元测试 —— 纯静态 helper，不需要 Spring 容器。
 * 验证 recall@N / MRR 计算是否正确。
 */
class BenchmarkEvaluatorTest {

    @Test
    void recallAtTop5_isOneWhenGoldDocAppears() {
        String goldDoc = "doc-concurrent-hashmap";
        List<SearchHit> hits = List.of(
                hit("doc-concurrent-hashmap", 1.0),  // 第 1 名命中
                hit("doc-hashmap", 0.9),
                hit("doc-spring", 0.8)
        );
        assertTrue(BenchmarkEvaluator.isHitAtTopN(hits, goldDoc, 5));
        assertEquals(1.0, BenchmarkEvaluator.recallAt(List.of(hits), List.of(goldDoc), 5), 0.001);
        assertEquals(1.0, BenchmarkEvaluator.mrr(List.of(hits), List.of(goldDoc)), 0.001);
    }

    @Test
    void recallAtTop5_isZeroWhenGoldDocMissing() {
        String goldDoc = "doc-concurrent-hashmap";
        List<SearchHit> hits = List.of(
                hit("doc-hashmap", 1.0),
                hit("doc-spring", 0.9),
                hit("doc-jdbc", 0.8)
        );
        assertFalse(BenchmarkEvaluator.isHitAtTopN(hits, goldDoc, 5));
        assertEquals(0.0, BenchmarkEvaluator.recallAt(List.of(hits), List.of(goldDoc), 5), 0.001);
        assertEquals(0.0, BenchmarkEvaluator.mrr(List.of(hits), List.of(goldDoc)), 0.001);
    }

    @Test
    void mrr_dependsOnRankPosition() {
        String goldDoc = "target";

        // 第 1 名命中 → MRR = 1.0
        List<SearchHit> rank1 = List.of(hit("target", 1.0), hit("a", 0.9));
        assertEquals(1.0, BenchmarkEvaluator.mrr(List.of(rank1), List.of(goldDoc)), 0.001);

        // 第 2 名命中 → MRR = 0.5
        List<SearchHit> rank2 = List.of(hit("a", 1.0), hit("target", 0.9), hit("b", 0.8));
        assertEquals(0.5, BenchmarkEvaluator.mrr(List.of(rank2), List.of(goldDoc)), 0.001);

        // 第 4 名命中 → MRR = 0.25
        List<SearchHit> rank4 = List.of(
                hit("a", 1.0), hit("b", 0.9), hit("c", 0.8), hit("target", 0.7));
        assertEquals(0.25, BenchmarkEvaluator.mrr(List.of(rank4), List.of(goldDoc)), 0.001);
    }

    @Test
    void reportAggregatesMultipleCases() {
        // 3 条 case：2 条 rank1，1 条 miss → Recall=2/3，MRR=(1+1+0)/3
        String goldDoc = "target";
        List<SearchHit> hit = List.of(hit("target", 1.0));
        List<SearchHit> miss = List.of(hit("other", 1.0));

        double recall = BenchmarkEvaluator.recallAt(
                List.of(hit, hit, miss),
                List.of(goldDoc, goldDoc, goldDoc),
                5);
        double mrr = BenchmarkEvaluator.mrr(
                List.of(hit, hit, miss),
                List.of(goldDoc, goldDoc, goldDoc));
        assertEquals(2.0 / 3, recall, 0.01);
        assertEquals(2.0 / 3, mrr, 0.01);
    }

    // ---- helper ----
    private SearchHit hit(String docName, double score) {
        return new SearchHit(
                "seg-" + docName, 1L, docName, 1L, 0, score,
                "text", "bm25", 0.0, 0, null, "paragraph");
    }
}
