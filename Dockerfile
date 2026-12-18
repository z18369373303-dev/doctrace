# ==================== 构建阶段 ====================
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /app

# 先只拷 pom.xml 解析依赖 —— 缓存层最大化
COPY pom.xml .
RUN mvn dependency:go-offline -B

# 源码
COPY src ./src
RUN mvn package -DskipTests -B -q

# ==================== 运行阶段 ====================
FROM eclipse-temurin:17-jre-alpine AS runtime

# 非 root 用户
RUN addgroup -S app && adduser -S app -G app

# Alpine 时区 + 中文字体（PDF 解析/日志显示需要）
RUN apk add --no-cache tzdata fontconfig ttf-dejavu \
    && cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime \
    && echo "Asia/Shanghai" > /etc/timezone

# 工作目录 + 持久化卷
WORKDIR /app
RUN mkdir -p /app/data/uploads && chown -R app:app /app/data

# 从 build 阶段拷贝 jar
COPY --from=build /app/target/*.jar /app/app.jar

EXPOSE 8080

# 以非 root 用户运行
USER app

ENV JAVA_OPTS="-Xms256m -Xmx768m -XX:+UseG1GC -XX:MaxGCPauseMillis=200"

# Spring profiles 由 docker-compose 的 SPRING_PROFILES_ACTIVE 覆盖
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar --spring.profiles.active=${SPRING_PROFILES_ACTIVE:-docker}"]
