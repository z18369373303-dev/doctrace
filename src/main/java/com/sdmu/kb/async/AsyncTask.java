package com.sdmu.kb.async;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 异步任务持久化记录，用于消费失败重试、服务重启恢复与状态追踪。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "async_task", indexes = {
        @Index(name = "idx_task_status", columnList = "status, next_retry_time"),
        @Index(name = "idx_task_entity", columnList = "task_type, entity_id"),
        @Index(name = "idx_task_doc", columnList = "document_id"),
        @Index(name = "idx_task_kb", columnList = "knowledge_base_id")
})
public class AsyncTask {

    public enum TaskType {
        DOCUMENT_INDEX, DOCUMENT_REMOVE
    }

    public enum Status {
        PENDING,       // 已入库，待发送
        PROCESSING,    // 已发送/消费中
        PARSED,        // 成功（仅文档解析类型使用）
        FAILED,        // 超过最大重试
        DLQ,           // 进死信队列
        ARCHIVED       // 完成归档
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_type", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private TaskType taskType;

    @Column(name = "entity_id", nullable = false)
    private Long entityId;

    @Column(name = "document_id")
    private Long documentId;

    @Column(name = "knowledge_base_id")
    private Long knowledgeBaseId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "max_retry", nullable = false)
    private int maxRetry = 5;

    @Column(name = "next_retry_time")
    private LocalDateTime nextRetryTime;

    @Column(name = "error_msg", length = 1000)
    private String errorMsg;

    @Column(name = "payload", columnDefinition = "JSON")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public boolean canRetry() {
        return retryCount < maxRetry;
    }

    public void markFailed(String message) {
        this.status = Status.FAILED;
        this.errorMsg = message != null && message.length() > 980 ? message.substring(0, 980) : message;
        this.updatedAt = LocalDateTime.now();
    }
}
