# ============================================================
# sfu-server: EIM 直播 SFU 媒体服务(mediasoup + ws)
# 上下文: 仓库根目录 sfu-server/(与 im/ 平级)
# ============================================================
# ---- 构建阶段: 编译 mediasoup 原生模块 ----
FROM node:22-slim AS builder
WORKDIR /app
RUN apt-get update \
    && apt-get install -y --no-install-recommends python3 make g++ \
    && rm -rf /var/lib/apt/lists/*
COPY package*.json ./
RUN npm install --registry=https://registry.npmmirror.com || npm install
COPY . .
# TypeScript 源码在 src/，下面这步产出 dist/server.js；devDependencies 里的 tsc 只在构建阶段需要
RUN npm run build

# ---- 运行阶段 ----
FROM node:22-slim
WORKDIR /app
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates libatomic1 tzdata \
    && rm -rf /var/lib/apt/lists/*
ENV TZ=Asia/Shanghai
COPY --from=builder /app .

EXPOSE 3350
# 媒体 RTC 端口段：UDP 为主，TCP 为 UDP 被防火墙/企业网丢弃时的回退通道。
# 两者必须同时暴露（并在 compose 里同时映射），否则 enableTcp 只是摆设
EXPOSE 40000-49999/udp
EXPOSE 40000-49999/tcp
# 容器内探活：/healthz 与信令同端口，无存活 worker 时返回 503
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD node -e "fetch('http://127.0.0.1:3350/healthz').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"
CMD ["node", "dist/server.js"]