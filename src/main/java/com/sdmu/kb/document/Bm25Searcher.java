package com.sdmu.kb.document;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.config.AppProperties;
import com.sdmu.kb.knowledgebase.KbPermission;
import com.sdmu.kb.knowledgebase.KbPermissionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 内存 BM25 检索器：自包含中文 2-gram + 英文空白分词，
 * 启动时从 kb_chunk 加载，随 IndexService.index/remove 实时更新。
 *
 * BM25 公式（k1/b 从配置读取）：
 *   score = Σ IDF(t) * TF(t,d) * (k1+1) / (TF(t,d) + k1*(1 - b + b*dl/avgdl))
 *   IDF(t) = ln((N - DF(t) + 0.5) / (DF(t) + 0.5) + 1)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class Bm25Searcher {

    private final AppProperties properties;
    private final KbPermissionRepository permissionRepository;

    /** 倒排索引：term → segmentId → TF */
    private final Map<String, Map<String, Double>> inverted = new ConcurrentHashMap<>();
    /** 文档频率：term → 含该 term 的 segment 数 */
    private final Map<String, AtomicLong> df = new ConcurrentHashMap<>();
    /** segmentId → 片段元信息（权限 + 原文） */
    private final Map<String, SegmentMeta> segments = new ConcurrentHashMap<>();
    /** 总 segment 数 */
    private final AtomicLong totalDocs = new AtomicLong(0);
    /** 平均文档长度（字符数），滑动更新 */
    private volatile double avgDl = 0.0;
    /** 用户 → 可用 KB ID 集合（缓存） */

    private Set<Long> loadUserKbs(Long userId) {
        if (permissionRepository == null) return Set.of();
        return permissionRepository.findByUserId(userId).stream()
                .map(KbPermission::getKnowledgeBaseId).collect(java.util.stream.Collectors.toSet());
    }

    /** 启动时全量加载所有已索引片段 */
    public void loadAll(List<KbChunk> chunks, Map<String, SegmentMeta> metaMap) {
        inverted.clear();
        df.clear();
        segments.clear();
        totalDocs.set(0);
        avgDl = 0.0;

        if (chunks == null || chunks.isEmpty()) return;

        long totalLen = 0;
        for (KbChunk chunk : chunks) {
            SegmentMeta meta = metaMap.get(chunk.getSegmentId());
            if (meta == null) continue;
            addInternal(chunk.getSegmentId(), chunk.getContent(), meta);
            totalLen += chunk.getContent() == null ? 0 : chunk.getContent().length();
        }
        avgDl = (double) totalLen / chunks.size();
        log.info("[BM25] 加载完成：{} 个片段，平均长度 {:.0f}", chunks.size(), avgDl);
    }

    /** 索引新片段（随文档切分调用） */
    public void addSegment(String segmentId, String content, SegmentMeta meta) {
        if (segments.containsKey(segmentId)) return;
        addInternal(segmentId, content, meta);
        // 平滑更新 avgDl
        double cur = avgDl;
        double newLen = content == null ? 0 : content.length();
        long n = totalDocs.get();
        avgDl = n == 1 ? newLen : (cur * (n - 1) + newLen) / n;
    }

    /** 删除文档的所有片段 */
    public void removeSegments(List<String> segmentIds) {
        if (segmentIds == null || segmentIds.isEmpty()) return;
        for (String sid : segmentIds) {
            SegmentMeta removed = segments.remove(sid);
            if (removed == null) continue;
            totalDocs.decrementAndGet();
            // 回收倒排
            Map<String, Double> tfMap = removed.tfMap;
            for (Map.Entry<String, Double> e : tfMap.entrySet()) {
                String term = e.getKey();
                Map<String, Double> posting = inverted.get(term);
                if (posting != null) {
                    posting.remove(sid);
                    if (posting.isEmpty()) inverted.remove(term);
                }
                AtomicLong dfc = df.get(term);
                if (dfc != null) {
                    long v = dfc.decrementAndGet();
                    if (v <= 0) df.remove(term);
                }
            }
        }
    }

    /** BM25 检索，返回 Top N 命中 */
    public List<IndexService.SearchHit> search(String query, LoginUser user, int topN) {
        if (segments.isEmpty()) {
            log.debug("[BM25] segments empty");
            return List.of();
        }
        List<String> terms = tokenize(query);
        log.debug("[BM25] query '{}' → {} terms: {}", query, terms.size(), terms);
        if (terms.isEmpty()) return List.of();
        log.debug("[BM25] segments.size={} totalDocs={} inverted.terms={}",
                segments.size(), totalDocs.get(), inverted.size());

        // 预加载用户的 KB 权限（admin 不需要）
        Set<Long> userKbs = user == null || user.isAdmin() ? Collections.emptySet()
                : loadUserKbs(user.id());

        // 每 segment 的 BM25 分
        Map<String, Double> scores = new HashMap<>();
        for (String term : terms) {
            Map<String, Double> posting = inverted.get(term);
            if (posting == null || posting.isEmpty()) continue;
            long dfT = df.getOrDefault(term, new AtomicLong(0)).get();
            if (dfT == 0) continue;
            double idf = Math.log((totalDocs.get() - dfT + 0.5) / (dfT + 0.5) + 1.0);
            for (Map.Entry<String, Double> p : posting.entrySet()) {
                String sid = p.getKey();
                SegmentMeta meta = segments.get(sid);
                if (meta == null || !canAccess(meta, user, userKbs)) continue;
                double tf = p.getValue();
                double dl = meta.length;
                double k1 = properties.getAi().getBm25K1();
                double b = properties.getAi().getBm25B();
                double denom = tf + k1 * (1 - b + b * dl / Math.max(avgDl, 1.0));
                double bm25 = idf * tf * (k1 + 1) / denom;
                scores.merge(sid, bm25, Double::sum);
            }
        }

        List<Map.Entry<String, Double>> list = new ArrayList<>(scores.entrySet());
        list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        if (list.size() > topN) list = list.subList(0, topN);

        List<IndexService.SearchHit> hits = new ArrayList<>();
        for (Map.Entry<String, Double> e : list) {
            SegmentMeta meta = segments.get(e.getKey());
            if (meta == null) continue;
            hits.add(new IndexService.SearchHit(
                    e.getKey(),
                    meta.documentId,
                    meta.documentName,
                    meta.departmentId,
                    meta.chunkIndex,
                    e.getValue(),
                    meta.text,
                    "bm25",
                    0.0,
                    meta.pageIndex,
                    meta.heading,
                    meta.sliceType
            ));
        }
        return hits;
    }

    // ---------- 内部方法 ----------

    private void addInternal(String segmentId, String content, SegmentMeta meta) {
        List<String> terms = tokenize(content);
        Map<String, Double> tfMap = new HashMap<>();
        for (String t : terms) tfMap.merge(t, 1.0, Double::sum);
        meta.tfMap = tfMap;
        segments.put(segmentId, meta);
        totalDocs.incrementAndGet();
        for (Map.Entry<String, Double> e : tfMap.entrySet()) {
            inverted.computeIfAbsent(e.getKey(), k -> new ConcurrentHashMap<>()).put(segmentId, e.getValue());
            df.computeIfAbsent(e.getKey(), k -> new AtomicLong(0)).incrementAndGet();
        }
    }

    // ---------- Tokenizer ----------

    /**
     * 自包含分词器：
     *  - 英文/数字连续串 → 小写化后作为 token
     *  - 中文（CJK）→ 2-gram 重叠（"数据库事务" → "数据"、"据库"、"库事"、"事务"）
     *  - 标点符号 → 分隔符，丢弃
     */
    static List<String> tokenize(String text) {
        if (text == null || text.isBlank()) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        StringBuilder engBuf = new StringBuilder();
        StringBuilder cnBuf = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isEnglishOrDigit(c)) {
                flushCn(cnBuf, out);
                engBuf.append(Character.toLowerCase(c));
            } else if (isCjk(c)) {
                flushEng(engBuf, out);
                cnBuf.append(c);
            } else {
                flushEng(engBuf, out);
                flushCn(cnBuf, out);
            }
        }
        flushEng(engBuf, out);
        flushCn(cnBuf, out);
        return out;
    }

    private static void flushEng(StringBuilder buf, List<String> out) {
        if (buf.length() >= 2) out.add(buf.toString());
        buf.setLength(0);
    }

    private static void flushCn(StringBuilder buf, List<String> out) {
        int len = buf.length();
        if (len >= 2) {
            for (int i = 0; i <= len - 2; i++) {
                out.add(buf.substring(i, i + 2));
            }
        } else if (len == 1) {
            // 单个汉字也索引，便于精确匹配
            out.add(buf.toString());
        }
        buf.setLength(0);
    }

    private static boolean isEnglishOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    private static boolean isCjk(char c) {
        Character.UnicodeBlock ub = Character.UnicodeBlock.of(c);
        return ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || ub == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B
                || ub == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
                || ub == Character.UnicodeBlock.GENERAL_PUNCTUATION
                || ub == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION;
    }

    // ---------- Segment Meta ----------

    static boolean canAccess(SegmentMeta meta, LoginUser user, Set<Long> userKbs) {
        if (user == null) return false;
        if (user.isAdmin()) return true;
        Long kbId = meta.knowledgeBaseId;
        // 优先按 KB 权限过滤
        if (kbId != null && kbId != 0L) {
            return userKbs.contains(kbId);
        }
        // 老数据：只按部门
        return meta.departmentId == null || meta.departmentId == 0L
                || meta.departmentId.equals(user.departmentId());
    }

    public static class SegmentMeta {
        public String segmentId;
        public Long documentId;
        public String documentName;
        /** 新字段：知识库 ID（null 或 0 表示老数据未挂 KB） */
        public Long knowledgeBaseId;
        public Long departmentId;
        public int chunkIndex;
        public String text;
        public int length;
        /** 原始文件物理页码（PDF 从 1 开始；DOCX/TXT 为 0） */
        public int pageIndex;
        /** 章节/标题（可为 null） */
        public String heading;
        /** 切片类型：paragraph / table / code_block（可为 null 表示旧数据） */
        public String sliceType;
        /** 该 segment 的 TF 表（term→count），删除时用 */
        public Map<String, Double> tfMap = Collections.emptyMap();

        /** 兼容旧调用点：sliceType 默认为 null（视作 paragraph） */
        public SegmentMeta(String segmentId, Long documentId, String documentName,
                           Long departmentId, int chunkIndex, String text,
                           int pageIndex, String heading) {
            this(segmentId, documentId, documentName, null, departmentId,
                    chunkIndex, text, pageIndex, heading, null);
        }

        /** 兼容 9 参数调用点（knowledgeBaseId 默认 null） */
        public SegmentMeta(String segmentId, Long documentId, String documentName,
                           Long departmentId, int chunkIndex, String text,
                           int pageIndex, String heading, String sliceType) {
            this(segmentId, documentId, documentName, null, departmentId,
                    chunkIndex, text, pageIndex, heading, sliceType);
        }

        /** 新调用点：完整 11 参数（含 knowledgeBaseId） */
        public SegmentMeta(String segmentId, Long documentId, String documentName,
                           Long knowledgeBaseId, Long departmentId,
                           int chunkIndex, String text,
                           int pageIndex, String heading, String sliceType) {
            this.segmentId = segmentId;
            this.documentId = documentId;
            this.documentName = documentName;
            this.knowledgeBaseId = knowledgeBaseId;
            this.departmentId = departmentId;
            this.chunkIndex = chunkIndex;
            this.text = text;
            this.length = text == null ? 0 : text.length();
            this.pageIndex = pageIndex;
            this.heading = heading;
            this.sliceType = sliceType;
        }
    }
}
