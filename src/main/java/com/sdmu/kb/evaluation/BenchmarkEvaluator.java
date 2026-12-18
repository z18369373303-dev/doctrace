package com.sdmu.kb.evaluation;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.document.Bm25Searcher;
import com.sdmu.kb.document.HybridSearcher;
import com.sdmu.kb.document.IndexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * RAG 检索效果评估器：对同一批问答对，分别跑 BM25 / Vector / Hybrid 三种检索模式，
 * 计算 recall@N 和 MRR，自动出对比报告。
 *
 * 指标说明：
 *   Recall@N  = 前 N 个命中里是否包含期望文档（1=命中 / 0=未命中）
 *   MRR       = 1/rank，期望文档第一次出现时排名的倒数（越高越好）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BenchmarkEvaluator {

    private final IndexService indexService;
    private final HybridSearcher hybridSearcher;
    private final Bm25Searcher bm25Searcher;

    /**
     * 评估单个 query 对三种检索模式的表现。
     *
     * @param query          自然语言问题
     * @param expectedDocIds 期望检索到的文档 ID（只要命中其中之一就算对）
     * @param user           用于权限过滤的登录用户（admin 可看全部）
     * @param topN           评估前 N 个位置（通常取 5 或 10）
     */
    public Map<String, MetricRow> evaluate(String query, List<Long> expectedDocIds, LoginUser user, int topN) {
        Map<String, MetricRow> out = new HashMap<>();

        // 1. BM25 only
        List<IndexService.SearchHit> bm25 = bm25Searcher.search(query, user, topN);
        out.put("bm25", computeRow(bm25, expectedDocIds, topN));

        // 2. Vector only
        List<IndexService.SearchHit> vector = indexService.searchVectorOnly(query, user, topN);
        out.put("vector", computeRow(vector, expectedDocIds, topN));

        // 3. Hybrid (BM25 + Vector → RRF)
        List<IndexService.SearchHit> hybrid = hybridSearcher.search(query, user, topN, topN);
        out.put("hybrid", computeRow(hybrid, expectedDocIds, topN));

        return out;
    }

    /** 跑整批评估集，返回每种模式的平均指标。 */
    public SummaryResult runSuite(List<BenchmarkCase> cases, LoginUser user, int topN) {
        String[] modes = {"bm25", "vector", "hybrid"};
        Map<String, List<MetricRow>> all = new HashMap<>();
        for (String m : modes) all.put(m, new ArrayList<>());

        long t0 = System.currentTimeMillis();
        for (BenchmarkCase c : cases) {
            Map<String, MetricRow> row = evaluate(c.query(), c.expectedDocIds(), user, topN);
            for (String m : modes) {
                MetricRow r = row.get(m);
                r.question = c.query();
                all.get(m).add(r);
            }
        }
        long cost = System.currentTimeMillis() - t0;

        SummaryResult summary = new SummaryResult(topN, cases.size(), cost);
        for (String m : modes) {
            List<MetricRow> rows = all.get(m);
            double recall = rows.stream().mapToDouble(r -> r.recallAtN ? 1.0 : 0.0).average().orElse(0.0);
            double mrr = rows.stream().mapToDouble(r -> r.mrr).average().orElse(0.0);
            summary.modeMetrics.put(m, new ModeAvg(recall, mrr, rows));
        }
        return summary;
    }

    // ---------- 内部工具 ----------

    /**
     * 纯静态 helper：给单元测试调用，不需要 Spring 容器。
     * 给定 hits 和 gold，计算 recall@N / MRR。
     */
    public static double recallAt(List<List<IndexService.SearchHit>> allHits,
                                  List<String> goldDocNames,
                                  int topN) {
        if (allHits.size() != goldDocNames.size()) return 0.0;
        double sum = 0;
        for (int i = 0; i < allHits.size(); i++) {
            sum += (isHitAtTopN(allHits.get(i), goldDocNames.get(i), topN) ? 1.0 : 0.0);
        }
        return allHits.isEmpty() ? 0.0 : sum / allHits.size();
    }

    public static boolean isHitAtTopN(List<IndexService.SearchHit> hits, String goldDocName, int topN) {
        if (hits == null || goldDocName == null) return false;
        int limit = Math.min(hits.size(), topN);
        for (int i = 0; i < limit; i++) {
            if (goldDocName.equals(hits.get(i).documentName())) return true;
        }
        return false;
    }

    public static double mrr(List<List<IndexService.SearchHit>> allHits, List<String> goldDocNames) {
        if (allHits.size() != goldDocNames.size()) return 0.0;
        double sum = 0;
        for (int i = 0; i < allHits.size(); i++) {
            List<IndexService.SearchHit> hits = allHits.get(i);
            String gold = goldDocNames.get(i);
            if (hits != null && gold != null) {
                for (int j = 0; j < hits.size(); j++) {
                    if (gold.equals(hits.get(j).documentName())) {
                        sum += 1.0 / (j + 1);
                        break;
                    }
                }
            }
        }
        return allHits.isEmpty() ? 0.0 : sum / allHits.size();
    }

    private MetricRow computeRow(List<IndexService.SearchHit> hits, List<Long> expectedDocIds, int topN) {
        MetricRow row = new MetricRow();
        row.totalCandidates = hits.size();
        row.recallAtN = false;
        row.mrr = 0.0;
        for (int i = 0; i < Math.min(hits.size(), topN); i++) {
            IndexService.SearchHit h = hits.get(i);
            if (expectedDocIds.contains(h.documentId())) {
                row.recallAtN = true;
                row.mrr = 1.0 / (i + 1);
                row.hitRank = i + 1;
                row.hitDocumentId = h.documentId();
                row.hitDocumentName = h.documentName();
                row.hitSliceType = h.sliceType();
                break;
            }
        }
        return row;
    }

    // ---------- 数据类 ----------

    public static class BenchmarkCase {
        /** 自然语言问题 */
        public final String query;
        /** 期望检索到的文档 ID 列表（命中其中之一算对） */
        public final List<Long> expectedDocIds;
        /** 评估集中的简短描述，便于报告里识别 */
        public final String label;

        public BenchmarkCase(String query, List<Long> expectedDocIds, String label) {
            this.query = query;
            this.expectedDocIds = expectedDocIds;
            this.label = label;
        }

        public String query() { return query; }
        public List<Long> expectedDocIds() { return expectedDocIds; }
        public String label() { return label; }
    }

    public static class MetricRow {
        public String question;
        public boolean recallAtN;
        public double mrr;
        public int hitRank;                  // 1-based，0 表示未命中
        public Long hitDocumentId;
        public String hitDocumentName;
        public String hitSliceType;
        public int totalCandidates;
    }

    public static class ModeAvg {
        /** Recall@N 平均分（0~1） */
        public final double recallAtN;
        /** MRR 平均分（0~1） */
        public final double mrr;
        /** 逐条明细 */
        public final List<MetricRow> rows;

        public ModeAvg(double recallAtN, double mrr, List<MetricRow> rows) {
            this.recallAtN = recallAtN;
            this.mrr = mrr;
            this.rows = rows;
        }
    }

    public static class SummaryResult {
        public final int topN;
        public final int caseCount;
        public final long elapsedMs;
        /** mode → ModeAvg */
        public final Map<String, ModeAvg> modeMetrics = new HashMap<>();

        public SummaryResult(int topN, int caseCount, long elapsedMs) {
            this.topN = topN;
            this.caseCount = caseCount;
            this.elapsedMs = elapsedMs;
        }
    }
}
