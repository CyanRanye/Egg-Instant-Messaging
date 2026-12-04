# ============================================================
# im-business: EIM 业务服务 · Dockerfile
#
# 构建上下文(Context): im/ 目录(父 POM 根),因此路径以 im/ 为基准。
#   docker build -f im-business/Dockerfile im          (在仓库根目录执行)
#   docker compose 中: context: ../im , dockerfile: im-business/Dockerfile   (compose 文件位于 Docker/)
#
# 依赖链: im-common -> im-business(仅业务模块需要;无需 im-auth 代码)
# ============================================================
FROM maven:3.9-eclipse-temurin-23 AS builder
WORKDIR /build

# 1) 安装 im-common(先只拷贝 POM 以命中依赖缓存)
COPY pom.xml .
COPY im-common/pom.xml ./im-common/
RUN mvn -B dependency:go-offline -pl im-common
COPY im-common ./im-common/
RUN mvn -B clean package -DskipTests -pl im-common

# 2) 编译 im-business
COPY im-business/pom.xml ./im-business/
RUN mvn -B dependency:go-offline -pl im-business
COPY im-business ./im-business/
RUN mvn -B clean package -DskipTests -pl im-business

# ---- 运行阶段: JDK 25 精简运行态 ----
FROM eclipse-temurin:25-jre-alpine
LABEL maintainer="eim"
ENV TZ=Asia/Shanghai
WORKDIR /app
RUN apk add --no-cache tzdata

COPY --from=builder /build/im-business/target/*.jar /app/app.jar

# 上传目录由 compose 挂载命名卷 im-uploads
RUN mkdir -p /app/uploads
VOLUME ["/app/uploads"]

ENTRYPOINT ["sh", "-c", "java \$JAVA_OPTS -jar /app/app.jar"]
EXPOSE 8080