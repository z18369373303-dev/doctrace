package com.sdmu.kb.async;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 服务启动时扫描未完成的异步任务，根据状态恢复到正确的队列。
 * 处理场景：
 *   - PENDING/PROCESSING：服务重启了，重新投回主队列
 *   - FAILED/DLQ/ARCHIVED：忽略（人工介入）
 *   - PARSED：忽略
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.async.enabled", havingValue = "true")
@RequiredArgsConstructor
public class AsyncTaskRecoveryRunner implements CommandLineRunner {

    private final AsyncTaskRepository taskRepository;
    private final AsyncTaskProducer producer;

    @Override
    public void run(String... args) {
        List<AsyncTask> pending = taskRepository.findByStatusIn(List.of(
                AsyncTask.Status.PENDING, AsyncTask.Status.PROCESSING));
        if (pending.isEmpty()) {
            log.info("[AsyncRecovery] 无需恢复的异步任务");
            return;
        }
        log.warn("[AsyncRecovery] 发现 {} 个未完成任务，尝试恢复", pending.size());
        for (AsyncTask task : pending) {
            try {
                if (task.getTaskType() == AsyncTask.TaskType.DOCUMENT_INDEX) {
                    producer.sendIndex(task.getDocumentId(), task.getKnowledgeBaseId());
                } else if (task.getTaskType() == AsyncTask.TaskType.DOCUMENT_REMOVE) {
                    producer.sendRemove(task.getDocumentId());
                }
            } catch (Exception e) {
                log.error("[AsyncRecovery] 恢复 taskId={} 失败：{}", task.getId(), e.getMessage());
            }
        }
    }
}
