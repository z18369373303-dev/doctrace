package com.sdmu.kb.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 业务级 Micrometer 指标注册：供 Prometheus 抓取。
 * ChatService 在 ask() 里用 doc_trace_chat_ask_latency_seconds Timer 记录延迟。
 */
@Configuration
public class MetricsConfig {

    @Bean
    public Timer chatAskTimer(MeterRegistry registry) {
        return Timer.builder("doc_trace_chat_ask_latency_seconds")
                .description("一次 RAG 问答请求的完整耗时（ms / 1000）")
                .publishPercentiles(0.5, 0.75, 0.95, 0.99)
                .publishPercentileHistogram()
                .register(registry);
    }
}
