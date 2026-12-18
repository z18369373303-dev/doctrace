package com.sdmu.kb.evaluation;

import com.sdmu.kb.auth.AuthContext;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 检索效果评估端点：对内置评估集分别跑 BM25 / Vector / Hybrid 三种模式，
 * 返回 recall@N 与 MRR 对比报告。
 */
@RestController
@RequestMapping("/api/benchmark")
@RequiredArgsConstructor
public class BenchmarkController {

    private final BenchmarkEvaluator evaluator;

    /**
     * 跑内置评估集，返回三种检索模式的对比报告。
     *
     *   GET /api/benchmark/run?topN=5
     *   GET /api/benchmark/run?topN=10
     */
    @GetMapping("/run")
    public ApiResponse<BenchmarkEvaluator.SummaryResult> run(
            @RequestParam(defaultValue = "5") int topN,
            jakarta.servlet.http.HttpSession session) {
        LoginUser user = AuthContext.require(session);
        List<BenchmarkEvaluator.BenchmarkCase> cases = builtinCases();
        BenchmarkEvaluator.SummaryResult summary = evaluator.runSuite(cases, user, topN);
        return ApiResponse.ok(summary);
    }

    /** 返回内置评估集概览（不跑评估，只看有哪些问题和期望文档）。 */
    @GetMapping("/cases")
    public ApiResponse<List<BenchmarkEvaluator.BenchmarkCase>> cases() {
        return ApiResponse.ok(builtinCases());
    }

    // ---------- 内置评估集 ----------
    //
    // 期望文档 ID 来自 kb_document 表里的真实数据（Stage 8 上传的测试资料）：
    //   id=12  stage8-v2（旧）
    //   id=13  stage8-4-slice
    //   id=14  stage8-v2（11 chunk，包含完整 Markdown 表格）
    //   id=15  stage8-final-v5（4 slice，含 code_block + table）
    //
    // 每条 case 的 expectedDocIds 是"期望能命中的文档 ID 列表"。
    // 评估器只要 topN 内命中其中之一就算 recall@N = 1。

    private List<BenchmarkEvaluator.BenchmarkCase> builtinCases() {
        return List.of(
                // ===== 精确关键词匹配类（BM25 应该擅长） =====
                new BenchmarkEvaluator.BenchmarkCase(
                        "Spring Boot 的 @Configuration 注解怎么用？",
                        List.of(15L, 13L),
                        "精确关键词：@Configuration 注解 → code_block"
                ),
                new BenchmarkEvaluator.BenchmarkCase(
                        "数据库连接池 maximumPoolSize 默认多少？",
                        List.of(15L, 14L),
                        "精确关键词：maximumPoolSize → table"
                ),
                new BenchmarkEvaluator.BenchmarkCase(
                        "Docker Compose 怎么启动服务？",
                        List.of(14L, 15L, 13L),
                        "精确关键词：Docker Compose"
                ),
                new BenchmarkEvaluator.BenchmarkCase(
                        "connectionTimeout 连接超时默认多少毫秒？",
                        List.of(14L, 15L),
                        "精确关键词：connectionTimeout → table"
                ),

                // ===== 语义相近类（向量应该擅长） =====
                new BenchmarkEvaluator.BenchmarkCase(
                        "用 Java 配置类注册一个 Bean",
                        List.of(15L, 13L),
                        "语义：注册 Bean → @Configuration code_block"
                ),
                new BenchmarkEvaluator.BenchmarkCase(
                        "Spring Boot 有哪些常用注解？",
                        List.of(15L, 13L, 12L),
                        "语义：常用注解"
                ),

                // ===== 长文档结构类（Hybrid 应该双路召回） =====
                new BenchmarkEvaluator.BenchmarkCase(
                        "知道系统用什么做混合检索吗？",
                        List.of(12L, 13L),
                        "结构：混合检索算法 → 旧资料"
                ),
                new BenchmarkEvaluator.BenchmarkCase(
                        "知章系统用 LangChain4j 吗？",
                        List.of(14L, 12L),
                        "事实验证：LangChain4j"
                ),
                new BenchmarkEvaluator.BenchmarkCase(
                        "minimumIdle 连接池最小空闲数是多少？",
                        List.of(14L, 15L),
                        "精确 + 语义双路 → table"
                ),
                new BenchmarkEvaluator.BenchmarkCase(
                        "后端框架用的是 Spring Boot 哪个版本？",
                        List.of(15L, 13L),
                        "版本号精确匹配"
                )
        );
    }
}
