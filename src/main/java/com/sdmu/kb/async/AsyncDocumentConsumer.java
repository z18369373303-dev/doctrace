package com.sdmu.kb.async;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.document.DocumentService;
import com.sdmu.kb.document.KbDocument;
import com.sdmu.kb.document.KbDocumentRepository;
import com.sdmu.kb.document.ParseStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.LocalDateTime;

/**
 * 异步文档任务消费者。
 *
 * 主消费者：失败时 basicReject(requeue=false) → 进 DLX
 * 死信消费者：重试计数，未超限则重新投回主队列（basicAck），超限标 FAILED
 * 启动恢复：ProcessRestartRunner 扫描 PROCESSING/PENDING 重发
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.async.enabled", havingValue = "true")
@RequiredArgsConstructor
public class AsyncDocumentConsumer {

    private final ObjectMapper objectMapper;
    private final AsyncTaskRepository taskRepository;
    private final KbDocumentRepository documentRepository;
    private final DocumentService documentService;
    private final AsyncTaskProducer producer;

    @Value("${app.async.retry-interval-ms:30000}")
    private long retryIntervalMs;

    @RabbitListener(queues = RabbitMQConfig.QUEUE_DOC_INDEX)
    public void onIndex(Message raw, Channel channel) throws IOException {
        TaskMessage msg = parse(raw);
        long deliveryTag = raw.getMessageProperties().getDeliveryTag();
        log.info("[主队列] 收到 doc.index taskId={} docId={}", msg.taskId(), msg.documentId());

        AsyncTask task = taskRepository.findById(msg.taskId()).orElse(null);
        if (task == null) {
            log.warn("任务记录 taskId={} 不存在，丢弃", msg.taskId());
            channel.basicAck(deliveryTag, false);
            return;
        }
        if (task.getStatus() == AsyncTask.Status.PARSED
                || task.getStatus() == AsyncTask.Status.FAILED
                || task.getStatus() == AsyncTask.Status.ARCHIVED) {
            log.info("任务 taskId={} 状态={}，已处理过，幂等跳过", task.getId(), task.getStatus());
            channel.basicAck(deliveryTag, false);
            return;
        }

        KbDocument doc = documentRepository.findById(msg.documentId()).orElse(null);
        if (doc == null) {
            task.markFailed("文档不存在：" + msg.documentId());
            task.setStatus(AsyncTask.Status.ARCHIVED);
            taskRepository.save(task);
            channel.basicAck(deliveryTag, false);
            return;
        }
        if (doc.getParseStatus() == ParseStatus.PARSED) {
            log.info("文档 docId={} 已解析，幂等跳过", doc.getId());
            channel.basicAck(deliveryTag, false);
            return;
        }

        try {
            documentService.doParseAndIndex(doc);
            task.setStatus(AsyncTask.Status.PARSED);
            task.setErrorMsg(null);
            task.setUpdatedAt(LocalDateTime.now());
            taskRepository.save(task);
            channel.basicAck(deliveryTag, false);
            log.info("[主队列] 文档 docId={} 解析成功，taskId={}", doc.getId(), task.getId());
        } catch (BusinessException e) {
            task.markFailed(e.getMessage());
            taskRepository.save(task);
            channel.basicReject(deliveryTag, false);
        } catch (Exception e) {
            log.error("[主队列] 解析异常 taskId={}: {}", task.getId(), e.getMessage(), e);
            task.setRetryCount(task.getRetryCount() + 1);
            task.setErrorMsg(rootMessage(e));
            task.setUpdatedAt(LocalDateTime.now());
            taskRepository.save(task);
            channel.basicReject(deliveryTag, false);
        }
    }

    @RabbitListener(queues = RabbitMQConfig.QUEUE_DOC_INDEX_DLQ)
    @Transactional
    public void onIndexDlq(Message raw, Channel channel) throws IOException {
        TaskMessage msg = parse(raw);
        long deliveryTag = raw.getMessageProperties().getDeliveryTag();
        log.info("[死信队列] 收到 taskId={} docId={}", msg.taskId(), msg.documentId());

        AsyncTask task = taskRepository.findById(msg.taskId()).orElse(null);
        if (task == null) {
            channel.basicAck(deliveryTag, false);
            return;
        }
        task.setRetryCount(task.getRetryCount() + 1);

        if (!task.canRetry()) {
            log.warn("[死信队列] taskId={} 超过最大重试 {} 次，标记 FAILED", task.getId(), task.getMaxRetry());
            task.markFailed("超过最大重试次数：" + task.getMaxRetry());
            task.setStatus(AsyncTask.Status.FAILED);
            taskRepository.save(task);
            channel.basicAck(deliveryTag, false);
            return;
        }

        long delayMs = (long) Math.pow(2, task.getRetryCount()) * retryIntervalMs;
        task.setNextRetryTime(LocalDateTime.now().plusNanos(delayMs * 1_000_000));
        task.setStatus(AsyncTask.Status.PENDING);
        taskRepository.save(task);

        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        producer.resendToMainQueue(task);
        channel.basicAck(deliveryTag, false);
        log.info("[死信队列] taskId={} 第 {} 次重试已投回主队列，延迟 {}ms", task.getId(), task.getRetryCount(), delayMs);
    }

    @RabbitListener(queues = RabbitMQConfig.QUEUE_DOC_REMOVE)
    public void onRemove(Message raw, Channel channel) throws IOException {
        TaskMessage msg = parse(raw);
        long deliveryTag = raw.getMessageProperties().getDeliveryTag();
        log.info("[删除队列] 收到 doc.remove taskId={} docId={}", msg.taskId(), msg.documentId());
        AsyncTask task = taskRepository.findById(msg.taskId()).orElse(null);
        if (task == null) {
            channel.basicAck(deliveryTag, false);
            return;
        }
        try {
            documentService.doRemoveIndex(msg.documentId());
            task.setStatus(AsyncTask.Status.ARCHIVED);
            task.setUpdatedAt(LocalDateTime.now());
            taskRepository.save(task);
            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            task.markFailed(rootMessage(e));
            taskRepository.save(task);
            channel.basicReject(deliveryTag, false);
        }
    }

    private TaskMessage parse(Message raw) {
        try {
            return objectMapper.readValue(raw.getBody(), TaskMessage.class);
        } catch (Exception e) {
            log.error("反序列化消息失败：{}", e.getMessage());
            return null;
        }
    }

    private String rootMessage(Exception e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        return cause.getMessage();
    }
}
