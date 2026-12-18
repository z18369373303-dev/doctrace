package com.sdmu.kb.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * springdoc-openapi 配置 —— Swagger UI + /v3/api-docs。
 * 访问：
 *   Swagger UI: http://localhost:8080/swagger-ui.html
 *   OpenAPI JSON: http://localhost:8080/v3/api-docs
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("知章 DocTrace API")
                        .version("1.0.0")
                        .description("""
                                校园智能知识库 RAG 问答平台 —— 后端 REST API。

                                核心能力：
                                - 课程知识库管理 + 成员权限隔离
                                - 多格式文档解析（PDF / DOCX / TXT），智能切分 paragraph / table / code_block
                                - 混合检索：BM25 + 向量 + RRF(k=60) 排名融合
                                - 引用溯源：PDF 物理页码 + DOCX/TXT 章节标题 + 片段类型
                                - RabbitMQ 异步索引 + Redis 配额限流（均支持自动降级）
                                - 会话记忆三层压缩（动态裁剪 → LLM 摘要 → SSE 流式）
                                - 原文跳转：PDF iframe #page=N 锚点自动翻页

                                """))
                .addSecurityItem(new SecurityRequirement().addList("session-cookie"))
                .components(new Components()
                        .addSecuritySchemes("session-cookie", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("JSESSIONID")
                                .description("基于 HttpSession 的登录态（登录接口 Set-Cookie 返回）")));
    }
}
