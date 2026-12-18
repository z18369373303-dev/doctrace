# 知章 DocTrace · 校园知识库与问答平台

[在线检索演示](https://z18369373303-dev.github.io/doctrace/) · [系统操作录屏](docs/walkthrough.mp4) · [本地运行](#本地运行) · [验证记录](docs/verification.md)

复习数据库时，学生问“联合索引按什么顺序排列？”知章从有权限的课程资料中查找片段，返回出处。点击「片段」可以核对课件原文，PDF 还可以按页定位。

![本地运行的知章问答页，展示联合索引的出处](docs/chat.png)

网页演示用浏览器检索 9 页自编讲义，无需账号。截图与录屏来自本地运行的 Java 服务，使用原文摘录模式。完整应用支持上传、成员管理和可选的本地大模型。

## 一次问答经过哪些环节

```mermaid
flowchart TD
    U[学生] -->|上传课件| D[文档校验与去重]
    D -->|同步| P[解析页码和章节]
    D -->|可选| Q[RabbitMQ 索引队列]
    Q --> P
    P --> S[正文 / 表格 / 代码块]
    S --> DB[(MySQL 文档与片段)]
    S --> I[关键词与内存向量索引]
    U -->|提问| C[配额与成员权限]
    C --- R[(Redis 计数)]
    C --> K[BM25]
    C --> V[向量查询]
    I --> K
    I --> V
    K --> F[RRF 排名融合与去重]
    V --> F
    F --> M[可选 Ollama 生成]
    F -->|无模型| T[授权原文摘录]
    M -->|异常或引用无效| T
    M -->|引用编号有效| A[回答与引用]
    T --> A
    A -->|核对出处| DB
```

| 业务问题 | 实现与边界 |
|---|---|
| 代码和表格被截断 | 识别 Markdown 表格与代码块，保留整体。PDF 按页记录来源，DOCX 和 TXT 提取章节标题。|
| 多个小组使用相同关键词 | 对已绑定知识库的资料按成员权限筛选。读取片段、下载原文时再次校验权限。|
| 消息中间件暂时不可用 | 异步模式下发布失败可切回同步处理。重启时重新调度待处理及处理中断的任务。|
| 模型生成的引用无效 | 校验本轮引用编号，失败则展示授权摘录。编号合法仍需对照原文核实内容。|
| 问答额度计数未过期 | 用 Lua 一次执行计数与首次设置有效期，以数字传入秒数。Redis 异常时改查问答记录。|

[查看资料列表](docs/library.png) · [查看引用弹窗](docs/source.png) · [检索实现](src/main/java/com/sdmu/kb/document/HybridSearcher.java) · [配额实现](src/main/java/com/sdmu/kb/chat/DailyQuotaService.java)

## 本地运行

使用 JDK 17 和 Maven 3.9。以下命令将服务绑定到本机，使用本地测试数据库和哈希向量。无需模型密钥。首次构建需要下载依赖。

```sh
mvn -B package
java -jar target/knowledge-base-system-1.0.0.jar --spring.profiles.active=h2 --server.address=127.0.0.1 --app.ai.provider=local --app.cache.redis-enabled=false --spring.data.redis.port=16379
```

1. 打开 [本机登录页](http://127.0.0.1:8080/login.html)，注册测试账号。
2. 创建一个私人知识库，上传 [示例课件](docs/database.txt)。
3. 提问“联合索引按什么顺序排列？”，从引用列表中打开「片段」，核对第 1.1 节。

也可在另一个终端运行 `node docs/verify.mjs 8080`。需要 Node.js 20 以上。脚本会在本地创建两个测试账号、一个私有库和一份课件，请使用独立的测试环境。

## Docker Compose

[配置及启动说明](docs/deployment.md) 涵盖 MySQL、Redis、RabbitMQ、Nginx、监控和可选模型。默认仅开放本机访问。请勿将开发配置和公开注册入口直接用于存放真实院系资料。

## 代码入口

| 目录 | 内容 |
|---|---|
| [document](src/main/java/com/sdmu/kb/document) | 文件校验、解析、切分、检索与原文读取 |
| [knowledgebase](src/main/java/com/sdmu/kb/knowledgebase) | 知识库与成员角色 |
| [chat](src/main/java/com/sdmu/kb/chat) | 多轮会话、配额、引用校验、SSE |
| [evaluation](src/main/java/com/sdmu/kb/evaluation) | 对比三种检索方式的文档命中与排名 |
| [测试代码](src/test/java/com/sdmu/kb) | 检索、引用、配额、文件和权限回归 |
| [浏览器界面](src/main/resources/static) | Spring Boot 提供的完整前端 |

根目录的 `index.html` 是 GitHub Pages 演示页。Java 应用提供的完整前端在 `src/main/resources/static`。

