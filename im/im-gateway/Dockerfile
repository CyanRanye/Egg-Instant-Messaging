# ============================================================
# im-gateway: EIM 网关服务 · Dockerfile
#
# 构建上下文(Context): im/ 目录(父 POM 根),因此路径以 im/ 为基准。
#   docker build -f im-gateway/Dockerfile im          (在仓库根目录执行)
#   docker compose 中: context: ../im , dockerfile: im-gateway/Dockerfile   (compose 文件位于 Docker/)
#
# 注: 证书 keystore.p12 位于 im-gateway/src/main/resources/cert/,
#     随 jar 打入 classpath,运行阶段无需再挂载。
# ============================================================
FROM maven:3.9-eclipse-temurin-23 AS builder
WORKDIR /build

# 1) 安装 im-common(先只拷贝 POM 以命中依赖缓存)
COPY pom.xml .
COPY im-common/pom.xml ./im-common/
RUN mvn -B dependency:go-offline -pl im-common
COPY im-common ./im-common/
RUN mvn -B clean package -DskipTests -pl im-common

# 2) 编译 im-gateway
COPY im-gateway/pom.xml ./im-gateway/
RUN mvn -B dependency:go-offline -pl im-gateway
COPY im-gateway ./im-gateway/
RUN mvn -B clean package -DskipTests -pl im-gateway

# ---- 运行阶段: JDK 23 精简运行态 ----
FROM eclipse-temurin:25-jre-alpine
LABEL maintainer="eim"
ENV TZ=Asia/Shanghai
WORKDIR /app
RUN apk add --no-cache tzdata

COPY --from=builder /build/im-gateway/target/*.jar /app/app.jar
ENTRYPOINT ["sh", "-c", "java \$JAVA_OPTS -jar /app/app.jar"]
EXPOSE 8443