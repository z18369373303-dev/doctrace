package com.sdmu.kb.document;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.config.AppProperties;
import com.sdmu.kb.knowledgebase.KbPermission;
import com.sdmu.kb.knowledgebase.KbPermissionRepository;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 知识库索引服务：负责文档切分、向量化、写入向量库，以及检索。
 * 内存向量库用于运行时检索，kb_chunk / kb_embedding 作为持久化索引元数据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IndexService {

    private static final int EMBED_BATCH_SIZE = 16;
    private static final int QUERY_CACHE_MAX_SIZE = 100;

    private final KbDocumentRepository documentRepository;
    private final KbChunkRepository chunkRepository;
    private final KbEmbeddingRepository embeddingRepository;
    private final TextExtractor textExtractor;
    private final EmbeddingModel embeddingModel;
    private final LocalVectorStore embeddingStore;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final Bm25Searcher bm25Searcher;
    private final HybridSearcher hybridSearcher;
    private final KbPermissionRepository permissionRepository;
    private final Map<String, Embedding> queryEmbeddingCache = new ConcurrentHashMap<>();


    /**
     * 从磁盘文件解析并建立索引，保留"原始出处"（PDF 页码/DOCX 章节）。
     */
    public void indexDocument(KbDocument document) throws IOException {
        Path path = resolvePath(document);
        List<DocumentSlice> slices = textExtractor.extractSlices(path, document.getFileType());
        indexSlices(document, slices);
    }

    /**
     * 对纯文本建立索引，供示例数据导入复用（pageIndex=0, heading=null）。
     */
    public void indexText(KbDocument document, String text) {
        DocumentSlice single = new DocumentSlice(text, 0, null, document.getFileType() == null ? "txt" : document.getFileType());
        indexSlices(document, List.of(single));
    }

    /**
     * 按 slice 逐条处理，保留物理位置元数据 + 切片类型。
     *   - PARAGRAPH  → 递归切分（原有行为）
     *   - TABLE      → 不切分，整条作为一个 chunk（Markdown 表格不宜切碎）
     *   - CODE_BLOCK → 不切分（超长时才手动按行切）
     */
    private void indexSlices(KbDocument document, List<DocumentSlice> slices) {
        removeDocumentIndex(document.getId());
        DocumentSplitter splitter = DocumentSplitters.recursive(
                properties.getAi().getChunkSize(), properties.getAi().getChunkOverlap());

        List<TextSegment> allSegments = new ArrayList<>();
        int globalIdx = 0;
        for (DocumentSlice slice : slices) {
            String sliceType = slice.sliceType() == null
                    ? DocumentSlice.SliceType.PARAGRAPH : slice.sliceType();

            Metadata baseMeta = new Metadata()
                    .put("documentId", document.getId())
                    .put("documentName", document.getTitle())
                    .put("knowledgeBaseId", document.getKnowledgeBaseId() == null ? 0L : document.getKnowledgeBaseId())
                    .put("departmentId", document.getDepartmentId())
                    .put("pageIndex", slice.pageIndex())
                    .put("heading", slice.heading() == null ? "" : slice.heading())
                    .put("fileType", slice.fileType())
                    .put("sliceType", sliceType);

            List<String> chunkTexts;
            switch (sliceType) {
                case DocumentSlice.SliceType.TABLE, DocumentSlice.SliceType.CODE_BLOCK -> {
                    // 不递归切分：如果内容本身超长（> chunkSize*2）才手动按行切
                    int maxSize = properties.getAi().getChunkSize() * 2;
                    if (slice.text().length() <= maxSize) {
                        chunkTexts = List.of(slice.text());
                    } else {
                        chunkTexts = splitLongByLines(slice.text(), properties.getAi().getChunkSize());
                    }
                }
                default -> {
                    // PARAGRAPH（默认）→ 原有递归切分
                    List<TextSegment> raw = splitter.split(Document.from(slice.text(), baseMeta));
                    chunkTexts = raw.stream().map(TextSegment::text).toList();
                }
            }

            for (String chunkText : chunkTexts) {
                TextSegment seg = TextSegment.from(chunkText, baseMeta.copy()
                        .put("chunkIndex", globalIdx)
                        .put("segmentId", UUID.randomUUID().toString()));
                allSegments.add(seg);
                globalIdx++;
            }
        }

        if (allSegments.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "文档切分后没有有效内容");
        }
        List<Embedding> embeddings = embedAll(allSegments);
        for (int i = 0; i < allSegments.size(); i++) {
            TextSegment seg = allSegments.get(i);
            String segmentId = seg.metadata().getString("segmentId");
            int chunkIndex = seg.metadata().getInteger("chunkIndex");
            int pageIndex = seg.metadata().containsKey("pageIndex") ? seg.metadata().getInteger("pageIndex") : 0;
            String heading = seg.metadata().getString("heading");
            if (heading != null && heading.isEmpty()) heading = null;
            String sliceType = seg.metadata().getString("sliceType");
            if (sliceType == null || sliceType.isBlank()) sliceType = DocumentSlice.SliceType.PARAGRAPH;

            KbChunk chunk = new KbChunk();
            chunk.setDocumentId(document.getId());
            chunk.setChunkIndex(chunkIndex);
            chunk.setContent(seg.text());
            chunk.setCharCount(seg.text().length());
            chunk.setSegmentId(segmentId);
            chunk.setPageIndex(pageIndex);
            chunk.setHeading(heading);
            chunk.setSliceType(sliceType);
            chunkRepository.save(chunk);

            Embedding embedding = embeddings.get(i);
            saveEmbedding(chunk, document.getId(), embedding);
            embeddingStore.add(segmentId, embedding.vector(), seg);

            // 同步写入 BM25 内存索引（11 参数：含 knowledgeBaseId + sliceType）
            Long kbId = document.getKnowledgeBaseId();
            bm25Searcher.addSegment(segmentId, seg.text(), new Bm25Searcher.SegmentMeta(
                    segmentId, document.getId(), document.getTitle(),
                    kbId == null ? 0L : kbId, document.getDepartmentId(),
                    chunkIndex, seg.text(), pageIndex, heading, sliceType));
        }
        document.setChunkCount(allSegments.size());
        document.setUpdateTime(LocalDateTime.now());
        documentRepository.save(document);
        log.info("文档《{}》索引完成，共 {} 个片段（{} 个 slice）", document.getTitle(), allSegments.size(), slices.size());
    }

    /**
     * 删除文档的向量、片段与内存索引。
     */
    public void removeDocumentIndex(Long documentId) {
        List<KbChunk> chunks = chunkRepository.findByDocumentIdOrderByChunkIndexAsc(documentId);
        if (!chunks.isEmpty()) {
            List<String> segmentIds = chunks.stream().map(KbChunk::getSegmentId).toList();
            embeddingStore.removeAll(segmentIds);
            bm25Searcher.removeSegments(segmentIds);
        }
        embeddingRepository.deleteByDocumentId(documentId);
        chunkRepository.deleteByDocumentId(documentId);
    }

    /**
     * 服务启动时从数据库恢复向量库，避免每次重启都重新调用向量模型。
     */
    public void loadAllFromDatabase() {
        long start = System.currentTimeMillis();
        embeddingStore.removeAll();
        List<KbDocument> documents = documentRepository.findByStatusAndParseStatus(
                DocumentStatus.ENABLED, ParseStatus.PARSED);
        String currentModel = embeddingModel.modelName();
        int loaded = 0;
        int reEmbedded = 0;
        for (KbDocument document : documents) {
            List<KbChunk> chunks = chunkRepository.findByDocumentIdOrderByChunkIndexAsc(document.getId());
            List<KbChunk> missing = new ArrayList<>();
            for (KbChunk chunk : chunks) {
                Optional<KbEmbedding> stored = embeddingRepository.findByChunkId(chunk.getId());
                if (stored.isPresent() && currentModel.equals(stored.get().getModel())) {
                    try {
                        float[] vector = objectMapper.readValue(stored.get().getVectorJson(), float[].class);
                        embeddingStore.add(chunk.getSegmentId(), vector, toSegment(chunk, document));
                        loaded++;
                        continue;
                    } catch (Exception e) {
                        log.warn("读取片段向量失败，将重新计算：chunkId={}", chunk.getId());
                    }
                }
                missing.add(chunk);
            }
            if (!missing.isEmpty()) {
                reEmbedded += reEmbedChunks(document, missing);
            }
        }
        log.info("向量库恢复完成：复用 {} 个片段，重新向量化 {} 个片段，耗时 {} ms",
                loaded, reEmbedded, System.currentTimeMillis() - start);

        // 全量加载 BM25 倒排（复用 chunks 结果构造 metaMap）
        List<KbChunk> allChunks = chunkRepository.findAll();
        Map<String, Bm25Searcher.SegmentMeta> metaMap = new ConcurrentHashMap<>();
        for (KbDocument doc : documents) {
            for (KbChunk c : chunkRepository.findByDocumentIdOrderByChunkIndexAsc(doc.getId())) {
                int pi = c.getPageIndex() == null ? 0 : c.getPageIndex();
                String hd = c.getHeading();
                String st = c.getSliceType();
                Long kbId = doc.getKnowledgeBaseId();
                metaMap.put(c.getSegmentId(), new Bm25Searcher.SegmentMeta(
                        c.getSegmentId(), doc.getId(), doc.getTitle(),
                        kbId == null ? 0L : kbId, doc.getDepartmentId(),
                        c.getChunkIndex(), c.getContent(), pi, hd, st));
            }
        }
        bm25Searcher.loadAll(allChunks, metaMap);
    }

    private int reEmbedChunks(KbDocument document, List<KbChunk> chunks) {
        List<TextSegment> segments = chunks.stream().map(c -> toSegment(c, document)).toList();
        List<Embedding> embeddings = embedAll(segments);
        for (int i = 0; i < chunks.size(); i++) {
            KbChunk chunk = chunks.get(i);
            KbEmbedding row = embeddingRepository.findByChunkId(chunk.getId()).orElseGet(KbEmbedding::new);
            row.setChunkId(chunk.getId());
            row.setDocumentId(document.getId());
            row.setModel(embeddingModel.modelName());
            row.setDimension(embeddings.get(i).dimension());
            try {
                row.setVectorJson(objectMapper.writeValueAsString(embeddings.get(i).vector()));
            } catch (Exception e) {
                throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "向量序列化失败");
            }
            row.setCreatedAt(LocalDateTime.now());
            embeddingRepository.save(row);
            embeddingStore.add(chunk.getSegmentId(), embeddings.get(i).vector(), segments.get(i));
        }
        return chunks.size();
    }

    /**
     * 混合检索入口：向量 TopN + BM25 TopN → RRF 融合。
     */
    public List<SearchHit> search(String query, LoginUser user) {
        int n = properties.getAi().getMaxResults();
        int perChannel = properties.getAi().getHybridPerChannelN();
        return hybridSearcher.search(query, user, perChannel, n);
    }

    /**
     * 纯向量检索（HybridSearcher 内部调用），按部门隔离。
     */
    public List<SearchHit> searchVectorOnly(String query, LoginUser user, int topN) {
        if (embeddingStore.isEmpty()) return List.of();
        Embedding queryEmbedding = embedQuery(query);
        Set<Long> allowed = user.isAdmin() ? Set.of() : permissionRepository.findByUserId(user.id()).stream()
                .map(KbPermission::getKnowledgeBaseId).collect(java.util.stream.Collectors.toSet());
        List<LocalVectorStore.Hit> matches = embeddingStore.search(
                queryEmbedding.vector(), topN, properties.getAi().getMinScore(),
                segment -> canAccess(segment.metadata(), user, allowed));
        List<SearchHit> hits = new ArrayList<>();
        for (LocalVectorStore.Hit match : matches) {
            TextSegment segment = match.segment();
            int pi = readInt(segment.metadata(), "pageIndex");
            String hd = segment.metadata().getString("heading");
            String st = segment.metadata().getString("sliceType");
            hits.add(new SearchHit(
                    match.id(),
                    readLong(segment.metadata(), "documentId"),
                    segment.metadata().getString("documentName"),
                    readLong(segment.metadata(), "departmentId"),
                    readInt(segment.metadata(), "chunkIndex"),
                    match.score(),
                    segment.text(),
                    "vector",
                    0.0,
                    pi,
                    hd,
                    st
            ));
        }
        return hits;
    }

    /**
     * 重新解析并索引所有启用文档，供管理员在更换模型后重建索引。
     */
    public int reindexAll() {
        List<KbDocument> documents = documentRepository.findByStatusAndParseStatus(
                DocumentStatus.ENABLED, ParseStatus.PARSED);
        int success = 0;
        for (KbDocument document : documents) {
            try {
                indexDocument(document);
                document.setParseStatus(ParseStatus.PARSED);
                document.setParseMessage(null);
                documentRepository.save(document);
                success++;
            } catch (Exception e) {
                document.markFailed(rootMessage(e));
                documentRepository.save(document);
                log.warn("重建索引失败：{}", document.getTitle(), e);
            }
        }
        return success;
    }

    private Embedding embedQuery(String query) {
        String key = query == null ? "" : query.trim();
        Embedding cached = queryEmbeddingCache.get(key);
        if (cached != null) {
            return cached;
        }
        Embedding embedding = embeddingModel.embed(query).content();
        if (queryEmbeddingCache.size() >= QUERY_CACHE_MAX_SIZE) {
            queryEmbeddingCache.clear();
        }
        queryEmbeddingCache.put(key, embedding);
        return embedding;
    }

    private List<Embedding> embedAll(List<TextSegment> segments) {
        List<Embedding> result = new ArrayList<>(segments.size());
        for (int start = 0; start < segments.size(); start += EMBED_BATCH_SIZE) {
            int end = Math.min(start + EMBED_BATCH_SIZE, segments.size());
            List<Embedding> batch = embeddingModel.embedAll(segments.subList(start, end)).content();
            if (batch == null || batch.size() != end - start) {
                throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "向量模型返回数据异常");
            }
            result.addAll(batch);
        }
        return result;
    }

    private void saveEmbedding(KbChunk chunk, Long documentId, Embedding embedding) {
        KbEmbedding row = new KbEmbedding();
        row.setChunkId(chunk.getId());
        row.setDocumentId(documentId);
        row.setModel(embeddingModel.modelName());
        row.setDimension(embedding.dimension());
        try {
            row.setVectorJson(objectMapper.writeValueAsString(embedding.vector()));
        } catch (Exception e) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "向量序列化失败");
        }
        embeddingRepository.save(row);
    }

    private TextSegment toSegment(KbChunk chunk, KbDocument document) {
        Metadata metadata = new Metadata();
        metadata.put("documentId", document.getId());
        metadata.put("documentName", document.getTitle());
        metadata.put("knowledgeBaseId", document.getKnowledgeBaseId() == null ? 0L : document.getKnowledgeBaseId());
        metadata.put("departmentId", document.getDepartmentId());
        metadata.put("chunkIndex", chunk.getChunkIndex());
        metadata.put("segmentId", chunk.getSegmentId());
        metadata.put("pageIndex", chunk.getPageIndex() == null ? 0 : chunk.getPageIndex());
        metadata.put("heading", chunk.getHeading() == null ? "" : chunk.getHeading());
        metadata.put("sliceType", chunk.getSliceType() == null ? DocumentSlice.SliceType.PARAGRAPH : chunk.getSliceType());
        return TextSegment.from(chunk.getContent(), metadata);
    }

    private boolean canAccess(Metadata metadata, LoginUser user, Set<Long> allowed) {
        if (user.isAdmin()) {
            return true;
        }
        Long kbId = readLong(metadata, "knowledgeBaseId");
        Long deptId = readLong(metadata, "departmentId");

        // 老数据（knowledgeBaseId 为 null 或 0）→ 回退到部门隔离
        if (kbId == null || kbId == 0L) {
            return deptId == null || deptId == 0L || deptId.equals(user.departmentId());
        }

        return allowed.contains(kbId);
    }

    private Long readLong(Metadata metadata, String key) {
        if (!metadata.containsKey(key)) {
            return null;
        }
        try {
            return metadata.getLong(key);
        } catch (Exception e) {
            return null;
        }
    }

    private int readInt(Metadata metadata, String key) {
        if (!metadata.containsKey(key)) {
            return 0;
        }
        try {
            return metadata.getInteger(key);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 超长 TABLE / CODE_BLOCK 的兜底切分：按行累积，每行不切断。
     */
    private List<String> splitLongByLines(String text, int maxCharsPerChunk) {
        List<String> result = new ArrayList<>();
        String[] lines = text.split("\n");
        StringBuilder buf = new StringBuilder();
        for (String line : lines) {
            if (buf.length() + line.length() + 1 > maxCharsPerChunk && buf.length() > 0) {
                result.add(buf.toString().trim());
                buf.setLength(0);
            }
            if (buf.length() > 0) buf.append('\n');
            buf.append(line);
        }
        if (buf.length() > 0) result.add(buf.toString().trim());
        return result.isEmpty() ? List.of(text) : result;
    }

    private Path resolvePath(KbDocument document) {
        Path base = Paths.get(properties.getStorageDir()).toAbsolutePath().normalize();
        Path path = base.resolve(document.getStoredName()).normalize();
        if (!path.startsWith(base)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "文件路径非法");
        }
        return path;
    }

    private String rootMessage(Exception e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    /**
     * 检索命中结果。
     */
    public record SearchHit(
            String segmentId,
            Long documentId,
            String documentName,
            Long departmentId,
            int chunkIndex,
            double score,
            String text,
            /** 召回来源：vector / bm25 / hybrid */
            String retrievalMethod,
            /** RRF 融合后的排名分（仅 hybrid 时有意义，0.0 = 未融合） */
            double rrfScore,
            /** 原始文件物理页码（PDF 从 1 开始；DOCX/TXT 为 0） */
            int pageIndex,
            /** 该片段归属的章节/标题（可为 null） */
            String heading,
            /** 切片类型：paragraph / table / code_block（可为 null 表示旧数据） */
            String sliceType
    ) {
        public SearchHit(String segmentId, Long documentId, String documentName,
                         Long departmentId, int chunkIndex, double score, String text) {
            this(segmentId, documentId, documentName, departmentId, chunkIndex, score, text,
                    "vector", 0.0, 0, null, null);
        }

        /** 兼容旧 11 参数构造（sliceType=null） */
        public SearchHit(String segmentId, Long documentId, String documentName,
                         Long departmentId, int chunkIndex, double score, String text,
                         String retrievalMethod, double rrfScore, int pageIndex, String heading) {
            this(segmentId, documentId, documentName, departmentId, chunkIndex, score, text,
                    retrievalMethod, rrfScore, pageIndex, heading, null);
        }

        public SearchHit withMethod(String method) {
            return new SearchHit(segmentId, documentId, documentName, departmentId,
                    chunkIndex, score, text, method, rrfScore, pageIndex, heading, sliceType);
        }

        public SearchHit withRrf(double rrf) {
            return new SearchHit(segmentId, documentId, documentName, departmentId,
                    chunkIndex, score, text, retrievalMethod, rrf, pageIndex, heading, sliceType);
        }

        /** 拼接友好的"出处"显示，如「数据库原理.pdf 第 3 页 · 3.2 关系代数（表格）」 */
        public String sourceLocation() {
            StringBuilder sb = new StringBuilder();
            if (pageIndex > 0) sb.append("第 ").append(pageIndex).append(" 页");
            if (heading != null && !heading.isBlank()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(heading);
            }
            if (DocumentSlice.SliceType.TABLE.equals(sliceType)) {
                if (sb.length() > 0) sb.append(" ");
                sb.append("（表格）");
            } else if (DocumentSlice.SliceType.CODE_BLOCK.equals(sliceType)) {
                if (sb.length() > 0) sb.append(" ");
                sb.append("（代码块）");
            }
            return sb.toString();
        }
    }
}
