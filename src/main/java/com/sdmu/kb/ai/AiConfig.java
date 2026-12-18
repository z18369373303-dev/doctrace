package com.sdmu.kb.ai;

import com.sdmu.kb.config.AppProperties;
import com.sdmu.kb.document.LocalVectorStore;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.model.ollama.OllamaStreamingChatModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 大模型相关 Bean 配置：优先连接本地 Ollama（qwen2.5 + bge-m3），
 * 连接失败时自动降级为本地哈希向量 + 检索摘录模式，保证系统可离线运行。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class AiConfig {

    private final AppProperties properties;

    private volatile Boolean ollamaUsable;

    @Bean
    public EmbeddingModel embeddingModel() {
        AppProperties.Ai ai = properties.getAi();
        if (useOllama()) {
            log.info("向量模型：Ollama / {}", ai.getEmbeddingModel());
            return OllamaEmbeddingModel.builder()
                    .baseUrl(ai.getBaseUrl())
                    .modelName(ai.getEmbeddingModel())
                    .timeout(Duration.ofSeconds(ai.getTimeoutSeconds()))
                    .build();
        }
        log.warn("未检测到可用的 Ollama 服务，向量模型降级为本地哈希模型");
        return new LocalHashEmbeddingModel(384);
    }

    @Bean
    public LocalVectorStore embeddingStore() {
        return new LocalVectorStore();
    }

    @Bean
    public LlmClient llmClient() {
        AppProperties.Ai ai = properties.getAi();
        if (useOllama()) {
            ChatModel chatModel = OllamaChatModel.builder()
                    .baseUrl(ai.getBaseUrl())
                    .modelName(ai.getChatModel())
                    .temperature(ai.getTemperature())
                    .timeout(Duration.ofSeconds(ai.getTimeoutSeconds()))
                    .build();
            StreamingChatModel streamingModel = OllamaStreamingChatModel.builder()
                    .baseUrl(ai.getBaseUrl())
                    .modelName(ai.getChatModel())
                    .temperature(ai.getTemperature())
                    .timeout(Duration.ofSeconds(ai.getTimeoutSeconds()))
                    .build();
            log.info("对话模型：Ollama / {}", ai.getChatModel());
            return new LlmClient(chatModel, streamingModel, ai.getChatModel());
        }
        return new LlmClient(null, null, "extractive");
    }

    private boolean useOllama() {
        String provider = properties.getAi().getProvider() == null
                ? "auto" : properties.getAi().getProvider().toLowerCase();
        if ("local".equals(provider)) {
            return false;
        }
        if (ollamaUsable == null) {
            ollamaUsable = probeOllama();
        }
        if ("ollama".equals(provider)) {
            if (!ollamaUsable) {
                log.warn("配置为强制使用 Ollama，但服务暂不可达，仍将尝试调用");
            }
            return true;
        }
        return ollamaUsable;
    }

    /** 通过 /api/tags 探活，避免在 Ollama 未启动时长时间阻塞。 */
    private boolean probeOllama() {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(2))
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getAi().getBaseUrl() + "/api/tags"))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            boolean ok = response.statusCode() == 200;
            log.info("Ollama 探活结果：{}", ok ? "可用" : "不可用(" + response.statusCode() + ")");
            return ok;
        } catch (Exception e) {
            log.warn("Ollama 探活失败：{}", e.getMessage());
            return false;
        }
    }
}
