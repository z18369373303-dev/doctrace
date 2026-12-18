# 本地验证记录

[返回项目](../README.md) · [操作录屏](walkthrough.mp4)

## 用户能否核对原文？其他人能否看到私人资料？

在隔离的本机 Java 服务上创建两个同院系账号。第一个账号在私人知识库上传[数据库原理复习讲义](database.txt)，提问“联合索引按什么顺序排列？”。服务以原文摘录模式返回《数据库原理复习讲义》，点击引用可核对「1.1 联合索引」。第二个账号未获授权，访问受阻。这个场景仅验证同院系非成员隔离。

![知识库界面](library.png)
![核对课件原文](source.png)

启动应用后，在独立测试环境执行 Node.js 20+ 脚本。脚本会新增测试数据。

```sh
node docs/verify.mjs 8080
```

## 检索能否找到正确的资料？

使用随项目提供的 5 份示例制度、10 个问题，运行 3 轮。若预期文档出现在前 K 条中，该题算作命中。这里的向量来自本地哈希算法，未使用外部模型。

| 方法 | 首条命中 | 前三条命中 |
| --- | --- | --- |
| BM25 | 10/10 | 10/10 |
| 本地哈希向量 | 3/10 | 6/10 |
| RRF 混合检索 | 9/10、8/10、7/10 | 10/10 |

在这组术语明确的问题上，BM25 首条命中最稳定。混合检索排名有波动，原因尚未定位。样本量小，无法推断其他课程上的表现。

另取 10 道差旅问题，10 道都找到了目标文档，展示片段直接包含预期证据的只有 4 道。下一步应检查命中片段与目标条款之间的位置关系。文档命中率不能当作回答准确率。

## 并发请求是否会突破每日配额？

独立 Redis 实例，模拟数据库访问，32 个线程对同一用户发起 100 次配额请求，每轮上限 10 次。修正脚本传参后，连续 5 轮均放行 10 次、拒绝 90 次，计数键均有剩余有效期。该结果仅针对配额服务，不代表整套问答系统的吞吐量。

## 构建与复现

Java 17 本地 Maven 打包成功，33 项测试通过。以下命令要求本机 6379 端口运行独立测试 Redis，端口可替换。

```sh
mvn -B -DbenchPort=6379 verify
```

相关用例见 [QuotaBurstTest](../src/test/java/com/sdmu/kb/chat/QuotaBurstTest.java)、[BenchmarkEvaluatorTest](../src/test/java/com/sdmu/kb/evaluation/BenchmarkEvaluatorTest.java) 和 [TravelPolicyEvidenceTest](../src/test/java/com/sdmu/kb/chat/TravelPolicyEvidenceTest.java)。本次未验证 Docker 整套部署和 Ollama 生成效果。