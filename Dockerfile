# 使用轻量级 JDK21 运行环境
FROM openjdk:21-slim

# AutoFix 依赖 git 做工作区版本管理；slim 镜像默认不带
RUN apt-get update && apt-get install -y --no-install-recommends \
        git fontconfig fonts-dejavu-core fonts-noto-cjk \
    && rm -rf /var/lib/apt/lists/* \
    && git config --system user.name "autofix-bot" \
    && git config --system user.email "autofix@local"

# 工作目录
WORKDIR /app

# 复制已经打包好的JAR文件（假设已放在当前目录）
COPY feng-ai-agent-0.0.1-SNAPSHOT.jar app.jar

# 暴露应用端口
EXPOSE 8123

# 使用生产环境配置启动应用（application-prod.yml；密钥经云平台环境变量注入）
CMD ["java", "-jar", "app.jar", "--spring.profiles.active=prod"]

