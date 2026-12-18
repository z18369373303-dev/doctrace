package com.sdmu.kb.async;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 异步任务消息生产者：创建 async_task 记录后发送到 RabbitMQ。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.async.enabled", havingValue = "true")
@RequiredArgsConstructor
public class AsyncTaskProducer {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final AsyncTaskRepository taskRepository;

    /**
     * 发送文档解析任务。幂等：已存在的 PENDING/PROCESSING 任务不重复发送。
     * 运行时 RabbitMQ 不可用时返回 false，调用方应回退到同步解析。
     */
    public boolean sendIndex(Long documentId, Long knowledgeBaseId) {
        AsyncTask task = taskRepository.findByTaskTypeAndEntityId(AsyncTask.TaskType.DOCUMENT_INDEX, documentId)
                .orElseGet(() -> {
                    AsyncTask t = new AsyncTask();
                    t.setTaskType(AsyncTask.TaskType.DOCUMENT_INDEX);
                    t.setEntityId(documentId);
                    t.setDocumentId(documentId);
                    t.setKnowledgeBaseId(knowledgeBaseId);
                    t.setStatus(AsyncTask.Status.PENDING);
                    return taskRepository.save(t);
                });
        if (task.getStatus() == AsyncTask.Status.PROCESSING) {
            log.info("任务 {} 已在处理中，跳过重复发送", task.getId());
            return true;
        }
        task.setStatus(AsyncTask.Status.PROCESSING);
        task.setRetryCount(0);
        task.setUpdatedAt(java.time.LocalDateTime.now());
        taskRepository.save(task);

        TaskMessage msg = new TaskMessage(task.getId(), task.getTaskType(), documentId, knowledgeBaseId);
        if (!publishSafely(RabbitMQConfig.ROUTING_DOC_INDEX, msg, task)) {
            log.warn("RabbitMQ 发送失败，回退到同步解析 path=INDEX docId={}", documentId);
            return false;
        }
        log.info("已发送文档解析任务 taskId={} docId={}", task.getId(), documentId);
        return true;
    }

    /** 发送文档删除任务。运行时不可用时返回 false。 */
    public boolean sendRemove(Long documentId) {
        AsyncTask task = taskRepository.findByTaskTypeAndEntityId(AsyncTask.TaskType.DOCUMENT_REMOVE, documentId)
                .orElseGet(() -> {
                    AsyncTask t = new AsyncTask();
                    t.setTaskType(AsyncTask.TaskType.DOCUMENT_REMOVE);
                    t.setEntityId(documentId);
                    t.setDocumentId(documentId);
                    t.setStatus(AsyncTask.Status.PENDING);
                    return taskRepository.save(t);
                });
        task.setStatus(AsyncTask.Status.PROCESSING);
        task.setUpdatedAt(java.time.LocalDateTime.now());
        taskRepository.save(task);

        TaskMessage msg = new TaskMessage(task.getId(), task.getTaskType(), documentId, null);
        if (!publishSafely(RabbitMQConfig.ROUTING_DOC_REMOVE, msg, task)) {
            log.warn("RabbitMQ 发送失败，回退到同步删除 path=REMOVE docId={}", documentId);
            return false;
        }
        log.info("已发送文档删除任务 taskId={} docId={}", task.getId(), documentId);
        return true;
    }

    /** 死信消费者判定需要重试时，重新投回主队列。 */
    public void resendToMainQueue(AsyncTask task) {
        task.setStatus(AsyncTask.Status.PROCESSING);
        task.setUpdatedAt(java.time.LocalDateTime.now());
        taskRepository.save(task);
        TaskMessage msg = new TaskMessage(task.getId(), task.getTaskType(), task.getDocumentId(), task.getKnowledgeBaseId());
        String routing = task.getTaskType() == AsyncTask.TaskType.DOCUMENT_INDEX
                ? RabbitMQConfig.ROUTING_DOC_INDEX
                : RabbitMQConfig.ROUTING_DOC_REMOVE;
        if (!publishSafely(routing, msg, task)) {
            log.warn("RabbitMQ 重投失败，taskId={} 将保持 PENDING 等待定时重试", task.getId());
            task.setStatus(AsyncTask.Status.PENDING);
            taskRepository.save(task);
        } else {
            log.info("死信重投 taskId={} retryCount={}", task.getId(), task.getRetryCount());
        }
    }

    /**
     * 安全发布消息：捕获所有运行时异常（连接断开、队列删除等），
     * 失败时把 task 改回 PENDING 并记录错误，返回 false。
     */
    private boolean publishSafely(String routing, TaskMessage msg, AsyncTask task) {
        try {
            String body = objectMapper.writeValueAsString(msg);
            rabbitTemplate.convertAndSend(RabbitMQConfig.EXCHANGE, routing, body);
            return true;
        } catch (JsonProcessingException e) {
            log.error("序列化异步任务消息失败 taskId={}: {}", task.getId(), e.getMessage());
            task.markFailed("消息序列化失败: " + e.getMessage());
            taskRepository.save(task);
            return false;
        } catch (RuntimeException e) {
            // AmqpConnectException / AmqpIOException 等：RabbitMQ 运行时不可用
            log.warn("RabbitMQ 运行时不可用 taskId={} routing={}: {}", task.getId(), routing, e.getMessage());
            task.setStatus(AsyncTask.Status.PENDING);
            task.setErrorMsg("RabbitMQ 不可用: " + e.getMessage());
            task.setUpdatedAt(java.time.LocalDateTime.now());
            taskRepository.save(task);
            return false;
        }
    }
}
