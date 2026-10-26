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

# ---- 运行阶段 ----
FROM node:22-slim
WORKDIR /app
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates libatomic1 tzdata \
    && rm -rf /var/lib/apt/lists/*
ENV TZ=Asia/Shanghai
COPY --from=builder /app .

EXPOSE 3350
# 媒体 RTC 端口段(RocketMQ 无关,属 SFU 媒体流)
EXPOSE 40000-49999/udp
CMD ["node", "server.js"]