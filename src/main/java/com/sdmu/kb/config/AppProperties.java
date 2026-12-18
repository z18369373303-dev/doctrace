package com.sdmu.kb.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 系统可配置项，统一映射 application.yml 中的 app.* 配置。
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** 上传文件落盘目录 */
    private String storageDir = "./data/uploads";

    /** 首次启动时是否导入示例知识文档 */
    private boolean sampleDataEnabled = true;

    private Ai ai = new Ai();
    private Upload upload = new Upload();
    private Chat chat = new Chat();

    @Data
    public static class Ai {
        /** auto：优先 Ollama，不可用时降级；ollama：强制使用；local：仅使用本地哈希向量 */
        private String provider = "auto";
        private String baseUrl = "http://localhost:11434";
        private String chatModel = "qwen2.5:7b";
        private String embeddingModel = "bge-m3";
        private int timeoutSeconds = 120;
        /** 检索返回片段数 */
        private int maxResults = 6;
        /** 相似度阈值 */
        private double minScore = 0.25;
        private double temperature = 0.2;
        /** 文档切分长度与重叠长度（字符） */
        private int chunkSize = 700;
        private int chunkOverlap = 120;
        /** 混合检索：每条召回通道取 Top N，RRF 融合后取 maxResults */
        private int hybridPerChannelN = 12;
        /** RRF 公式中的平滑常数 k（默认 60） */
        private int hybridRrfK = 60;
        /** BM25 参数 */
        private double bm25K1 = 1.5;
        private double bm25B = 0.75;
    }

    @Data
    public static class Upload {
        private long maxSizeMb = 20;
        private String allowedExtensions = "pdf,doc,docx,txt";

        public Set<String> extensionSet() {
            return Arrays.stream(allowedExtensions.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(String::toLowerCase)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }
    }

    @Data
    public static class Chat {
        /** 普通员工每日提问上限 */
        private int dailyLimit = 50;
    }
}
