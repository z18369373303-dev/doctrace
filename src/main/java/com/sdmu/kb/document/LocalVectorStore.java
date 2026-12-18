package com.sdmu.kb.document;

import dev.langchain4j.data.segment.TextSegment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 自研轻量向量库：内部存储向量与片段原文，基于余弦相似度做线性扫描检索。
 * 用于替代第三方 InMemoryEmbeddingStore，体现向量存储与检索的自实现。
 */
public class LocalVectorStore {

    /** 单条向量记录：向量数组 + 对应的文本片段。 */
    private record Entry(float[] vector, TextSegment segment) {
    }

    /** segmentId -> 向量记录。 */
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public void add(String id, float[] vector, TextSegment segment) {
        entries.put(id, new Entry(vector, segment));
    }

    public void remove(String id) {
        entries.remove(id);
    }

    public void removeAll() {
        entries.clear();
    }

    public void removeAll(Collection<String> ids) {
        ids.forEach(entries::remove);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    /**
     * 检索：对每个向量计算余弦相似度，过滤掉低于阈值的结果，再按相似度降序取前 maxResults 个。
     */
    public List<Hit> search(float[] query, int maxResults, double minScore) {
        return search(query, maxResults, minScore, segment -> true);
    }

    public List<Hit> search(float[] query, int maxResults, double minScore, Predicate<TextSegment> visible) {
        List<Hit> result = new ArrayList<>();
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            if (!visible.test(e.getValue().segment())) {
                continue;
            }
            double score = cosineSimilarity(query, e.getValue().vector());
            if (score >= minScore) {
                result.add(new Hit(e.getKey(), score, e.getValue().segment()));
            }
        }
        result.sort((a, b) -> Double.compare(b.score(), a.score()));
        return result.size() > maxResults ? new ArrayList<>(result.subList(0, maxResults)) : result;
    }

    /** 余弦相似度：两个向量的夹角余弦，值域 [-1, 1]，越接近 1 越相似。 */
    private double cosineSimilarity(float[] a, float[] b) {
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /** 检索命中结果。 */
    public record Hit(String id, double score, TextSegment segment) {
    }
}
