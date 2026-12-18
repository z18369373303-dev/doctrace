package com.sdmu.kb.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * 知识库文档元数据。同一逻辑文档的多个版本共享 groupId，version 递增。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "kb_document", indexes = {
        @Index(name = "idx_doc_group", columnList = "group_id"),
        @Index(name = "idx_doc_department", columnList = "department_id"),
        @Index(name = "idx_doc_uploader", columnList = "uploader_id")
})
public class KbDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false, length = 36)
    private String groupId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;

    /** 相对存储路径：yyyyMM/uuid.ext */
    @Column(name = "stored_name", nullable = false, length = 255)
    private String storedName;

    @Column(name = "file_type", nullable = false, length = 16)
    private String fileType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Column(nullable = false, length = 64)
    private String sha256;

    @Column(name = "department_id", nullable = false)
    private Long departmentId;

    @Column(name = "knowledge_base_id")
    private Long knowledgeBaseId;

    @Column(name = "uploader_id", nullable = false)
    private Long uploaderId;

    @Column(name = "uploader_name", nullable = false, length = 64)
    private String uploaderName;

    @Column(nullable = false)
    private int version = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DocumentStatus status = DocumentStatus.ENABLED;

    @Enumerated(EnumType.STRING)
    @Column(name = "parse_status", nullable = false, length = 16)
    private ParseStatus parseStatus = ParseStatus.PENDING;

    @Column(name = "parse_message", length = 500)
    private String parseMessage;

    @Column(name = "chunk_count", nullable = false)
    private int chunkCount;

    @Column(name = "upload_time", nullable = false)
    private LocalDateTime uploadTime = LocalDateTime.now();

    @Column(name = "update_time", nullable = false)
    private LocalDateTime updateTime = LocalDateTime.now();

    /** 解析失败时保存失败原因，便于管理员排查。 */
    public void markFailed(String message) {
        this.parseStatus = ParseStatus.FAILED;
        this.parseMessage = message != null && message.length() > 480 ? message.substring(0, 480) : message;
        this.updateTime = LocalDateTime.now();
    }
}
