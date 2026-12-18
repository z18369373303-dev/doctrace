package com.sdmu.kb.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 文档切分后的文本片段，对应 LangChain4j 的 TextSegment。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "kb_chunk", indexes = {
        @Index(name = "idx_chunk_document", columnList = "document_id")
})
public class KbChunk {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "document_id", nullable = false)
    private Long documentId;

    @Column(name = "chunk_index", nullable = false)
    private int chunkIndex;

    @Lob
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "char_count", nullable = false)
    private int charCount;

    /** 向量库中的片段主键，对应 LangChain4j TextSegment 的 segmentId */
    @Column(name = "segment_id", nullable = false, unique = true, length = 64)
    private String segmentId;

    /** 原始文件中的页码（PDF 从 1 开始；DOCX/TXT 为 0） */
    @Column(name = "page_index")
    private Integer pageIndex;

    /** 该片段归属的章节/标题（TextExtractor 在切片阶段识别） */
    @Column(name = "heading", length = 200)
    private String heading;

    /** 切片类型：paragraph（正文）/ table（结构化表格）/ code_block（完整代码块） */
    @Column(name = "slice_type", length = 50)
    private String sliceType;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
