# ============================================================
# im-auth: EIM 认证服务 · Dockerfile
#
# 构建上下文(Context): im/ 目录(父 POM 根),因此路径以 im/ 为基准。
#   docker build -f im-auth/Dockerfile im          (在仓库根目录执行)
#   docker compose 中: context: ../im , dockerfile: im-auth/Dockerfile   (compose 文件位于 Docker/)
#
# 依赖链: im-common(公共模块)-> im-auth,此处统一编译以共享缓存
# ============================================================
FROM maven:3.9-eclipse-temurin-23 AS builder
WORKDIR /build

# 1) 安装 im-common(先只拷贝 POM 以命中依赖缓存)
COPY pom.xml .
COPY im-common/pom.xml ./im-common/
RUN mvn -B dependency:go-offline -pl im-common
COPY im-common ./im-common/
RUN mvn -B clean package -DskipTests -pl im-common

# 2) 编译 im-auth(依赖 im-common 的上一步产物)
COPY im-auth/pom.xml ./im-auth/
RUN mvn -B dependency:go-offline -pl im-auth
COPY im-auth ./im-auth/
RUN mvn -B clean package -DskipTests -pl im-auth

# ---- 运行阶段: JDK 25 精简运行态 ----
FROM eclipse-temurin:25-jre-alpine
LABEL maintainer="eim"
ENV TZ=Asia/Shanghai
WORKDIR /app
RUN apk add --no-cache tzdata

COPY --from=builder /build/im-auth/target/*.jar /app/app.jar
ENTRYPOINT ["sh", "-c", "java \$JAVA_OPTS -jar /app/app.jar"]
EXPOSE 8081