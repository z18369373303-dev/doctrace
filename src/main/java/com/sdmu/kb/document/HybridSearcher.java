package com.sdmu.kb.document;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.config.AppProperties;
import com.sdmu.kb.knowledgebase.KbPermission;
import com.sdmu.kb.knowledgebase.KbPermissionRepository;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 混合检索编排器：向量 TopN + BM25 TopN → RRF 融合 → 返回 TopM。
 * 自包含向量查询路径（EmbeddingModel + LocalVectorStore + cache），避免与 IndexService 循环依赖。
 *
 * RRF（Reciprocal Rank Fusion）：score(d) = Σ 1/(k + rank_i(d))，k=60。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HybridSearcher {

    private static final int QUERY_CACHE_MAX = 100;

    private final Bm25Searcher bm25Searcher;
    private final LocalVectorStore vectorStore;
    private final EmbeddingModel embeddingModel;
    private final AppProperties properties;
    private final KbPermissionRepository permissionRepository;

    /** query → Embedding 缓存，避免 RRF 两路重复 embed */
    private final Map<String, Embedding> queryEmbeddingCache = new ConcurrentHashMap<>();
    /** 用户 → 可用 KB ID 集合（缓存） */

    private Set<Long> loadUserKbs(Long userId) {
        if (permissionRepository == null) return Set.of();
        return permissionRepository.findByUserId(userId).stream()
                .map(KbPermission::getKnowledgeBaseId).collect(java.util.stream.Collectors.toSet());
    }

    /**
     * 执行混合检索。取 TopN（向量和 BM25 各一份），RRF 融合后返回 Top finalN。
     */
    public List<IndexService.SearchHit> search(String query, LoginUser user, int perChannelN, int finalN) {
        int rrfK = properties.getAi().getHybridRrfK();
        List<IndexService.SearchHit> vectorHits = vectorSearch(query, user, perChannelN);
        List<IndexService.SearchHit> bm25Hits = bm25Searcher.search(query, user, perChannelN);

        if (vectorHits.isEmpty() && bm25Hits.isEmpty()) return List.of();
        if (vectorHits.isEmpty()) return bm25Hits;
        if (bm25Hits.isEmpty()) return vectorHits;

        Map<String, Double> rrfScores = new HashMap<>();
        Map<String, IndexService.SearchHit> hitMap = new HashMap<>();

        rankInto(vectorHits, rrfScores, hitMap, rrfK);
        rankInto(bm25Hits, rrfScores, hitMap, rrfK);

        List<Map.Entry<String, Double>> list = new ArrayList<>(rrfScores.entrySet());
        list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        if (list.size() > finalN) list = list.subList(0, finalN);

        List<IndexService.SearchHit> result = new ArrayList<>();
        for (Map.Entry<String, Double> e : list) {
            IndexService.SearchHit base = hitMap.get(e.getKey());
            if (base == null) continue;
            result.add(base.withMethod("hybrid").withRrf(e.getValue()));
        }
        log.debug("[Hybrid] vector={} bm25={} → rrf={}", vectorHits.size(), bm25Hits.size(), result.size());
        return result;
    }

    private void rankInto(List<IndexService.SearchHit> hits, Map<String, Double> rrf,
                          Map<String, IndexService.SearchHit> map, int rrfK) {
        for (int i = 0; i < hits.size(); i++) {
            IndexService.SearchHit h = hits.get(i);
            rrf.merge(h.segmentId(), 1.0 / (rrfK + i + 1), Double::sum);
            map.put(h.segmentId(), h);
        }
    }

    // ---------- 自包含向量路径 ----------

    private List<IndexService.SearchHit> vectorSearch(String query, LoginUser user, int topN) {
        if (vectorStore.isEmpty()) return List.of();
        Embedding qe = embedQuery(query);
        Set<Long> userKbs = user == null || user.isAdmin() ? Collections.emptySet()
                : loadUserKbs(user.id());
        List<LocalVectorStore.Hit> matches = vectorStore.search(
                qe.vector(), topN, properties.getAi().getMinScore(),
                seg -> canAccess(seg, user, userKbs));
        List<IndexService.SearchHit> hits = new ArrayList<>();
        for (LocalVectorStore.Hit m : matches) {
            TextSegment seg = m.segment();
            hits.add(new IndexService.SearchHit(
                    m.id(),
                    readLong(seg, "documentId"),
                    seg.metadata().getString("documentName"),
                    readLong(seg, "departmentId"),
                    readInt(seg, "chunkIndex"),
                    m.score(),
                    seg.text(),
                    "vector",
                    0.0,
                    readInt(seg, "pageIndex"),
                    seg.metadata().getString("heading"),
                    seg.metadata().getString("sliceType")
            ));
        }
        return hits;
    }

    private Embedding embedQuery(String query) {
        String key = query == null ? "" : query.trim();
        Embedding cached = queryEmbeddingCache.get(key);
        if (cached != null) return cached;
        Embedding embedding = embeddingModel.embed(query).content();
        if (queryEmbeddingCache.size() >= QUERY_CACHE_MAX) queryEmbeddingCache.clear();
        queryEmbeddingCache.put(key, embedding);
        return embedding;
    }

    private boolean canAccess(TextSegment segment, LoginUser user, Set<Long> userKbs) {
        if (user == null) return false;
        if (user.isAdmin()) return true;
        Long kbId = readLong(segment, "knowledgeBaseId");
        // 优先按 KB 权限过滤
        if (kbId != null && kbId != 0L) {
            return userKbs.contains(kbId);
        }
        // 老数据：只按部门
        Long deptId = readLong(segment, "departmentId");
        return deptId == null || deptId == 0L || deptId.equals(user.departmentId());
    }

    private Long readLong(TextSegment seg, String key) {
        try { return seg.metadata().containsKey(key) ? seg.metadata().getLong(key) : null; }
        catch (Exception e) { return null; }
    }

    private int readInt(TextSegment seg, String key) {
        try { return seg.metadata().containsKey(key) ? seg.metadata().getInteger(key) : 0; }
        catch (Exception e) { return 0; }
    }
}
