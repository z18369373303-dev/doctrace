package com.sdmu.kb.ai;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.function.Consumer;

/**
 * 本地大模型调用封装。支持同步 chat 和流式 chatStream。
 * 模型不可用时抛出异常，由问答服务切换为检索摘录模式。
 */
@Slf4j
public class LlmClient {

    private final ChatModel chatModel;
    private final StreamingChatModel streamingChatModel;
    private final String modelName;

    public LlmClient(ChatModel chatModel, StreamingChatModel streamingChatModel, String modelName) {
        this.chatModel = chatModel;
        this.streamingChatModel = streamingChatModel;
        this.modelName = modelName;
    }

    public boolean available() {
        return chatModel != null;
    }

    public boolean streamingAvailable() {
        return streamingChatModel != null;
    }

    public String modelName() {
        return modelName;
    }

    /** 同步对话，返回完整回答。 */
    public String chat(List<ChatMessage> messages) {
        if (chatModel == null) {
            throw new IllegalStateException("本地大模型未连接");
        }
        ChatResponse response = chatModel.chat(messages);
        if (response == null || response.aiMessage() == null || response.aiMessage().text() == null) {
            throw new IllegalStateException("本地大模型未返回有效内容");
        }
        return response.aiMessage().text().trim();
    }

    /**
     * 流式对话：每收到一个 token 就回调 tokenConsumer，
     * 完整回答在 onComplete 里给。Ollama 不可用时抛异常由调用方降级。
     */
    public void chatStream(List<ChatMessage> messages,
                           Consumer<String> tokenConsumer,
                           Consumer<String> onComplete,
                           Consumer<Throwable> onError) {
        if (streamingChatModel == null) {
            throw new IllegalStateException("本地大模型流式未连接");
        }
        try {
            streamingChatModel.chat(messages, new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String token) {
                    if (tokenConsumer != null) tokenConsumer.accept(token);
                }

                @Override
                public void onCompleteResponse(ChatResponse response) {
                    String full = response != null && response.aiMessage() != null
                            ? response.aiMessage().text().trim() : "";
                    if (onComplete != null) onComplete.accept(full);
                }

                @Override
                public void onError(Throwable err) {
                    log.warn("流式对话出错：{}", err.getMessage());
                    if (onError != null) onError.accept(err);
                }
            });
        } catch (Exception e) {
            log.warn("流式对话调用失败：{}", e.getMessage());
            if (onError != null) onError.accept(e);
        }
    }
}

