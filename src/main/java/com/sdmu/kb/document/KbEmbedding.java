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
 * 向量索引元数据：保存每个文本片段的向量、维度与模型名称，服务重启时据此恢复向量库。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "kb_embedding", indexes = {
        @Index(name = "idx_embedding_chunk", columnList = "chunk_id"),
        @Index(name = "idx_embedding_document", columnList = "document_id")
})
public class KbEmbedding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "chunk_id", nullable = false, unique = true)
    private Long chunkId;

    @Column(name = "document_id", nullable = false)
    private Long documentId;

    @Column(nullable = false, length = 64)
    private String model;

    @Column(nullable = false)
    private int dimension;

    /** JSON 数组形式的浮点向量 */
    @Lob
    @Column(name = "vector_json", nullable = false, columnDefinition = "LONGTEXT")
    private String vectorJson;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
