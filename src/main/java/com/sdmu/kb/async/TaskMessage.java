package com.sdmu.kb.async;

/**
 * 异步任务消息体。
 */
public record TaskMessage(
        Long taskId,
        AsyncTask.TaskType taskType,
        Long documentId,
        Long knowledgeBaseId
) {}
