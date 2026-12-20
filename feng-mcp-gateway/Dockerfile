# 使用轻量级 JDK21 运行环境
FROM openjdk:21-slim

# 工作目录
WORKDIR /app

# 复制已经打包好的JAR文件（假设已放在当前目录）
COPY feng-mcp-gateway-0.0.1-SNAPSHOT.jar app.jar

# 暴露应用端口
EXPOSE 8128

# 使用生产环境配置启动应用（sse 传输 + prod 覆盖层；密钥经云平台环境变量注入）
CMD ["java", "-jar", "app.jar", "--spring.profiles.active=sse,prod"]

