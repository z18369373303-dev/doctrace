# 在本地使用 Docker Compose

容器配置供本地开发使用。已实测的运行路径是 README 中的 Java 17 本地启动。当前构建机未安装 Docker，未在该机器上验证容器整套启动。

## 启动

在仓库根目录复制 `.env.example` 为 `.env`。为 MySQL 管理员、应用用户、RabbitMQ 和 Grafana 分别设置不同的长随机密码。保留数据库名和应用用户名默认值，初始化 SQL 使用这两个名称。不要提交 .env。

```sh
docker compose config --quiet
docker compose up -d --build
docker compose ps
docker compose logs --tail 60 app
```

打开 [本地站点](http://127.0.0.1:8080/login.html)。Nginx 转发到应用容器。MySQL、Redis 和 RabbitMQ 仅在 Compose 网络内使用。Prometheus 和 Grafana 分别绑定本机 9090、3000 端口。可在 Grafana 中添加数据源 http://prometheus:9090 并导入 docker/grafana/dashboard.json。

## 可选功能

- 将 .env 中的 APP_ASYNC_ENABLED 改为 true 后重建应用容器，启用 RabbitMQ 文档任务。
- 默认 APP_AI_PROVIDER=local，使用本地哈希向量和原文摘录。若要使用 Ollama，先确认本机磁盘与内存足够，按下方命令下载模型，将 APP_AI_PROVIDER 改为 auto 后再重新创建 app。切换向量模型后，请在新知识库重新导入测试资料，避免混用不同维度的向量。

```sh
docker compose --profile ai up -d ollama
docker compose exec ollama ollama pull bge-m3
docker compose exec ollama ollama pull qwen2.5:7b
docker compose --profile ai up -d --force-recreate app
```

## 停止

`docker compose --profile ai down` 停止服务并保留命名卷。请独立备份上传目录和数据库。重新部署前检查 .env、端口占用及卷的写入权限。

