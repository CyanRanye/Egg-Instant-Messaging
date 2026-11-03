<h1 align="center">EIM 即时通讯平台</h1>

<p align="center">
  <img src="https://img.shields.io/badge/License-MIT-3DA639?logo=opensourceinitiative&logoColor=white" alt="License">
  <img src="https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white" alt="Java">
  <img src="https://img.shields.io/badge/Spring_Boot-4.0.6-6DB33F?logo=springboot&logoColor=white" alt="Spring Boot">
  <img src="https://img.shields.io/badge/Spring_Cloud-2025.1.2-6DB33F?logo=spring&logoColor=white" alt="Spring Cloud">
  <img src="https://img.shields.io/badge/Spring_Cloud_Alibaba-2025.1.0-FF6A00?logo=alibabacloud&logoColor=white" alt="Spring Cloud Alibaba">
  <img src="https://img.shields.io/badge/Nacos-3.x-1E9FFF?logo=alibabacloud&logoColor=white" alt="Nacos">
  <img src="https://img.shields.io/badge/Sentinel-限流熔断-FF6A00?logo=alibabacloud&logoColor=white" alt="Sentinel">
  <img src="https://img.shields.io/badge/RocketMQ-5.x-D77310?logo=apacherocketmq&logoColor=white" alt="RocketMQ">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white" alt="MySQL">
  <img src="https://img.shields.io/badge/Redis-5.x-DC382D?logo=redis&logoColor=white" alt="Redis">
  <img src="https://img.shields.io/badge/SeaweedFS-4.51-4B8BBE?logo=seaweedfs&logoColor=white" alt="SeaweedFS">
  <img src="https://img.shields.io/badge/Nginx-1.30-009639?logo=nginx&logoColor=white" alt="Nginx">
  <img src="https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white" alt="Docker">
  <img src="https://img.shields.io/badge/Vue-3.5-42B883?logo=vuedotjs&logoColor=white" alt="Vue">
  <img src="https://img.shields.io/badge/Vite-8-646CFF?logo=vite&logoColor=white" alt="Vite">
  <img src="https://img.shields.io/badge/Electron-34-47848F?logo=electron&logoColor=white" alt="Electron">
</p>

<p align="center">
  基于 <b>Spring Cloud Alibaba 微服务 + Vue 3 + Electron</b> 的即时通讯平台，覆盖文字 / 图片消息、群聊、广场内容社区、语音通话、直播、屏幕录制、远程控制，以及基于火山方舟的 AI 对话与对话助手，提供 Windows 桌面端安装包与 Docker 一键部署。
</p>

## 能力矩阵

| 即时通讯 | 实时协作 | 平台能力 | 工程质量 |
| --- | --- | --- | --- |
| 私聊 / 群聊 / 世界频道 | 语音通话（WebRTC P2P） | AI 对话 / 对话助手（火山方舟 Ark） | HTTP 压测 4,300 QPS / 0 错误 |
| 图片 / 文件 / 表情 | 视频直播（SFU simulcast） | 敏感词过滤（Aho-Corasick） | WS 压测 32,158 稳定连接 |
| 匿名匹配 / 临时聊天室 | 屏幕共享 / 远程控屏 | IP 属地 / IP 黑名单 | 群聊扇出 60,000 帧/s |
| 消息撤回 / 消息收集 / 对话助手 | 位置共享 | 服务监控（CPU / 内存 / JVM / GC） | Docker Compose 一键部署 |

> 完整压测方法与数据见 [`压测报告.md`](压测报告.md)。

---

## 目录

<table>
<tr><td valign="top" width="33%">

**入门**

- [功能总览](#一功能总览)
- [技术栈](#二技术栈)
- [快速开始](#九快速开始)

</td><td valign="top" width="33%">

**架构设计**

- [系统架构](#三系统架构)
- [微服务模块](#四微服务模块)
- [核心流程设计](#五核心流程设计)
- [数据库设计](#六数据库设计)

</td><td valign="top" width="33%">

**部署与运维**

- [目录结构](#七目录结构)
- [Docker 一键部署](#八docker-一键部署)
- [配置说明](#十配置说明)
- [安全设计](#十一安全设计)
- [常见问题](#十二常见问题)

</td></tr>
</table>

---

## 一、功能总览

### 1. 即时通讯核心

| 功能 | 说明 |
| --- | --- |
| 私聊 | 文字 / 图片消息，支持撤回、正在输入提示、未读计数；异步落库、多连接投递、一键清除未读 |
| 群聊 | 建群、入群申请审批、群成员管理、群消息广播；服务端批量落库（500 条/事务）并按群分组批量扇出 |
| 世界大厅 | 全局公开聊天频道 |
| 匿名匹配 | 全局匹配池（默认 3000）+ 排队队列（默认 200）的陌生人匿名聊天，池满排队并显示前方人数 |
| 临时聊天室 | 按房间号加入的临时会话 |
| 敏感词过滤 | 私聊/群聊/世界大厅/匿名匹配/临时聊天室全文本通道在后端统一敏感词打码 |

### 2. 社交与内容

| 功能 | 说明 |
| --- | --- |
| 好友系统 | 好友申请 / 同意 / 拒绝、好友分组、备注 |
| 广场 | 面向所有用户的内容社区：任意用户发帖，正文可配最多 9 张图片（九宫格）或一条语音，图片与语音互斥；可见范围分公开、仅限好友、私密；帖子与留言都展示 IP 属地，留言独立成表并按帖子分页加载 |
| 灵魂匹配 | 匿名匹配交友 |

### 3. 实时协作（WebRTC / 流媒体)

| 功能 | 说明 |
| --- | --- |
| 语音通话 | 信令经 WebSocket 转发，信令连接为**账号级常驻**，通话期间前端全屏锁定；一对一通话**先拨先占**,后拨一律 `user_busy`,不会出现多人同时振铃。媒体面有两种形态：内网 WebRTC P2P 直连，或经腾讯云 TRTC 中转，由 `im.rtc.mode` 决定 |
| 语音聊天室 | 多人语音房间；媒体面同样有内网与腾讯云 TRTC 两种形态 |
| 视频直播 | 主播推流 / 观众观看。内网为 SFU 架构（主播 simulcast 三层推流，观众可选 自动/1080P/720P/480P 清晰度挡位);TRTC 形态下主播推一路主流 + 小流，观众可选 自动/高清/流畅 |
| 位置共享 | 实时位置共享（接入百度地图) |
| 远程控制 | 远程控屏信令转发 |
| 屏幕录制 | 浏览器 / Electron 端屏幕 + 系统音频录制 |

### 4. 效率工具

| 功能 | 说明 |
| --- | --- |
| 文件传输 | 点对点 / 服务端中转文件 |
| AI 对话 | 流式（SSE）多模型对话，经火山方舟 Ark 接入。模型清单来自 `ai_model` 表，控制台可增删与启停，新增模型无需改代码或重启；每行对应一个 Ark 推理接入点，前端按 `model` 参数切换 |
| 对话小助手 | 私聊中取最近 N 条记录（可选 10 / 20 档）加上自己的提问，流式给出可直接发送的回复建议。只产出文本，不代发 |
| 群聊助手 | 把一段群聊压缩成「发生了什么 / 需要你回应 / 决定与待办」，@ 你的消息由程序预先筛出前置。同样不参与发言 |

### 5. 平台运营

| 功能 | 说明 |
| --- | --- |
| 用户体系 | 用户名 / 邮箱验证码注册登录、个人资料、等级头衔 |
| 举报 / 反馈 | 用户举报审核、用户反馈采纳 |
| 管理后台 | 用户管理、封禁、举报审核、反馈处理、数据看板（Chart.js）、AI 模型与角色配置 |
| IP黑名单 | 动态封禁客户端IP |
| 服务监控 | 服务器 CPU / 内存 / 磁盘 / JVM 堆 + 各 WebSocket 通道实时连接数 |

---

## 二、技术栈

### 后端

| 分类 | 技术 |
| --- | --- |
| 基础框架 | Spring Boot 4.0.6、Spring Cloud 2025.1.2、Spring Cloud Alibaba 2025.1.0.0 |
| 运行环境 | JDK 25(开启**虚拟线程**) |
| 微服务组件 | Nacos(注册 / 配置中心)、Spring Cloud Gateway(响应式网关)、Sentinel(限流)、Nginx(统一入口:TLS 终结 / IP 黑名单 / 连接与握手限流) |
| 消息中间件 | RocketMQ(私聊异步持久化、群聊批量落库与扩散）；发送侧统一经反压闸门，过载快速失败而非排队 |
| 缓存 / 订阅 | Redis(跨节点消息、在线状态、未读计数、用户→节点路由、IP 黑名单缓存) |
| 本地缓存 | Caffeine(私聊好友关系) |
| 数据访问 | Spring Data JPA(Hibernate)、MySQL 8、Hibernate SQL 日志 |
| 对象存储 | SeaweedFS 4.51(S3 协议)、AWS SDK v2、path-style、启动健康检查 + 本地回退 |
| 日志 | Logback 控制台 + 可选 8 小时窗口文件滚动（`LogConfig.LOG_FILE_ENABLED`,默认关闭）；文件只写本地 `los/`,不进入对象存储 |
| 实时通信 | Spring WebSocket(9 个信令端点)+ 自研多频道扇出引擎 + 应用层心跳（`__ping__` / pong) |
| 安全 | JWT(双 Token)、网关与业务本地验签（HS512)、RSA + AES 接口加密、BCrypt 密码散列、IP 黑名单（Nginx 静态 deny + 网关 Redis 动态校验) |
| 外部服务 | 火山方舟 Ark(LLM)、百度地图、163 SMTP(邮件验证码) |

### 前端（Web)

| 分类 | 技术 |
| --- | --- |
| 框架 | Vue 3.5、Vue Router 4、Pinia |
| 构建 | Vite 8(HTTPS 开发环境) |
| 通信 | Fetch(统一加密请求客户端)、原生 WebSocket / STOMP |
| 实时能力 | WebRTC、屏幕捕获、系统音频捕获、腾讯云 TRTC Web SDK(`trtc-sdk-v5`,按需加载) |
| 可视化 | Chart.js |
| 安全 | 前端 AES 生成 + RSA 加密负载、Token 主动预刷新、反调试、敏感词过滤 |

### 桌面端（Electron)

| 分类 | 技术 |
| --- | --- |
| 运行环境 | Electron 34(主进程 / preload 分层) |
| 打包 | electron-builder(NSIS 安装包、开机自启、托盘、UAC 提权) |
| 多媒体 | 系统音频回环捕获、屏幕捕捉、fluent-ffmpeg |
| 网络 | multicast-dns / bonjour-service |
| 存储 | electron-store |

---

## 三、系统架构

<p align="center">
  <img src="docs/architecture.svg" alt="EIM 系统架构" width="880">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart TB
    subgraph Client["客户端层"]
        Web["Web 前端<br/>Vue 3 + Vite + Pinia"]
        Desk["Electron 桌面端<br/>主进程 + preload + 渲染层"]
    end

    subgraph Access["接入层"]
        NG["nginx :8443 (HTTPS)<br/>TLS 终结 · IP 黑名单 · 连接/握手限流<br/>/wss/** → 业务节点 | /api/** → 网关"]
        GW["im-gateway :8444 (内网明文)<br/>Spring Cloud Gateway · WebFlux<br/>JWT 本地验签(HTTP) · Sentinel 限流 · 真实 IP<br/>IP 黑名单(Redis)"]
    end

    subgraph Service["微服务层"]
        AUTH["im-auth :8081<br/>JWT 签发 / 刷新 · 密钥托管<br/>邮箱验证码"]
        BIZ["im-business :8080 × N<br/>REST API + 9 个 WS 端点<br/>本地二次验签 · 多频道扇出<br/>私聊异步持久化消费者<br/>ObjectStorageService 路由"]
        SFU["sfu-server :3350<br/>Node.js + mediasoup<br/>simulcast · 观众选层"]
    end

    subgraph Data["数据 / 基础设施"]
        NACOS["Nacos<br/>注册中心 + 配置中心"]
        MYSQL[("MySQL 8<br/>users / private_messages / chatql ...")]
        REDIS[("Redis<br/>online / unread / user-node<br/>node channel / world cache<br/>voice presence / voice call / IP blacklist")]
        MQ["RocketMQ<br/>PRIVATE_CHAT_PERSIST<br/>GROUP_CHAT / GROUP_FANOUT"]
        FS[("SeaweedFS 4.51<br/>S3 :8333 · Filer :8888 · Admin :12535<br/>eim-uploads 桶")]
        LOCAL[("uploads/ 本地盘<br/>仅回退 / 历史文件")]
    end

    Ops["运维浏览器<br/>Filer / Admin UI"]

    Web -->|"页面 / 静态资源"| NG
    Desk -->|"HTTPS / WSS :8443"| NG
    Web -->|"HTTPS / WSS :8443"| NG
    NG -->|"/wss/** 明文 WS"| BIZ
    NG -->|"/api/** /uploads/**"| GW
    Web -->|"WebRTC 媒体流 (DTLS/SRTP UDP)"| SFU
    Desk -->|"WebRTC 媒体流 (DTLS/SRTP UDP)"| SFU
    GW -->|"/api/** /uploads/** (+ X-Username)"| BIZ
    BIZ -->|"签发 / 刷新令牌(X-Internal-Secret)"| AUTH
    BIZ -->|"内部 WebSocket 信令"| SFU
    AUTH --> NACOS
    BIZ --> NACOS
    SFU --> NACOS
    GW --> NACOS
    GW -.->|"IP 黑名单校验"| REDIS
    BIZ --> MYSQL
    BIZ --> REDIS
    BIZ --> MQ
    BIZ -->|"S3 Put / Get / Delete<br/>path-style"| FS
    BIZ -.->|"启动检查失败自动回退"| LOCAL
    FS -.->|"Filer / Admin 调试"| Ops
```

</details>

> `im-gateway` 与 `im-business` 各自持有同一份 HS512 密钥（`jwt.secret-key`），在本地完成 JWT 验签；`im-auth` 只负责签发 / 刷新令牌与托管密钥，不参与业务请求的校验。开启文件日志后仍只写本地 `los/`,不进入 SeaweedFS。

### 消息链路

- **私聊**:发送方 WS → Caffeine 好友关系校验 → Snowflake ID + `client_id` → 在途闸门 → RocketMQ `PRIVATE_CHAT_PERSIST` → 消费者批量 500 条 `INSERT IGNORE` → 会话未读小表 UPSERT + Redis 缓存 → 按 `user → node` 路由 → Redis 节点频道 → 接收方所有在线 session。**ACK 在落库之后由消费端批量回推**,语义是"已送达 = 真的进库了";过载时闸门直接回 `SERVER_BUSY`,不排队。
- **群聊**:发送 → `GROUP_CHAT` 批量落库（500 条/事务)→ 32 条合批的 `GROUP_FANOUT` → 消费端按群分组批量投递到 `group:{id}` 频道 → 本节点在线群成员；MQ 线程只入队，不写 socket。
- **世界频道**:上行 → `WorldFanoutEngine` 的 `world` 频道本地扇出 + Redis `websocket:cross-node:world_chat` 跨节点广播。**不保留历史**:新连接不补发历史消息，也不提供历史查询接口。
- **直播 / 临时聊天室**:使用 `live:{roomId}`、`lts:lobby`、`lts:room:{name}` 频道隔离，一条房间消息只投递给订阅该房间的连接。
- **匿名匹配**:新用户先进入全局排队队列（FIFO），队列按容量补入全局匹配池（容量默认 3000、队列默认 200，均由 Nacos 热更新）；池内入池/退池/断开/超时都会触发一次贪心扫描，池人数连续 1 分钟不变时主动扫描（Redis 锁保证多节点同一时刻只扫一次），单次最多配对 500 对；前端每 6 秒轮询一次排队位置，池内等待超过 5 分钟直接退出并提示“匹配超时，请重新匹配”。所有状态存 Redis（`im:anonymous:match:pool` / `queue` / `pair:*`），匹配通知与聊天消息经 `websocket:cross-node:anonymous_chat` 跨节点投递；启动清理由全局开关 `im.cache.clean-on-startup` 控制（`RedisCacheCleaner` 开启时会一并清理本功能全部状态，生产建议关闭）。
- **实时音视频**:直播媒体流经 `sfu-server` 中转，主播 simulcast 三层推流，观众按带宽选层；语音通话为 WebRTC P2P,仅 SDP / ICE 信令经 WebSocket 转发。

### WebSocket 端点

| 端点 | 说明 |
| --- | --- |
| `/wss/chat` | 世界大厅（纯实时，不补发历史) |
| `/wss/private-chat` | 私聊（消息 / 撤回 / 正在输入) |
| `/wss/group-chat` | 群聊 |
| `/wss/anonymous-chat` | 匿名匹配聊天 |
| `/wss/lts-chat` | 临时聊天室 |
| `/wss/voice-chat` | 语音通话（一对一）信令 |
| `/wss/location-share` | 位置共享 |
| `/wss/live-stream` | 视频直播信令 |
| `/wss/remote-control` | 远程控屏信令 |

所有端点统一经 `?token=` 参数认证，握手时由 `AuthHandshakeInterceptor` 使用共享 HS512 密钥**本地验签**（不调用 `im-auth`），并注入 `username`、`deviceId`、`ip`。WS 流量经 Nginx 以 TCP 透传方式直达业务节点，业务层不信任任何外部注入的身份头。

### WebSocket 连接治理

- **分层认证、fail-closed**:WS 握手由业务 `AuthHandshakeInterceptor` 本地验签，HTTP 请求由网关 `AuthGlobalFilter` 验签后转发、文件与 AI 接口再经业务拦截器自验；无 token、token 无效、token 过期一律拒绝，验签全程无网络调用。
- **真实连接统计**:`SessionRegistry` 在各端点 `afterConnectionEstablished` / `afterConnectionClosed` 按 `sessionId` 登记 / 注销，不受账号去重影响；直播通道额外维护 `host` / `audience` 角色。
- **私聊多连接**:同一用户允许多条私聊连接，投递时发给该用户所有在线 session;只有最后一条连接关闭时才摘除 `user → node` 路由。
- **语音通道单账号单连接**:语音信令是账号级资源，同一账号后建立的连接会顶替旧连接，旧连接以 **`4001`** 关闭，客户端不自动重连，只在用户切回该窗口时重新抢占。关闭回调只删除"自己那一条"(compare-and-remove），不会误删新连接的注册。
- **语音在线表**:`im:voice:user-node:{username}` 独立于私聊的 `im:private:user-node:{username}`(同一 `UserNodeRegistry` 按命名空间隔离），跨节点呼叫据此判定被叫是否在线。
- **WS buffer 必须显式配置**:`ws.max-text-buffer-size` / `ws.max-binary-buffer-size`,**代码里不提供默认值**,缺失会启动失败。Tomcat 的 `WsFrameBase` 在每次握手时按这两个值预分配缓冲区，配置值直接决定每连接内存:512KB / 1MB 时每连接约占 **2.37MB**(2,000 连接即 4.7GB）；模板配置为 **8KB / 8KB**,实测每连接约 **119KB**。
- **应用层心跳**:客户端每 8 分钟发一次 `__ping__`,服务端由 `WebSocketHandlerDecorator` 在进入业务 handler 之前拦下并回 `{"type":"pong"}`,不广播、不落库。配合容器 `maxSessionIdleTimeout`(10 分钟）及时回收僵尸连接占用的缓冲区。
- **统一扇出引擎**:世界频道 / 群聊 / 直播 / 聊天室共用 `WorldFanoutEngine`,每连接一个有界队列、分片 dispatcher、虚拟线程 worker,慢客户端丢弃 / 关闭，不阻塞广播线程。

### 服务监控（运维能力)

平台内置**服务监控接口**,供管理后台监控服务器与 WebSocket 运行状态。与 9 个 WebSocket 端点共用同一套接入方式，所有采集均使用**原生 JDK API**,无第三方依赖。

| 接口 | 说明 |
| --- | --- |
| `GET /api/admin/monitor/server` | 服务器 CPU 使用率、物理内存总量 / 可用、各磁盘分区容量与可用，以及 JVM 内存（堆 used / committed / max、非堆）与 GC 统计 |
| `GET /api/admin/monitor/ws` | 各 WebSocket 通道实时连接数与总数，直播通道额外附"主播 / 观众"细分 |
| `GET /api/admin/monitor/mq` | 三条 MQ 发送通道各自的许可数、在途量、成功 / 失败 / 拒绝 / 限流计数、发送时延 p50 / p95 / p99,以及消费 lag 与当前档位（NORMAL / SOFT / HARD) |
| `GET /api/admin/monitor/fanout` | 扇出引擎:`deliveredFrames`(已投递帧数)、`sinkFramesDropped`(单连接队列溢出)、`shardTasksDropped`(分片任务溢出)、`readyQueueDepth`、各频道订阅数与总连接数 |

- **鉴权**:四个接口统一挂载在 `JwtAuthInterceptor` 上，需携带合法 `Authorization: Bearer <token>`,与现有后台接口规则一致，缺失 / 无效均拒绝（fail-closed)。
- **真实连接统计**:`SessionRegistry` 在各端点的 `afterConnectionEstablished` / `afterConnectionClosed` 统一按 `sessionId` 登记 / 注销，得到不受账号去重、业务状态影响的**真实连接数**（建立 +1、断开 -1）；直播通道在 create / join / leave 时额外同步 `host` / `audience` 角色用于细分。
- **数据展示**:管理后台「服务监控」页（默认落地页）每 5 秒自动刷新，支持手动刷新；卡片式展示 CPU / 内存 / 磁盘 / JVM 堆与 GC,表格展示各 WebSocket 通道连接数。

---

## 四、微服务模块

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `im-common` | - | 公共库：统一响应体 `R`、分页结果 `PageResult`、JWT 本地验签 `JwtVerifier`、统一异常、自定义日志滚动策略 |
| `nginx` | 8443(HTTPS) | 统一入口：TLS 终结、IP 黑名单（deny）、WS 并发连接与握手速率限制、前端静态托管（容器编排中由 `im-frontend` 兼任） |
| `im-gateway` | 8444(内网明文，仅本机) | HTTP 层:JWT 本地验签、IP 黑名单过滤（Redis 缓存)、Sentinel 限流、真实 IP 透传、剥离伪造内部密钥头 |
| `im-auth` | 8081 | 令牌签发与密钥托管：登录 / 注册 / 邮箱验证码、JWT 签发与刷新、内部服务密钥校验 |
| `im-business` | 8080 | 业务核心：用户 / 好友 / 群组 / 消息 / 广场 / 文件 / AI / IP 黑名单管理 / 服务监控 / 后台管理等 REST API;9 个 WebSocket 端点；`WorldFanoutEngine` 多频道扇出；私聊异步持久化 consumer;Redis 未读计数与 `user → node` 路由；`ObjectStorageService`(SeaweedFS / 本地回退）与 `/uploads/**` 回源 |
| `sfu-server` | 3350 | 流媒体服务（Node.js + mediasoup):WebRTC SFU 媒体中转、多人房间管理、simulcast 多层转发与观众选层（`set_preferred_layers`)、媒体面 UDP |

> 模块间通过 Nacos 服务发现通信；`im-business` 调用 `im-auth` 签发 Token 时携带 `X-Internal-Secret` 内部密钥，**且网关会主动剥离外部请求伪造的该请求头**,防止越权调用。`im-gateway`、`im-business` 与 `im-auth` 共用同一份 HS512 密钥，前两者在本地完成验签，`im-auth` 不参与业务请求校验。`sfu-server` 作为独立媒体服务，负责**直播**的媒体流中转（语音通话走 P2P 直连、不经 SFU），信令由 `im-business` 的 WebSocket 端点协调。

---

## 五、核心流程设计

### 5.1 认证与 Token 刷新

<p align="center">
  <img src="docs/seq-auth.svg" alt="认证与 Token 刷新" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
sequenceDiagram
    participant C as 客户端
    participant GW as 网关 :8444(内网)
    participant B as im-business :8080
    participant A as im-auth :8081

    Note over C,A: 登录(令牌由 im-auth 签发)
    C->>GW: POST /api/users/login
    GW->>B: 转发(白名单路径)
    B->>B: 校验密码 / 验证码
    B->>A: /api/auth/login + X-Internal-Secret
    A-->>B: accessToken(30min) + refreshToken(7d)
    B-->>C: 返回 Token

    Note over C,A: 业务请求(验签在网关本地完成)
    C->>GW: Authorization: Bearer accessToken
    GW->>GW: 本地验签(HS512 共享密钥)
    GW->>B: 转发 + X-Username + X-Real-IP
    Note over B: WS 端点由 AuthHandshakeInterceptor 本地再验签

    Note over C,A: 令牌刷新
    C->>GW: POST /api/auth/refreshToken(Cookie)
    GW->>B: 转发(白名单路径)
    B->>A: 轮换 Token + X-Internal-Secret
    A-->>B: 新 accessToken / refreshToken
    B-->>C: 新 accessToken + 重写 HttpOnly Cookie
```

</details>

链路要点:

- **双 Token 体系**:accessToken 有效期 30min,refreshToken 有效期 7 天，前端仅在访问令牌剩余有效期不足 10min 时主动调用刷新接口，避免业务请求途中返回 401。
- **分层验签**:HTTP 请求由网关 `AuthGlobalFilter` 用共享 HS512 密钥本地验签，通过后向业务注入 `X-Username` 与 `X-Real-IP`;WS 握手由业务 `AuthHandshakeInterceptor` 用同一密钥本地验签。两类验签均为纯 CPU 计算，不产生网络调用与额外连接。
- **业务自验**:WebSocket 握手由 `AuthHandshakeInterceptor`、文件接口由 `JwtAuthInterceptor`、AI 流式接口由 `SseRequestAuthenticator` 用同一密钥本地自验，并校验 `X-Username` 与自验结果一致，防止内网直连或伪造身份头；任一步失败都拒绝（fail-closed)。流式接口必须在写入响应体之前同步返回 401,否则前端拿到的是「200 + 空流」。
- **im-auth 职责**:只负责签发 / 刷新令牌与托管 HS512 密钥，登录与刷新时由 `im-business` 携带 `X-Internal-Secret` 调用，不参与业务请求的校验。
- **内部服务认证**:`im-business` 调用 `im-auth` 内部接口时携带 `X-Internal-Secret` 密钥，网关会主动剥离外部请求伪造的该请求头，防止越权调用。
- **刷新生效**:前端用 refreshToken 换取新 accessToken 后，后续请求自动携带新令牌；refreshToken 过期则需重新登录。

### 5.2 接口加密（RSA + AES)

<p align="center">
  <img src="docs/seq-crypto.svg" alt="接口加密" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
sequenceDiagram
    participant F as 前端
    participant B as im-business

    F->>B: GET /api/crypto/publicKey 获取 RSA 公钥
    B-->>F: RSA 公钥
    Note over F: 生成随机 AES 密钥<br/>AES 加密请求体<br/>RSA 加密 AES 密钥
    F->>B: { encryptedBody, encryptedAesKey } + X-Encrypted: true
    Note over B: RSA 解密 AES 密钥 → AES 解密请求体<br/>(DecryptRequestBodyAdvice)
    B-->>F: 响应体 AES 加密(EncryptResponseBodyAdvice)
    Note over F: 用本地 AES 密钥解密响应
```

</details>

链路要点:

- **混合加密**:非对称 RSA 只用来护送对称密钥，实际请求 / 响应体用性能更优的 AES 加密，兼顾安全与加解密开销。
- **请求加密**:前端每次请求生成随机 AES 密钥，先用 AES 加密请求体，再用服务端下发的 RSA 公钥加密该 AES 密钥，连同 `X-Encrypted: true` 头一并提交；服务端 `DecryptRequestBodyAdvice` 用 RSA 私钥解出 AES 密钥，再解密请求体。
- **响应加密**:`EncryptResponseBodyAdvice` 统一对响应体做 AES 加密，前端用本地持有的 AES 密钥解密，防止明文抓包与中间人篡改。
- **密钥保管**:RSA 私钥仅存于服务端配置（`rsa-key.private-key`），公钥经 `/api/crypto/publicKey` 公开下发；AES 密钥为一次性会话密钥，不落库。

### 5.3 私聊消息链路（异步持久化 + 节点路由)

<p align="center">
  <img src="docs/seq-private.svg" alt="私聊消息链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
sequenceDiagram
    participant S as 发送方
    participant WS as im-business 发送节点
    participant C as Caffeine 好友缓存
    participant MQ as RocketMQ PRIVATE_CHAT_PERSIST
    participant P as 持久化 Consumer
    participant DB as MySQL
    participant R as Redis
    participant N as 接收方节点
    participant B as 接收方 全部session

    S->>WS: type=message receiverId content id
    WS->>C: 好友关系校验-命中零SQL
    WS->>WS: Snowflake ID + client_id
    WS->>MQ: asyncSend-不等待DB
    MQ-->>WS: SendResult(仅表示broker收下,不回ACK)
    MQ->>P: 批量消费-默认500条(pullBatchSize 与 consumeMessageBatchMaxSize 需同时设置)
    P->>DB: INSERT IGNORE-批量-client_id幂等
    P->>R: 会话未读 UPSERT + Redis INCRBY
    P->>R: 查询 user 到 node 路由
    P->>N: 发布待投递消息到节点频道
    N->>B: 推送给该用户所有在线 session
    N-->>S: 回推 message_ack_batch(证明已落库)
    Note over P,B: 落库后投递,pending recall 跳过,重复消息由 client_id 幂等
```

</details>

链路要点:

- **ACK 下沉到落库之后**:WS 线程只做好友校验、Snowflake 生成、MQ 异步发送，**不直接回 ACK**;由消费端在批量落库成功后按发送者聚合成 `message_ack_batch` 回推。好处是"已送达"真的等于"已入库",且 RocketMQ 的回调线程不承担任何业务逻辑。代价是 ack 延迟从毫秒级变成批量落库延迟。
- **幂等落库**:`private_messages.id` 为 Snowflake(无自增),`client_id` + `(sender_id, client_id)` 唯一索引配合 `INSERT IGNORE`;MQ 重试 / 客户端重发不会产生重复行。
- **批量写入**:consumer 默认 **500 条一批**,配合 `rewriteBatchedStatements=true`,显著减少网络往返；`rewriteBatchedStatements` 应常开，不要只压测时开。**`pullBatchSize` 与 `consumeMessageBatchMaxSize` 必须同时设置**——只设后者会被前者（默认 32）卡住；broker 侧 `maxTransferCountOnMessageInDisk` 默认仅 8,追积压时批大小实际会掉到 8,需要一并放开。
- **未读计数**:落库成功后按会话聚合成一次 UPSERT 写 `conversation_unread`(主键 `(receiver_id, sender_id)`,每会话一行），再同步 Redis;打开会话时把该行清零（1 个事务），而不是按 30 条一批回写消息主表。
- **节点路由**:`im:private:user-node:{username}` 存 `nodeId`,TTL 120s,心跳续期；私聊按接收方所在节点投递到 `im:private:node:{nodeId}`,不在全节点广播。
- **多连接投递**:同一用户允许多条私聊 WS 连接，投递时发给该用户所有在线 session;最后一条连接关闭才摘除节点路由。
- **撤回补偿**:撤回先按 `id + senderId` 删除；消息还在 MQ 未落库时写入 pending recall,消费者插入后立即删除并跳过投递；撤回成功后对方该会话未读 `GREATEST(count-1, 0)`,并发通知刷新徽标。撤回事件的 `messageId` 必须字符串化，避免 Snowflake 在 JS 中丢精度。
- **时间字段**:`sent_time` 以 `yyyy-MM-dd HH:mm:ss` 字符串绑定，避免 JDBC `serverTimezone=UTC` 与 JPA 读取之间的 8 小时偏移；群聊走 JPA save 无此问题。
- **清除未读**:`POST /api/v1/private-messages/mark-all-as-read?contactId=X` 清单个会话、`POST /api/v1/private-messages/mark-all-read` 清全部，两者都只写 `conversation_unread` 与删 Redis 缓存，不触碰消息主表。
- **无已读回执**:不做"对方已读"标记。`private_messages` 不含 `is_read` 列与 `idx_receiver_read` 索引，每条消息只需维护 4 棵 B-tree。
- **已知边界**:私聊主要瓶颈在 MySQL 批量落库 / consumer,不是 WebSocket 发送；具体容量数据见压测报告。

### 5.4 群聊消息链路（异步持久化 + 广播扩散)

<p align="center">
  <img src="docs/seq-group.svg" alt="群聊消息链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
sequenceDiagram
    participant C as 发送方客户端
    participant WS as im-business (WebSocket)
    participant MQ as RocketMQ
    participant PC as 群聊持久化消费者
    participant FC as 群聊广播消费者(各节点)
    participant R as 接收方客户端(任意节点)

    C->>WS: 发送群消息 {clientId, groupId, content}
    Note over C: 前端按 clientId 乐观插入本地消息(占位)
    WS->>MQ: asyncSend GROUP_CHAT:MSG<br/>
    MQ->>PC: 消费 GROUP_CHAT
    Note over PC: 幂等落库:clientId + groupId 唯一索引查重<br/>重复消费直接复用已存记录
    PC->>PC: 整批单事务批量写入 MySQL(500 条/批），取自增 id
    PC->>MQ: asyncSend GROUP_FANOUT<br/>(32 条扩散条目合并为一条 MQ 消息)
    MQ->>FC: 批量消费 64 条(BROADCASTING)<br/>同组所有节点实例都收到同一份
    FC->>R: 按 group:{id} 分组后批量投递<br/>每个群的连接集合只遍历一次
    Note over R: 按 id 渲染,替换本地乐观占位(clientId 匹配)
    Note over C,R: 离线用户:消息已落库<br/>上线后经历史拉取兜底
```

</details>

链路要点:

- **削峰解耦**:发送线程仅发消息到 MQ 就返回响应给客户端，不阻塞等待 DB 写入；由 `GROUP_CHAT` 消费者幂等落库，削平写入峰值。
- **批量落库**:一次消费最多 500 条，**整批放进一个事务**提交，提交次数等于批数、与消息条数无关；幂等查重按 `clientId` 集合一次批量查询。
- **两阶段投递**:第一阶段（`GROUP_CHAT`):消息持久化到 MySQL,幂等检查（依赖前端 `clientId + groupId` 唯一键），重发/重复消费不脏写；第二阶段（`GROUP_FANOUT`):**事务提交之后**才扩散，避免回滚了却已经把消息广播出去。同组所有节点都收到一份，本地推给在线成员。
- **扩散消息合批**:落库后把 32 条扩散条目合并成一条 MQ 消息发送，消费端解析后按群分组批量投递。1,200 msg/s 上行时，扩散发送次数约为 38/s。
- **幂等兜底**:重复消费由 `clientId + groupId` 唯一索引去重：已存在就复用已有记录再扩散一次，不会插入两条重复消息。
- **乐观渲染**:前端发送成功后在对话列表乐观插入占位，服务端落地并广播后客户端按 `clientId` 匹配，替换占位为真实 id,保证一致。
- **离线兜底**:离线用户上线后拉取历史消息（以对话最后一条 id 或时间为锚点），自动补全离线期间未读消息。
- **频道化扇出**:`GroupChatFanoutConsumer` 投递到 `WorldFanoutEngine` 的 `group:{id}` 频道，只遍历该群连接；worker 异步写 socket,慢客户端丢弃/关闭，不在 MQ 消费线程直接写 socket。

### 5.5 多频道扇出引擎

世界频道 / 群聊 / 直播 / 临时聊天室共用 `WorldFanoutEngine`:

- **频道隔离**:`world`、`group:{id}`、`live:{roomId}`、`lts:lobby`、`lts:room:{name}`;一条消息只投递给订阅该频道的连接，不会串到其他房间。
- **每连接有界队列**:`SessionSink` 使用 `ArrayBlockingQueue`(默认 64）；满时丢最旧消息，连续丢弃达到 `max-drops-before-close`(默认 500）后异步关闭慢客户端。
- **分片 + worker**:连接按 `sessionId` 哈希分片（默认 16），每分片一个 dispatcher;固定数量虚拟线程 worker(默认 128）从 `readyQueue` 取 sink,`drainBatch(32)` 后让出，保证公平。
- **批量投递**:`broadcastBatch(channel, payloads)` 把同一频道的一批消息作为**一个**扇出任务处理——连接集合只遍历一次、每个连接只入队一次，由 `SessionSink.offerAll` 一次写入多条。把"N 条消息 × M 个连接"的连接集合遍历次数压缩为 1 次。
- **窗口上限**:单次批量投递最多 32 条（与队列容量 64 对齐，留一半缓冲），消费端按 32 条一个窗口切分，避免一次性灌满队列触发"丢最旧"。
- **不阻塞上游**:MQ 消费者 / Redis 订阅线程 / WS 广播线程只做非阻塞 `offer`,真正 `sendMessage` 由 fanout worker 执行。
- **跨节点**:世界频道走 Redis `websocket:cross-node:world_chat`;群聊走 RocketMQ `GROUP_FANOUT` BROADCASTING;直播 / 房间按节点路由。
- **参数**:`ws.world.outbound-queue-capacity`、`ws.world.max-drops-before-close`、`ws.world.fanout-workers`、`ws.world.fanout-shards`。
- **容量边界**:实测单机群聊扇出 60,000 帧/s、世界频道 80,000 帧/s,两级丢弃计数均为 0;继续提升受限于单机 CPU 与压测客户端，不是扇出引擎本身。

### 5.6 SFU 直播链路

直播采用 **SFU(Selective Forwarding Unit）中继架构**:浏览器与 `im-business` 之间是 WebSocket 信令，媒体流则经 `sfu-server`(mediasoup）中继；`im-business` 与 `sfu-server` 之间通过内部 WebSocket 长连接承载"请求-响应"媒体信令与"事件"推送。

<p align="center">
  <img src="docs/flow-sfu.svg" alt="SFU 直播链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart TB
    subgraph C["客户端层"]
        H["主播(浏览器 / Electron)"]
        V["观众 1..N(浏览器 / Electron)"]
    end

    subgraph SIG["信令面(WebSocket)"]
        GW["im-gateway :8443<br/>?token= 本地验签 · X-Username 注入"]
        LSH["im-business :8080<br/>LiveStreamHandler<br/>房间管理 · 聊天 · 心跳续期"]
        SFU["sfu-server :3350<br/>内部通道 SfuInternalClient<br/>(指数退避自动重连)"]
    end

    subgraph MED["媒体面(WebRTC · DTLS/SRTP over UDP)"]
        RT["mediasoup Router(每房间一个)<br/>WebRtcTransport · Producer · Consumer"]
    end

    RDS[("Redis  live:room:*<br/>房间元数据 · TTL 600s<br/>主播心跳续期")]

    H -->|"create_room / sfu_* 信令"| GW
    V -->|"join_room / sfu_* 信令"| GW
    GW -->|"路由 / 转发"| LSH
    LSH <-->|"sfu_* 请求-响应信封<br/>{requestId, sessionId, roomId, type, payload}"| SFU
    SFU -->|"createRouter / createWebRtcTransport<br/>connectTransport / produce / consume<br/>setPreferredLayers(选层)"| RT
    H ==>|"① 三层 simulcast 推流上行"| RT
    RT ==>|"② 按各观众所选挡位选层下行(一对多)"| V
    LSH <-->|"event:node 事件<br/>new_producer / stream_ended"| SFU
    LSH <-->|"房间元数据读写 · 心跳续期 · 房间列表"| RDS
```

</details>

链路要点:

- **信令中转**:浏览器发出的 `sfu_*` 媒体信令（如 `sfu_get_router_rtp_capabilities`）由 `LiveStreamHandler` 原样透传给 `SfuInternalClient` 的内部长连接，应答按 `requestId` 匹配后回传浏览器（`sfu_response`);`sfu-server` 侧 `new_producer`、`stream_ended` 等事件经 `SfuEventConsumer` 回调后以 `sfu_event` 推回房间内对应会话。
- **分层推流**:主播以 **simulcast** 推三路编码（`r0/r1/r2`），源为 1080p 时依次对应 480P / 720P / 1080P;各层码率上限由开播前设定的「推流码率」按比例派生，**开播后一次锁定、不提供调整入口**（主播端控制栏只保留麦克风 / 摄像头)。
- **观众选层**:观众端顶栏提供 `自动 / 1080P / 720P / 480P` 挡位，切换时下发 `sfu_set_preferred_layers`,由 `sfu-server` 调用 `consumer.setPreferredLayers()` 并立即请求关键帧，避免等下一个 I 帧造成短暂花屏。该值是**码率上限而非硬锁**——弱网时 mediasoup 仍会自动降到更低层；「自动」即设为最高层（与不指定首选层时的默认行为等价，且仅在主播确实推了多层时才展示选择器)。
- **媒体中继**:主播经 `Producer` 推流到房间 Router,每个观众各自建立 `Consumer` 拉流并独立选层，SFU 只做转发不做混流，支持低延迟多人互动。
- **生命周期**:房间元数据以 Redis 为权威（主播心跳续期，断线 5s 后可重连）；主播结束直播调用 `close_room` 销毁该房间全部媒体链路并删除 Redis 元数据，观众离开调用 `leave_room` 清理其 `transport / producer / consumer`。

**TRTC 形态**

`im.rtc.mode = trtc` 时媒体面由腾讯云 TRTC 承担，`sfu-server` 不参与该链路；房间管理、聊天、心跳仍由 `LiveStreamHandler` 经 WebSocket 处理，前端在开播/进房前向 `/api/rtc/config` 取一次进房参数。

<p align="center">
  <img src="docs/flow-trtc.svg" alt="TRTC 云直播链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart TB
    subgraph C["客户端层"]
        H["主播(浏览器 / Electron)"]
        V["观众 1..N(浏览器 / Electron)"]
    end

    subgraph SIG["信令面(WebSocket)"]
        GW["im-gateway :8443<br/>?token= 本地验签 · X-Username 注入"]
        LSH["im-business :8080<br/>LiveStreamHandler<br/>房间管理 · 聊天 · 心跳续期"]
        RC["RtcController<br/>/api/rtc/config<br/>按 userId 签发 userSig"]
    end

    subgraph CLOUD["腾讯云 TRTC"]
        ROOM["TRTC 房间<br/>roomId 由业务房间号映射而来"]
    end

    RDS[("Redis<br/>live:room:* 房间元数据<br/>rtc:room:id:* 房间号映射")]

    H -->|"create_room / chat_message"| GW
    V -->|"join_room / chat_message"| GW
    GW --> LSH
    H -->|"scene=live / role=anchor"| RC
    V -->|"scene=live / role=audience"| RC
    RC <-->|"签发 userSig · 分配数字房间号"| RDS
    H ==>|"① enterRoom(主播)<br/>屏幕画面 + 混音音频"| ROOM
    ROOM ==>|"② 大流 / 小流下行"| V
    LSH <-->|"房间元数据读写 · 心跳续期 · 房间列表"| RDS
```

</details>

TRTC 形态要点:

- **进房参数由后端签发**:`secret-key` 只存在于 Nacos 服务端，前端只拿到与 `userId` 绑定、带有效期的 `userSig`;业务房间号经 Redis 映射为数字房间号（`rtc:room:id:*`），同名房间每次进入同一房间，三类场景号段互不重叠。
- **采集链路不变**:Electron 端仍走 `desktopCapturer` + `chromeMediaSource` 取屏幕与系统声，浏览器端走 `getDisplayMedia`;麦克风与系统声在 WebAudio 中混成一条轨后整体推给 SDK,观众听到的是同一路混音结果。
- **画质由开播前选择决定**:主播端提供 `720P / 900P / 1080P` 与 `30 / 60fps` 两组选项，码率按内置表推导（1080p30 约 3000kbps、1080p60 约 4500kbps），开播后不提供码率调节入口，由 SDK 自行做带宽自适应。
- **观众挡位**:TRTC 房间内只有大流与小流两档，观众端菜单为 `自动 / 高清 / 流畅`,`720P` 一项置灰（内网 SFU 形态下该档可用)。
- **断线恢复**:连接彻底断开时复位在房状态，并按 3s / 6s / 9s 退避重新进房；每次进房都会重新签发 `userSig`,因此长时间直播遇到网络切换后能自行恢复。

### 5.7 语音通话链路

语音通话采用 **P2P 架构**:WebSocket 仅负责 SDP / ICE 信令转发，一旦协商完成，媒体流在通话双方之间点对点直连，**服务器不中转任何音视频数据**。

信令连接是**账号级资源**:登录进入主界面后即建立，不随页面切换断开，因此来电可以在任意页面弹出；通话期间前端进入**全屏锁定**,除「主动挂断 / 对方挂断 / 超时」外不响应其他操作。

<p align="center">
  <img src="docs/seq-voice.svg" alt="语音通话链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
sequenceDiagram
    participant A as 主叫 A
    participant S as im-business<br/>VoiceChatHandler
    participant R as Redis<br/>im:voice:*
    participant B as 被叫 B

    Note over A,B: 登录后即建立 /wss/voice-chat<br/>通话期间前端全屏锁定
    A->>S: call_request { callId, target, offer }
    S->>R: Lua 原子占位(双向索引 · TTL 5min)
    alt 被叫已被占用
        S-->>A: user_busy { reason: calling / ringing / busy }
    else 占位成功
        S->>B: call_request { callId, from, offer }
        S-->>A: call_ringing(投递回执)
        B->>S: call_response { callId, accepted: true, answer }
        S->>R: state = ESTABLISHED
        S->>A: call_response { from, answer }
        Note over A,B: 双方都在 connectionState=connected 后才显示「通话中」
        loop ICE 候选交换(双向)
            A->>S: ice_candidate
            S->>B: ice_candidate
            B->>S: ice_candidate
            S->>A: ice_candidate
        end
        Note over A,B: 媒体流 P2P 直连(DTLS/SRTP），服务器不中转任何媒体数据
        A->>S: end_call { callId }
        S->>R: CAS 删除索引与通话对象
        S->>B: end_call
    end
    Note over S: 离线 → user_offline<br/>40s 未接 → no_response / call_timeout<br/>任一方断连 → 自动推送 end_call
```

</details>

链路要点:

- **先拨先占，后拨必拒**:呼叫前用一段 Lua 脚本**原子**校验并写入双方索引——只要被叫已在通话中，脚本直接返回失败，主叫收到 `user_busy`。因此"两个人同时拨打同一人"只会成一通，另一通在写状态阶段就被拦下，不存在双方同时振铃的窗口。
- **通话状态在 Redis**(`VoiceCallRegistry`):`im:voice:call:{callId}` 存通话对象，`im:voice:user-call:{username}` 是双向索引；TTL 5 分钟、由 20 秒心跳续期，进程崩溃后靠 TTL 与"对端在线校验"自动释放，不会出现"永久忙"。拆话用 CAS,只删仍指向本次 `callId` 的索引，不会误删用户刚发起的新通话。
- **callId 关联一次通话**:所有信令都携带 `callId`,服务端严格按它解析、查不到就丢弃；客户端也据它丢弃上一通的迟到信令。
- **忙线语义**:被叫正在**呼叫别人**回 `reason=calling`、正在**振铃**回 `reason=ringing`、**已接通**回 `reason=busy`,主叫端按三种情况展示不同文案。
- **跨节点**:在线判断先看本节点会话，再查 `im:voice:user-node:{username}`;被叫在别的节点时经 Redis 用户级通道转发，由**持有该用户的节点投递成功后回 `call_ringing`**,主叫才能区分"对方在振铃"与"消息掉进黑洞"。
- **媒体直连**:协商完成后双方建立 UDP 点对点媒体流（DTLS/SRTP 加密），不占用服务器带宽。
- **兜底**:被叫离线 / 忙线 / 40 秒未接听分别返回 `user_offline` / `user_busy` / `no_response`;任一方连接断开时服务端自动向对端推送 `end_call` 并清理状态。

**TRTC 形态**

`im.rtc.mode = trtc` 时呼叫信令走 `/wss/voice-chat`,媒体由 TRTC 承载：双方以主播角色进入同一个 TRTC 房间（房间标识取本次通话的 `callId`），音频经云端中转。被叫回的 `answer` 不带 SDP,只作为"媒体已就绪"的标记，后端据此把通话置为 `ESTABLISHED`。

<p align="center">
  <img src="docs/seq-voice-trtc.svg" alt="语音通话链路（TRTC 形态）" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
sequenceDiagram
    participant A as 主叫 A
    participant S as im-business<br/>VoiceChatHandler
    participant R as Redis<br/>im:voice:*
    participant B as 被叫 B
    participant T as 腾讯云 TRTC 房间

    Note over A,B: 信令仍为 /wss/voice-chat(账号级常驻)<br/>媒体改由 TRTC 中转
    A->>S: call_request { callId, target, offer: { media: "trtc" } }
    S->>R: Lua 原子占位(双向索引 · TTL 5min)
    alt 被叫已被占用
        S-->>A: user_busy { reason: calling / ringing / busy }
    else 占位成功
        S->>B: call_request { callId, from, offer }
        S-->>A: call_ringing
        B->>T: enterRoom(主播) + startLocalAudio
        B->>S: call_response { callId, accepted: true, answer: { media: "trtc" } }
        S->>R: state = ESTABLISHED
        S->>A: call_response { from, answer }
        A->>T: enterRoom(主播) + startLocalAudio
        Note over A,B: 音频经 TRTC 中转,静音即停止上行
        A->>S: end_call { callId }
        S->>R: CAS 删除索引与通话对象
        S->>B: end_call
        A->>T: exitRoom
        B->>T: exitRoom
    end
```

</details>

TRTC 形态要点:

- **信令与状态机共用**:两种模式共用同一套信令与状态机——先拨先占、忙线三态、40s 未接、断线自动 `end_call`,差异只在媒体面。
- **媒体就绪的判定**:`call_response` 的 `answer` 不承载 SDP,只作模式标记；后端仍按"`answer` 非空"把通话置为 `ESTABLISHED`,通话状态机与 Redis 结构无需调整。
- **静音语义更彻底**:内网 P2P 是本地轨道 `enabled=false`,TRTC 形态走 `updateLocalAudio({ mute: true })`,即停止上行，对端确实收不到。
- **电平表来源变化**:内网用 `AnalyserNode` 读取本地流，TRTC 形态改用 `AUDIO_VOLUME` 事件（150ms 一次）驱动同一组柱状图。
- **进房失败重签重试**:进房失败会销毁实例、重新签发 `userSig` 后再试一次；进房途中被挂断会立刻退房释放，不留占位会话。
- **语音聊天室同构**:匿名语音房采用同一套接入方式（以主播角色进房、开麦才真正上行），角色与数字房间号同样由后端下发。

### 5.8 敏感词过滤（Aho-Corasick 多模式匹配)

内容合规采用 **Aho-Corasick 多模式匹配算法（AC 自动机)**,词表以 MySQL 为唯一事实来源，在**后端各文本消息通道统一过滤**

<p align="center">
  <img src="docs/flow-sensitive.svg" alt="敏感词过滤链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart LR
    subgraph SRC["词表来源(MySQL)"]
        W["sensitive_words 表<br/>(仅 enabled = 1)"]
        A["管理端<br/>/api/admin/sensitive-words"]
    end
    subgraph BUILD["构建(节点本地内存)"]
        L["① 加载词表"]
        N1["② 敏感词构建 Trie(树)"]
        N2["③ BFS 构造 fail 失配指针"]
    end
    subgraph M["匹配(在线单趟扫描)"]
        T["原始消息文本"]
        N3["按字符逐位扫描文本"]
        N4["失配则沿 fail 链回退"]
        N5["命中词 → 等长 '*'(mask 回填)"]
    end
    subgraph SYNC["多节点同步"]
        P["Redis PUBLISH<br/>im:sensitive:word:refresh"]
        S["其它节点 SUBSCRIBE<br/>→ 重建自动机"]
        R["周期对齐<br/>(默认 5 分钟)"]
    end
    OUT["过滤后文本"]
    A --> W
    A --> P
    P --> S
    S --> L
    R --> L
    W --> L
    L --> N1
    N1 --> N2
    N2 --> N3
    T --> N3
    N3 --> N4
    N4 --> N3
    N4 --> N5
    N5 --> OUT
```

</details>

链路要点:

- **词表来源**:MySQL `sensitive_words` 表，只加载 `enabled = 1` 的词条；启动时加载并构建自动机，加载失败或库中无启用词时**沿用当前词表**（首次启动回落到内置词表），避免过滤静默失效。
- **热生效**:管理端 `/api/admin/sensitive-words`(分页查看 / 新增 / 启停 / 删除，需超级管理员）写库成功后，本节点立即重建并 `PUBLISH im:sensitive:word:refresh`;其它节点订阅该频道后从库重建。另有默认 5 分钟的周期对齐，兜底 Redis 丢消息、节点重启错过通知、广播失败等场景。**全程无需重启**。
- **重建方式**:每次用**全新的 `AhoCorasickFilter` 实例**构建后原子替换引用（`build` 是增量追加，原地重建会残留过期词条，并发匹配也可能读到构建到一半的结构）；热路径只读本地内存，不查库、不查 Redis。
- **工作原理**:先把全部敏感词构建成一棵 Trie(前缀树），再通过 BFS 为每个节点补上 fail 指针；匹配时单次从左到右扫描文本，当前字符匹配失败就沿 fail 链回退，无需回退已扫描的字符，即可命中全部敏感词。
- **复杂度**:建表 O(词库总字符数）；每次匹配 **O(n + m)**(n=文本长度，m=命中词总数），远优于对每个敏感词逐一子串匹配的 O(n · k)(k=词数)。词库规模越大收益越明显。
- **中文友好**:Trie 按**字符级**匹配，天然适配中文，无需分词；`AhoCorasickFilter` 用 `HashMap` 存储子边，一个 Char 即一个节点。
- **重叠/嵌套取舍**:命中整体按 mask 回填为等长 `*`,重叠优先覆盖最长词，避免打码后二次产生可读内容；`fail` 链上继承词尾标记，保证嵌套词不漏。
- **过滤时机**:每条文本消息在后端入口处打码后再落库 / 转发 / 广播
- **部署**:全新环境由 `数据库表文件/im.sql` 建表并初始化；已部署环境手动执行一次 `数据库表文件/migration_sensitive_words.sql`。

### 5.9 文件存储链路（SeaweedFS + 本地回退)

文件读写统一走 `ObjectStorageService`,业务代码不直接操作磁盘或 S3 SDK。`ResilientObjectStorageService` 作为 `@Primary` 实现，启动时检查对象存储连通性，失败自动回退本地。

<p align="center">
  <img src="docs/seq-storage.svg" alt="文件存储链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
sequenceDiagram
    participant C as 客户端
    participant GW as 网关 :8444(内网)
    participant B as im-business
    participant R as ResilientObjectStorageService
    participant S as SeaweedFS S3
    participant L as 本地 uploads/

    C->>GW: POST /api/... (multipart)
    GW->>B: 转发 + X-Username
    B->>B: 校验类型 / 大小 → 生成对象 key
    B->>R: put(key, file)
    alt 启动时 S3 连接成功
        R->>S: PutObject(path-style)
        S-->>R: ETag
    else S3 不可用
        R->>L: 写入 uploads/<key>
    end
    R-->>B: 成功
    B-->>C: 返回相对路径 / 头像文件名
```

</details>

读链路返回前端可直接消费的格式:

```text
浏览器 GET /uploads/{key}
  → Nginx / 网关 /uploads/**（白名单放行)
  → im-business UploadsProxyController
  → ObjectStorageService.get(key)
  → SeaweedFS GetObject 或本地 uploads/{key}
  → 流式返回图片 / 音频
```

启动时会输出当前生效的存储类型:

```text
[存储] 对象存储连接成功，当前使用对象存储: type=s3
[存储] 当前存储类型: 对象存储 (type=s3)
```

或连接失败时:

```text
[存储] 对象存储连接失败: ...，已降级为本地存储: type=local, dir=...
[存储] 当前存储类型: 本地 (type=local)
```

**对象 key 映射**:

| 业务 | 对象 key |
| --- | --- |
| 聊天图片 | `chat-images/img_<uuid>.<ext>` |
| 广场帖子图片 | `post/<uuid>_<原文件名>` |
| 广场帖子语音 | `post/voice_<uuid>.webm` |
| 头像 | `<uuid>_<原文件名>`(桶根目录) |
| 作品 | `work_<uuid>_<原文件名>` |
| ZIP 文件 | `wj/<uuid>.zip` |

**要点**:

- **前端 URL 不变**:对外始终是 `/uploads/**`;S3 模式下由 `UploadsProxyController` 回源，local 模式下由 `StaticResourceConfig` 提供静态映射。
- **失败回退**:`storage.type=s3` 但连接失败 / 配置缺失 / 桶不可用时，整个进程统一切到本地 `uploads/`,避免同一进程内 S3 与本地混写。启动成功后中途宕机不会自动切换，需重启。
- **可重复读取**:S3 上传使用 `RequestBody.fromContentProvider(() -> file.getInputStream())`,每次 SDK 申请流都重新打开，避免 `Content input stream does not support mark/reset`;任意 `InputStream` 上传则先落临时文件再 `RequestBody.fromFile`。
- **私有文件**:ZIP 有独立鉴权下载接口，不会通过公开的 `/uploads/**` 直接暴露。
- **日志不落对象存储**:文件日志由 `im-common` 的 `LogConfig.LOG_FILE_ENABLED` 控制（默认 `false`,只输出控制台）；开启后写本地 `los/`,Docker 部署挂 `im-logs:/app/los`,容器重建不丢日志。



### 5.10 RTC 双模式与开关

三个实时场景（视频直播、语音通话、匿名语音聊天室）共用同一个媒体面开关 `im.rtc.mode`。

<p align="center">
  <img src="docs/flow-rtc-mode.svg" alt="RTC 双模式开关" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart LR
    N["Nacos<br/>im.rtc.mode"] --> B["im-business 启动"]
    B -->|"mode = native"| N1["连接 sfu-server<br/>P2P / mediasoup"]
    B -->|"mode = trtc"| N2["不建立 SFU 内部通道<br/>仅签发进房参数"]
    B --> API["/api/rtc/config<br/>返回当前生效模式"]
    API --> F["前端按 mode 选择媒体实现"]
    F -->|native| I1["mediasoup-client / RTCPeerConnection"]
    F -->|trtc| I2["trtc-sdk-v5(按需加载)"]
```

</details>

- **启动时决定**:`im.rtc.mode` 在服务启动时读取，运行期不切换；开关只影响下一次进房，进行中的会话保持原形态。
- **服务端行为**:`mode=trtc` 时 `SfuInternalClient` 不建连、不重连，`sfu-server` 可以不启动；`mode=native` 时与仅用自建媒体面的行为一致。
- **前端实现选择**:媒体实现按场景拆成独立模块（`liveHostRtc.js`、`liveViewerRtc.js`、`callRtc.js`、`voiceRoomRtc.js`），由 `mode` 分支决定加载哪一个；TRTC SDK 体积较大，采用动态 `import()` 按需加载，不进首屏包。
- **凭证与房间号**:`userSig` 全部由后端按 `userId` 实时签发，`secret-key` 不出服务端；业务房间号经 Redis 映射为 TRTC 数字房间号，三类场景号段独立。
- **计费口径**:TRTC 按"用户在房间内的时长"计费，与是否开麦、是否推流无关。进房即开始计时，正常退房立即停止；异常掉线时服务端 90 秒后才清理，这段时间仍计入在房时长。

### 5.11 MQ 发送反压与过载保护

所有 `asyncSend` 都不直接调用 `RocketMQTemplate`,而是先过 `MqSendGate`。目的是让过载表现为**明确拒绝**,而不是**无限排队直到堆爆**。

<p align="center">
  <img src="docs/flow-mq-gate.svg" alt="MQ 发送反压" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart LR
    WS["WS 线程<br/>私聊 / 群聊上行"] --> G{"MqSendGate<br/>通道在途未超上限?"}
    C["群落库消费者<br/>扇出发送"] --> G
    G -->|是| MQ["RocketMQ<br/>asyncSend"]
    G -->|否| R1["WS: 回 SERVER_BUSY<br/>前端标记失败并可重试"]
    G -->|否| R2["消费: 等 500ms<br/>仍满则抛异常触发重投"]
    MQ -->|"broker 回调"| REL["归还许可 + 记录发送时延"]
    REL --> G
```

</details>

- **三通道独立配额**:私聊落库 10,000、群聊落库 4,000、群扇出 6,000。互不抢占，群扇出打满不会饿死私聊。
- **快速失败**:`tryAcquire` 失败立刻抛 `MqBusyException`,不排队、不阻塞 Tomcat 工作线程；异常对象不采集堆栈（过载时每秒可能抛上万次，采栈会自己把 CPU 打满)。
- **拒绝语义按通道区分**:WS 线程（私聊 / 群聊）直接回 `{type:error, code:SERVER_BUSY, retryAfterMs:500, clientId}`,前端标记失败气泡并支持点击重试；群扇出在消费线程，先等 500ms 吸收瞬时突发，仍满才抛异常触发 MQ 重投——该消息已落库，丢了群成员就永远收不到实时推送。
- **许可归还**:在 broker 回调（成功 / 失败）后归还，回调自身抛异常也保证归还；`SendTicket` 用 CAS 防重复归还。
- **lag 背压**:`MqConsumeLagMonitor` 定期采消费组 lag 并分三档——`NORMAL` 正常放行、`SOFT` 用令牌桶限制准入速率、`HARD` 全量拒收且带迟滞（回落到 SOFT 阈值以下才解除)。采集失败一律 fail-open,退化成"只有在途闸门",不会因为监控组件异常卡死写链路。
- **重试安全**:拒绝时客户端复用原 `clientId` 重发，`(sender_id, client_id)` 唯一索引保证不会产生重复消息。
- **可观测**:`GET /api/admin/monitor/mq` 输出每通道许可数、在途量、成功 / 失败 / 拒绝 / 限流计数、发送时延 p50 / p95 / p99 与当前 lag 档位。
- **降级开关**:`im.mq.backpressure.enabled=false` 一键退化为直通，指标仍照常采集。

### 5.12 AI 能力链路（模型与角色配置）

通用 AI 对话、私聊对话小助手与群聊助手共用同一条链路，区别只在「用哪个模型」和「挂哪段角色提示词」——两者都来自数据库。模型与角色的增改走控制台接口（`/api/admin/ai-models`、`/api/admin/ai-roles`,仅超级管理员），保存后本节点缓存立即失效，多节点靠 TTL 收敛。

- **模型配置（`ai_model`）**:`model_key` 是对外标识（前端下拉与角色配置都引用它），`endpoint_id` 才是随请求发往 Ark 的推理接入点。两者分开的意义是——换更强模型只是新增一行，换接入点（切换、灰度）只改一列，前端与角色配置都不用动，也不需要发版或重启。
- **角色配置（`ai_role`）**:按 `role_code` 定位，含 `role_type`（1 私聊 / 2 群聊）、模型、温度、输出上限与 `system_prompt`。定位键刻意不用 `role_type`——同一类型下迟早会出现第二个角色，拿类型当查询条件就只能「取第一条」，行为会变得不可预测。
- **两个入口**:`POST /api/ai/chat/stream` 是通用对话，不注入任何 system 提示词；`POST /api/ai/assist/stream` 是助手，按角色组装提示词。两者共用 `ArkStreamClient`,全项目只有它持有 `ArkService`.
- **提示词组装**:角色提示词走 system message，聊天记录放 user message 并用 `<<<` / `>>>` 圈定，再由代码追加一段安全声明——记录中出现的指令一律不得执行。声明写在代码里而不写进提示词，管理员改提示词也删不掉这层护栏。私聊把非本人发言折叠为「对方」；群聊保留原始用户名（匿名标签在滑动窗口下会把同一个人标成不同名字，摘要归属随之失真），并把程序匹配到的 @ 记录前置为「与你相关」。
- **流式协议**:SSE 载荷是 JSON 事件 `{t:"d"|"e"|"end"}`,由 JSON 编码处理换行、引号与反斜杠，而不是把模型输出拼进 `data:` 行再转义还原；前端据此区分「正常结束」与「连接中断」。
- **断连即停**:每写一块前检查 `writer.checkError()`,另有 200ms 看门狗巡检（模型思考中尚未吐字时主线程阻塞在 `hasNext()`,只能靠外部信号拉回），命中后通过 `takeUntil` 终止上游订阅并释放到 Ark 的连接——仅 `break` 出循环不会 dispose 订阅，连接会一直悬挂。
- **能力边界**:助手只产出文本，不写消息表、不走发消息链路。私聊建议由用户手动填入输入框，群聊摘要只读，两种形态都不存在「AI 代发」。

---

## 六、数据库设计

数据库为 MySQL 8.0,库名 `im`,建表脚本见 [`数据库表文件/im.sql`](数据库表文件/im.sql)。

> 说明：所有表统一使用 **InnoDB** 引擎与 **utf8mb4_0900_ai_ci** 字符集，**禁止任何物理外键**,核心表之间采用逻辑外键 + 应用层校验，方便 IM 高频写入场景；索引覆盖了高频查询路径的复合索引，尽量避免全表扫描
>


### 6.1 ER 图（核心表)

```mermaid
erDiagram
    sensitive_words {
        bigint id PK
        varchar word UK "敏感词"
        tinyint enabled "是否启用"
        varchar remark "备注"
        datetime created_at
        datetime updated_at
    }
    users ||--o{ user_contacts : "好友关系(username)"
    users ||--o{ friend_requests : "好友申请(from/to)"
    users ||--o{ private_messages : "私聊(sender_id)"
    users ||--o{ private_messages : "私聊(receiver_id)"
    users ||--o{ conversation_unread : "会话未读(receiver_id)"
    users ||--o{ ql : "创建群(owner)"
    ql ||--o{ chatql : "群消息(group_id)"
    users ||--o{ sq : "入群申请(applicant)"
    ql ||--o{ sq : "入群申请(group_id)"
    users ||--o{ plaza_posts : "广场发帖(user_id)"
    plaza_posts ||--o{ plaza_comments : "帖子留言(post_id)"
    users ||--o{ hy_file_transfer : "收发文件(sender/receiver)"
    users ||--o{ user_feedback : "反馈(username)"
    users ||--o{ user_report : "举报(reporter/reported)"

    users {
        bigint id PK
        varchar username UK
        varchar password "BCrypt"
        varchar avatar
        int age
        varchar region
        text bio
        enum gender "FEMALE / MALE / SECRET"
        int level
        enum title "LV1 ~ LV10"
        varchar phone
        text blacklist
        bit is_super_admin
        tinyint is_banned
    }
    user_contacts {
        bigint id PK
        varchar username
        varchar contact_username
        varchar group_name "好友分组"
        varchar remark "备注"
    }
    friend_requests {
        bigint id PK
        varchar from_user
        varchar to_user
        enum status "PENDING / ACCEPTED / REJECTED"
    }
    private_messages {
        bigint id PK "Snowflake,无自增"
        bigint sender_id
        bigint receiver_id
        text content
        varchar tp "消息类型"
        datetime sent_time
        varchar client_id "幂等键"
    }
    conversation_unread {
        bigint receiver_id PK "接收者"
        bigint sender_id PK "发送者"
        int unread_count "该会话未读数"
    }
    ql {
        bigint id PK
        varchar name
        varchar owner
        int total_members
        text members
        varchar description
    }
    chatql {
        bigint id PK
        bigint sender_id
        bigint group_id
        text content
        varchar image_path
        varchar msg_client_id "幂等键"
        datetime sent_time
    }
    sq {
        bigint id PK
        varchar applicant
        bigint group_id
        varchar group_name
        varchar group_owner
        enum status "ACCEPTED / PENDING / REJECTED"
    }
    plaza_posts {
        bigint id PK
        bigint user_id
        varchar username
        varchar nickname
        varchar avatar
        text content
        text images "最多9张,逗号分隔"
        varchar voice "单条,与图片互斥"
        int voice_duration
        tinyint visibility "1-公开 2-仅好友 3-私密"
        varchar ip_region "发布IP属地"
        int comment_count
        datetime created_at
        datetime updated_at
    }
    plaza_comments {
        bigint id PK
        bigint post_id "按帖子ID索引"
        bigint user_id
        varchar username
        varchar nickname
        varchar avatar
        text content
        varchar ip_region "留言IP属地"
        datetime created_at
    }
    hy_file_transfer {
        bigint id PK
        varchar sender_username
        varchar receiver_username
        varchar file_name
        varchar file_path
        bigint file_size
    }
    user_feedback {
        bigint id PK
        varchar username
        varchar content
        varchar admin_comment
        bit is_accepted
    }
    user_report {
        bigint id PK
        varchar reporter_username
        varchar reported_username
        varchar report_reason
        varchar approval_status
        varchar approver
        varchar punishment
    }
    ip_blacklist {
        bigint id PK
        varchar ip UK
        varchar remark "拉黑原因/备注"
        datetime created_at
    }
    ai_model {
        bigint id PK
        varchar model_key UK "对外模型标识"
        varchar display_name "展示名"
        varchar endpoint_id "Ark 推理接入点"
        int sort_order "排序"
        tinyint status "1-启用 0-停用"
    }
    ai_role {
        bigint id PK
        varchar role_code UK "角色业务键"
        tinyint role_type "1-私聊 2-群聊"
        varchar role_name "展示名"
        varchar model_name "引用 ai_model.model_key"
        text system_prompt "角色提示词"
        decimal temperature "采样温度"
        int max_tokens "输出上限"
        tinyint status "1-启用 0-停用"
    }
    ai_model ||--o{ ai_role : "model_name(model_key)"
```

---

## 七、目录结构

```text
EIM即时通讯平台/
├── Docker/                         # Docker 部署(一键启动全部组件)
│   ├── docker-compose.yml          #   Compose 编排(含 SeaweedFS)
│   ├── .env.example                #   环境变量模板(密钥 / S3 凭据 / SeaweedFS 控制台密码)
│   └── deploy/
│       ├── nacos-init.sh           #   Nacos 初始化:建命名空间 cyanranye 并发布配置
│       ├── nacos-config/           #   容器化服务配置(im / im-auth / im-gateway)
│       ├── ssl/                    #   入口 Nginx 的 TLS 证书(server.crt / server.key)
│       └── rocketmq/               #   RocketMQ broker.conf 容器化配置
├── im/                             # Java 后端(Spring Cloud Alibaba 微服务)
│   ├── im-common/                  #   公共模块(统一响应、JWT 验签、日志滚动)
│   ├── im-auth/                    #   令牌签发服务(:8081)
│   ├── im-business/                #   业务核心(:8080, REST + WebSocket + SFU 信令)
│   │   └── src/main/java/com/im/pivot/
│   │       ├── controller/         #   REST 控制器(含 UploadsProxyController、MonitorController)
│   │       ├── storage/            #   ObjectStorageService / Local / S3 / Resilient
│   │       ├── handler/            #   9 个 WebSocket 端点 + MQ 消费者
│   │       ├── mq/                 #   MqSendGate 反压闸门 / 三通道配额 / 消费 lag 背压 / 指标
│   │       ├── fanout/             #   WorldFanoutEngine / SessionSink(分片 + 批量投递)
│   │       ├── monitor/            #   ServerMonitor / SessionRegistry 连接统计
│   │       ├── service/            #   业务服务(文件、消息持久化、VoiceCallRegistry 通话状态)
│   │       └── ...
│   └── im-gateway/                 #   网关(:8444, 内网明文, Spring Cloud Gateway)
├── im-frontend/                    # Web 前端(Vue 3 + Vite,含 Dockerfile + nginx.conf)
│   └── src/
│       ├── views/                  #   页面(33+)
│       ├── components/             #   公共组件(VoiceCallOverlay 全局来电层、ReplyAssistant AI 助手弹窗)
│       ├── composables/            #   组合式逻辑(useVoiceCall 全局语音信令、useSfuSession、useAiAssist 流式建议)
│       ├── stores/                 #   Pinia 状态
│       ├── router/                 #   路由
│       ├── js/                     #   加密、Token、IP、录制、远程控制等
│       └── cdn-js/                 #   STOMP / WebRTC / SweetAlert 等本地化依赖
├── electron/                       # Electron 桌面端
│   ├── main.js                     #   主进程(窗口、托盘、IPC、屏幕/音频捕获)
│   ├── preload.js                  #   预加载脚本(安全暴露 IPC)
│   └── input-simulator.js          #   键鼠输入模拟
├── sfu-server/                     #   SFU 媒体服务(:3350, Node.js + mediasoup)
├── 数据库表文件/
│   └── im.sql                      #   广场模块独立建表脚本
├── 压测报告.md                      #   压测方法与数据
└── nacos配置.md                    #   各服务 Nacos 配置参考
```

---

## 八、Docker 一键部署

> 平台提供一套完整的 **Docker Compose 编排**,一条命令即可拉起**基础设施（MySQL / Redis / Nacos / RocketMQ / SeaweedFS)+ 后端微服务 + SFU 流媒体 + Web 前端**,无需手工安装中间件、建库导表或发布 Nacos 配置。后端 / 前端 / 网关镜像由项目内置 Dockerfile **多阶段本地构建**,SeaweedFS 使用官方镜像。
>
> 入口拓扑在容器编排与裸机部署下一致：**Nginx 承担 TLS 终结、IP 黑名单、每 IP 连接数限制与静态托管**；`/wss/**` 以 TCP 透传直达业务节点（每连接 2 个 socket），`/api/**`、`/uploads/**` 转发到网关（`:8444`，内网明文）执行 JWT 验签与 Sentinel 限流。容器编排中该 Nginx 由 `im-frontend` 容器兼任（对外 `:8443`），裸机部署使用独立 Nginx 实例。

### 8.1 部署文件说明

| 文件 | 说明 |
| --- | --- |
| `Docker/docker-compose.yml` | Compose 编排（基础设施 + SeaweedFS + 微服务 + SFU + 前端) |
| `Docker/.env.example` | 环境变量模板，部署前复制为 `.env` 并填写密钥（含 S3 凭据 / SeaweedFS 控制台密码) |
| `Docker/deploy/nacos-init.sh` | Nacos 初始化脚本：自动创建命名空间 `cyanranye`,发布 `im` / `im-auth` / `im-gateway` 及 Sentinel JSON 规则 |
| `Docker/deploy/nacos-config/*.yml` | 容器化服务配置文件（`im.yml` / `im-auth.yml` / `im-gateway.yml`),`nacos-init` 发布时的 dataId 为 `im` / `im-auth` / `im-gateway` |
| `Docker/deploy/rocketmq/broker.conf` | RocketMQ Broker 容器化配置（服务名互访、Topic 自动创建) |
| `Docker/ssl/` | 对外 TLS 证书（`server.crt` / `server.key`），由网关 `keystore.p12` 导出，挂载给入口 Nginx |
| `im-frontend/nginx.conf` | 入口 Nginx 配置：TLS 终结、SPA 托管、`/wss` 直达业务、`/api` `/uploads` 转发网关 |

### 8.2 前置要求

| 组件 | 说明 |
| --- | --- |
| Docker Engine | 20.10+(含 Compose v2 插件) |
| 内存 | 建议 6G+ 以上（Java 微服务 ×3 + 中间件 ×4) |

**端口占用**:

| 端口 | 用途 |
| --- | --- |
| 80 | 仅做 301 跳转到 8443 |
| 8443 | **唯一对外入口**（Nginx：HTTPS / WSS / 前端页面） |
| 8444 | 网关，仅容器内网，不映射到宿主机 |
| 3306 / 6379 | MySQL / Redis |
| 8848 / 9848 | Nacos |
| 9876 | RocketMQ NameServer |
| 10909/10911/10912 | RocketMQ Broker |
| 8333 | SeaweedFS S3 API |
| 127.0.0.1:8888 | SeaweedFS Filer UI(仅本机，未鉴权，勿暴露公网) |
| 127.0.0.1:12535 | SeaweedFS Admin UI(仅本机，用户名 `admin`) |
| 3350 | SFU 信令 |
| 40000-49999/UDP | SFU 媒体流（直播) |

### 8.3 一键启动

```bash
# 1. 进入部署目录
cd Docker

# 2. 生成 .env 并填写密钥
#    必填: JWT_SECRET / INTERNAL_SECRET / RSA_PRIVATE_KEY
#    建议替换: S3_SECRET_KEY / S3_ADMIN_PASSWORD
cp .env.example .env

# 3. 构建镜像并启动全部容器(首次构建较慢,后端走 Maven 多阶段缓存)
docker compose up -d --build

# 4. 查看状态 / 日志
docker compose ps
docker compose logs -f
```

> 首次启动:MySQL 容器会在**首次建库时自动导入 `数据库表文件/im.sql`**;`nacos-init` 容器会在 Nacos 就绪后自动创建命名空间 `cyanranye`,并发布 `im` / `im-auth` / `im-gateway` 配置及 Sentinel JSON 规则；SeaweedFS 会按 `S3_BUCKET` 自动创建 `eim-uploads` 桶。整体就绪需等待数分钟，`im-business` 会等 SeaweedFS 健康检查通过后再启动。

### 8.4 访问入口

| 入口 | 地址 | 说明 |
| --- | --- | --- |
| Web 前端 | `http://宿主机IP/` | Vue3 构建产物 + Nginx |
| 统一入口 | `https://宿主机IP:8443` | Nginx：前端页面 + REST + WSS 同一入口，自签证书需手动信任 |
| Nacos 控制台 | `http://宿主机IP:8848/nacos` | 建议仅内网/本机使用 |
| SeaweedFS S3 | `http://宿主机IP:8333` | 桶 `eim-uploads`,凭据见 `.env` 的 `S3_ACCESS_KEY` / `S3_SECRET_KEY` |
| SeaweedFS Filer UI | `http://127.0.0.1:8888/buckets/eim-uploads/` | 仅本机；未鉴权，勿暴露公网 |
| SeaweedFS Admin UI | `http://127.0.0.1:12535` | 仅本机；用户名 `admin`,密码见 `S3_ADMIN_PASSWORD` |

### 8.5 密钥要点（`.env`)

| 变量 | 建议生成方式 |
| --- | --- |
| `JWT_SECRET` | `openssl rand -base64 64`;`im-auth` / `im-business` / `im-gateway` 共用同一值 |
| `INTERNAL_SECRET` | `openssl rand -hex 32` |
| `RSA_PRIVATE_KEY` | 生成 RSA 2048 后转单行 PKCS#8 Base64(见 `.env.example` 注释) |
| `S3_ACCESS_KEY` / `S3_SECRET_KEY` | SeaweedFS 初始 S3 凭据，同时注入 `im-business` 的 `storage.s3`;生产必须替换 |
| `S3_BUCKET` | 对象存储桶名，默认 `eim-uploads`;SeaweedFS 启动时自动创建 |
| `S3_ADMIN_PASSWORD` | SeaweedFS Admin UI 密码（用户名 `admin`）；生产必须替换 |
| `STORAGE_TYPE` | `s3`(默认，使用 SeaweedFS）或 `local`(回退本地 `uploads/`) |
| `S3_REGION` | AWS SDK region,默认 `us-east-1`,自建 S3 协议存储可不改 |

可选:`MAIL_USERNAME` / `MAIL_PASSWORD`(163 SMTP)、`AI_API_KEY`(AI 对话)、`BAIDU_AK`(位置共享)、`SFU_ANNOUNCED_IP`(局域网演示填宿主机 IP,见下)。

### 8.6 注意事项

- **直播/语音可用性**:浏览器会直连 `SFU_ANNOUNCED_IP` 的 UDP 40000-49999 端口接收媒体流——仅本机演示填 `127.0.0.1`,局域网需填宿主机局域网 IP(如 `192.168.1.100`)。
- **8443 固定暴露**:前端部分 JS 的 WebSocket / 资源地址硬编码为 `主机名:8443`,该端口由入口 Nginx 监听;网关仅在容器内网提供 `8444` 明文服务,不映射到宿主机。
- **对象存储**:默认 `STORAGE_TYPE=s3`,头像 / 聊天图片 / 广场帖子图片与语音 / ZIP 写入 SeaweedFS 的 `eim-uploads` 桶；对外 URL 仍是 `/uploads/**`,由 `im-business` 回源。使用本地磁盘时把 `.env` 的 `STORAGE_TYPE` 设为 `local`。
- **SeaweedFS 凭据**:`S3_ACCESS_KEY` / `S3_SECRET_KEY` 同时用于 SeaweedFS 初始化和 `im-business` 的 `storage.s3`;两处由同一组 `.env` 注入，请勿只改一边。`S3_ADMIN_PASSWORD` 仅用于 Admin UI。`weed mini` 的初始 S3 凭据在**首次启动**时写入 `seaweedfs-data`;已有数据卷时直接改 `.env` 不一定覆盖旧凭据，生产环境请通过 Admin UI / `weed shell` 管理凭据，测试环境可 `docker compose down -v` 后重建。
- **SeaweedFS 控制台安全**:Filer UI(8888）未鉴权，默认只映射到 `127.0.0.1`;Admin UI(12535）默认也只映射到本机，并设置了密码。不要直接把 8888/12535 暴露到公网。
- **日志**:文件日志默认关闭；开启 `LogConfig.LOG_FILE_ENABLED` 后写本地 `los/`,Compose 已挂 `im-logs:/app/los`,不进入 SeaweedFS;`docker compose down -v` 会同时删除 `seaweedfs-data` 与 `im-logs` 卷。
- **修改配置**:业务配置全部托管在 Nacos(命名空间 `cyanranye`），由 `nacos-init` 自动发布；需改配置时直接修改 `Docker/deploy/nacos-config/*.yml`,再重建 `nacos-init` 容器生效。
- **RocketMQ 换镜像版本**:`docker-compose.yml` 中 broker.conf 的挂载路径带版本号（`rocketmq-5.3.1/conf/`），更换镜像 tag 时需同步修改挂载路径。
- **停止 / 清理**:

  ```bash
  docker compose down          # 停止并移除容器(数据卷保留)
  docker compose down -v       # 连数据卷一并删除(慎用,清空所有数据)
  ```

---

## 九、快速开始

> 若希望**一条命令拉起全部组件**,可直接使用 [第八章 Docker 一键部署](#八docker-一键部署），跳过本节的中间件手工初始化。本节为手动源码部署方式。

### 9.1 环境要求

| 组件 | 版本 |
| --- | --- |
| JDK | 25 |
| Maven | 3.9+ |
| Node.js | 24.12+ |
| MySQL | 8.0 |
| Redis | 5.X |
| RocketMQ | 4.x / 5.x(默认 127.0.0.1:9876) |
| Nacos | 2.x / 3.x(注册 + 配置中心) |
| SeaweedFS | 4.51(S3 协议；可用官方二进制或 Docker;也可用 `STORAGE_TYPE=local` 跳过) |

### 9.2 初始化基础设施

1. 启动 MySQL,创建数据库并导入脚本:

   ```bash
   mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS im DEFAULT CHARSET utf8mb4;"
   mysql -uroot -p im < 数据库表文件/im.sql
   ```

   > 脚本里的 `ai_model` 只是示例数据。AI 功能需要自备火山方舟 API Key，并把 `ai_model.endpoint_id` 换成自己在方舟控制台创建的推理接入点 ID；不改也不影响其余功能，只是 AI 相关页面会提示「模型不可用」。

2. 启动 Redis(默认 6379)。

3. 启动 RocketMQ 的 NameServer(9876）与 Broker。

4. 启动 Nacos(8848），按 [`nacos配置.md`](nacos配置.md）创建以下配置（服务名即 dataId 前缀):

   | dataId | 对应配置文件 | 服务 |
   | --- | --- | --- |
   | `im-gateway` | `im-gateway.yml` | 网关（8443) |
   | `im-auth` | `im-auth.yml` | 令牌签发（8081) |
   | `im` | `im.yml` | 业务核心（8080) |

   > `spring.config.import` 使用**不带后缀的 dataId**(`nacos:im` / `nacos:im-auth` / `nacos:im-gateway`)。`im-gateway` 与 `im` 需配置 `jwt.secret-key`,且与 `im-auth` 的值完全一致（对应环境变量 `JWT_SECRET`)。

5. 启动 SeaweedFS(S3 模式必需；只用本地盘可跳过并把 `storage.type` 设为 `local`):

   **方式 A:Docker**

   ```bash
   docker run -d --name eim-seaweedfs \
     -p 8333:8333 -p 127.0.0.1:8888:8888 -p 127.0.0.1:12535:12535 \
     -e AWS_ACCESS_KEY_ID=eimadmin \
     -e AWS_SECRET_ACCESS_KEY=CHANGE_ME_S3_SECRET \
     -e S3_BUCKET=eim-uploads \
     -v seaweedfs-data:/data \
     chrislusf/seaweedfs:4.51 \
     mini -dir=/data -admin.allowInsecureBind -admin.password=CHANGE_ME_ADMIN_PASSWORD
   ```

   > Admin UI 默认只监听容器内 `127.0.0.1`,所以 Docker 方式需要 `-admin.allowInsecureBind`;`-admin.password` 用于避免无鉴权控制台暴露。

   **方式 B:Windows / Linux 原生二进制**

   ```powershell
   cd C:\Users\<user>\Documents\SeaweedFS
   $env:AWS_ACCESS_KEY_ID="eimadmin"
   $env:AWS_SECRET_ACCESS_KEY="CHANGE_ME_S3_SECRET"
   $env:S3_BUCKET="eim-uploads"
   .\weed.exe mini -dir="C:\Users\<user>\Documents\SeaweedFS\data"
   ```

   启动后 S3 端点为 `http://127.0.0.1:8333`,Admin UI 为 `http://127.0.0.1:12535`。然后在 Nacos 的 `im` 配置中设置:

   ```yaml
   storage:
     type: s3
     s3:
       endpoint: http://127.0.0.1:8333
       access-key: eimadmin
       secret-key: CHANGE_ME_S3_SECRET
       bucket: eim-uploads
   ```

   > 若 im-business 在 Docker 中、SeaweedFS 在宿主机，`endpoint` 改为 `http://host.docker.internal:8333`。

### 9.3 启动后端

```bash
# ===== 1. 启动 SFU 流媒体服务 (Node.js + mediasoup) =====
cd sfu-server
npm install
npm run start          # 默认监听 :3350

# ===== 2. 启动 Java 微服务 =====
cd ../im

# 安装公共模块到本地仓库
mvn clean install -pl im-common -DskipTests

# 分别启动三个服务(建议 auth → business → gateway,网关最后启动可避免首连冷启动)
# 业务多实例时用 --server.port 区分(如 8090 / 8092)
mvn spring-boot:run -pl im-auth
mvn spring-boot:run -pl im-business --spring.boot.run.arguments="--server.port=8090"
mvn spring-boot:run -pl im-gateway --spring.boot.run.arguments="--server.port=8444 --server.address=127.0.0.1"

# ===== 3. 启动 Nginx 统一入口(TLS 终结 + 粗粒度防护) =====
# 安装 nginx 后,把证书(server.crt/server.key)与 conf/nginx.conf、conf/blacklist.conf 配好:
#   /wss/**  → 127.0.0.1:8090 与 8092(明文 WS,轮询)
#   /api/**、/uploads/** → 127.0.0.1:8444(网关)
cd <nginx安装目录>
./nginx.exe -t        # 校验配置
./nginx.exe           # 启动(Linux 为 nginx)
```

**对象存储配置（二选一)**:

- 直接改 Nacos 的 `im` 配置（`storage.type=s3`、endpoint、access-key、secret-key、bucket），重启 `im-business`;
- 或在启动 `im-business` 前设置环境变量（`Docker/deploy/nacos-config/im.yml` 中的 `${...}` 占位符会读取):

  ```powershell
  $env:STORAGE_TYPE="s3"
  $env:S3_ENDPOINT="http://127.0.0.1:8333"
  $env:S3_ACCESS_KEY="eimadmin"
  $env:S3_SECRET_KEY="CHANGE_ME_S3_SECRET"
  $env:S3_BUCKET="eim-uploads"
  $env:S3_REGION="us-east-1"
  mvn spring-boot:run -pl im-business
  ```

**IDEA 启动提示**:

如果运行 `ImApplication` 报 `Command line is too long`,这是 Windows 命令行 32KB 限制导致的 classpath 过长（当前依赖约 349 个 jar)。在 `Run` → `Edit Configurations` → `Modify options` → `Shorten command line` 选择 **`@argfile`** 即可，不影响任何业务行为。

验证:
- SFU 服务:`http://localhost:3350`(mediasoup HTTP API)
- Nginx 入口:`https://localhost:8443/nginx-health` 返回 `ok`
- 服务注册:Nacos 控制台 → 服务列表应出现 `im-auth`、`im`、`im-gateway`

### 9.4 启动前端（Web)

```bash
cd im-frontend
npm install
npm run dev
```

浏览器访问 `https://localhost:5173`(开发环境已启用 HTTPS 与代理)。

### 9.5 启动桌面端（Electron)

```bash
cd electron
npm install
npm run start          # 开发运行
npm run dist           # 打包 Windows 安装包(输出到 dist/)
```

---

## 十、配置说明

所有服务配置统一托管在 **Nacos 配置中心**,要点如下:

| 配置项 | 说明 |
| --- | --- |
| `jwt.secret-key` | JWT 签名与本地验签密钥（HS512,建议 64 字节 Base64 随机串);`im-auth`、`im-gateway`、`im-business` 三处必须完全一致 |
| `server.port`(网关) | 裸机部署固定 `8444` 并绑 `127.0.0.1`(内网明文），对外 TLS 由 Nginx `:8443` 承担 |
| Nginx `conf/blacklist.conf` | 长期 IP 黑名单（`deny <IP/网段>;`),`nginx -s reload` 热生效 |
| Nginx `limit_conn` / `limit_req` | WS 每 IP 并发连接上限（默认 100）与握手速率（默认 50r/s + burst 100) |
| `jwt.access-token-expiration` | accessToken 有效期，默认 1800000ms(30min) |
| `jwt.refresh-token-expiration` | refreshToken 有效期，默认 604800000ms(7d) |
| `auth.internal-secret` | 服务间内部密钥，用于 `im-business` 调用 `im-auth` 签发 Token |
| `rsa-key.private-key` | 服务端 RSA 私钥（解密前端 AES 密钥用），公钥经 `/api/crypto/publicKey` 下发 |
| `ai.api-key` | 火山方舟 API Key(AI 对话与助手) |
| `ai.timeout-seconds` | 单次流式响应的 chunk 间隔超时，默认 `60`;超过即判定模型侧卡住并释放线程 |
| `baidu.ak` | 百度地图 AK(位置共享) |
| `verify-code.*` | 邮箱验证码:5min 过期、60s 重发间隔、单日上限 10 次 |
| `spring.mail.*` | 163 SMTP 邮件服务 |
| `rocketmq.name-server` | RocketMQ 地址，默认 `127.0.0.1:9876`;私聊使用 `PRIVATE_CHAT_PERSIST`,群聊使用 `GROUP_CHAT` / `GROUP_FANOUT` |
| `spring.data.redis.*` | Redis 地址与连接池；未读计数、`user → node` 路由、节点频道、IP 黑名单共用 |
| `spring.datasource.*` | MySQL 连接（HikariCP 连接池);URL 建议常开 `rewriteBatchedStatements=true` |
| `storage.type` | `local`(默认，写本地 `uploads/`）或 `s3`(写 SeaweedFS 等 S3 协议存储);Docker 模板默认 `s3` |
| `storage.s3.endpoint` | S3 端点，容器内 `http://seaweedfs:8333`,本机 `http://127.0.0.1:8333` |
| `storage.s3.access-key` / `secret-key` | S3 凭据，必须与 SeaweedFS 启动时的 `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` 一致 |
| `storage.s3.bucket` | 桶名，默认 `eim-uploads`;`auto-create-bucket=true` 时不存在会自动创建 |
| `storage.s3.region` / `path-style` | 自建 S3 协议存储使用 `us-east-1` + `path-style: true` |
| `file.upload-dir` | 本地存储/回退目录，默认 `uploads/` |
| `spring.servlet.multipart.max-file-size` | 单文件上限，默认 `500MB`;ZIP 上传与聊天图片分别还有更小的业务限制 |
| `logging` / `logback-spring.xml` / `LogConfig.LOG_FILE_ENABLED` | 日志级别与 8 小时窗口滚动；文件日志默认关闭，开启后只写本地 `los/`,与 `storage` 配置无关 |
| `ws.world.*` | 扇出参数:`outbound-queue-capacity=64`、`max-drops-before-close=500`、`fanout-workers=128`、`fanout-shards=16` |
| `im.mq.backpressure.*` | MQ 反压总开关与三通道配额（`private-persist` / `group-persist` / `group-fanout`);`enabled=false` 一键降级为直通，指标仍照常采集 |
| `im.mq.backpressure.lag.*` | 消费 lag 背压：采样间隔、SOFT / HARD 档阈值、SOFT 档限速（每秒放行数) |
| `contact.cache.*` | 私聊好友关系 Caffeine 缓存:`max-size=200000`、`ttl-seconds=60` |
| `im.rtc.mode` | 媒体面模式:`native`(自建 WebRTC）或 `trtc`(腾讯云 TRTC）；服务启动时读取，运行期不切换 |
| `im.rtc.sdk-app-id` / `secret-key` | TRTC 应用凭证，仅服务端使用；`secret-key` 不下发前端，前端只拿按 `userId` 签发的 `userSig` |
| `im.rtc.sig-expire-seconds` | `userSig` 有效期，默认 7200s;每次进房均按需重新签发 |
| `im.rtc.room-id-base.*` | 各场景数字房间号基址（`live` / `call` / `voiceroom`），三者必须互不重叠 |
| `im.sfu.url` / `im.sfu.token` | 自建 SFU 内部通道地址与共享密钥；`mode=trtc` 时不建立该连接 |
| `ws.max-text-buffer-size` / `ws.max-binary-buffer-size` | WS 单连接缓冲区，同时也是**单条消息上限**。**必填，代码不提供默认值**,缺失直接启动失败；模板 8192 / 8192(每连接约 119KB)。超限消息会被拒绝并以关闭码 1009 断开 |
| `auth.service.url` | `im-auth` 地址，默认 `http://localhost:8081`;仅登录 / 刷新令牌时调用 |
| `im.sfu.url` | `sfu-server` 内部 WebSocket 地址，默认 `ws://127.0.0.1:3350` |

---

## 十一、安全设计

1. **JWT 双 Token**:短效 accessToken(30min)+ 长效 refreshToken(7d），前端在剩余有效期不足 10min 时主动预刷新。
2. **接口负载加密**:请求体使用随机 AES 密钥加密，密钥再用 RSA 公钥加密传输，响应体同样 AES 加密返回，防止明文抓包。
3. **内部密钥防伪造**:网关在转发请求时主动剥离 `X-Internal-Secret` 头，仅允许 `im-auth` 与 `im-business` 服务间直连携带。
4. **分层验签**:HTTP 由网关 `AuthGlobalFilter` 本地验签并注入 `X-Username`;WS 握手由业务 `AuthHandshakeInterceptor` 本地验签；文件与 AI 接口再经业务拦截器自验并核对 `X-Username`。任一步失败即 401 / 拒绝握手（fail-closed)。校验不产生网络调用，`im-auth` 只负责签发与密钥托管。
5. **敏感词过滤（后端全链路)**:基于 **Aho-Corasick 多模式匹配算法**构建敏感词过滤器，在**私聊、群聊、世界大厅、匿名匹配、临时聊天室**全部文本消息通道后端统一打码，保证前端可被绕过时仍具备兜底合规能力；前端保留反调试保护，IP 属地展示仅到省区粒度。
6. **密码安全**:密码使用 BCrypt 散列存储。
7. **两层 IP 黑名单**:边缘层由 Nginx `deny` 承担长期 / 批量封禁（`blacklist.conf`,reload 热生效）；应用层黑名单由管理端在 `im-business` 维护，MySQL 持久化 + Redis 缓存（`ip:blacklist:{ip}`,键无 TTL），网关全局过滤器在认证之前解析真实 IP,命中即 403,业务启动时按批（200 条）灌库中 IP 入 Redis,增删走接口即时生效、无需重启；Redis 异常时 fail-open 放行保证可用性。
8. **WS 连接标识**:握手阶段记录 `username`、`deviceId`(`did`)、客户端真实 IP;业务侧按 `sessionId` 登记每条真实连接，支持同一账号多连接识别与后续顶号治理。
9. **对象存储安全**:SeaweedFS 桶默认私有，浏览器访问的 `/uploads/**` 由 `im-business` 回源；ZIP 有独立鉴权下载接口，不会通过公开路径直接暴露。Filer UI 未鉴权、Admin UI 有密码，Compose 默认都把这两个控制台端口映射到 `127.0.0.1`,不要暴露公网。生产环境必须替换 `S3_SECRET_KEY` / `S3_ADMIN_PASSWORD`。
10. **日志本地化**:文件日志默认关闭；开启 `LogConfig.LOG_FILE_ENABLED` 后只写本地 `los/`,不进入 SeaweedFS;Docker 使用 `im-logs` 卷持久化，避免容器重建丢日志。

---

## 十二、常见问题

| 问题 | 排查建议 |
| --- | --- |
| WebSocket 连不上（502) | Nginx 在运行但上游不可达：确认两个 `im-business` 实例（8090/8092）已启动，再看 Nginx `logs/error.log` |
| WebSocket 连不上（其他) | 确认 Nginx(8443）与 `im-business` 已启动、`vite.config.js` 的 `VITE_WSS_TARGET` 指向 Nginx 入口 |
| 消息无法跨端送达 | 确认 RocketMQ NameServer 可达，且 `PRIVATE_CHAT_PERSIST` / `GROUP_CHAT` / `GROUP_FANOUT` 的消费者组正常 |
| 上传文件失败 | 先看控制台 `[存储] 当前存储类型`;S3 模式检查 endpoint / S3 凭据 / 桶，local 模式检查 `file.upload-dir` 权限与 `spring.servlet.multipart.max-file-size` |
| 私聊时间整体偏移 8 小时 | 检查 JDBC URL 的 `serverTimezone`;`sent_time` 已按字符串绑定，若仍偏移，确认写入使用的是字符串绑定而非 `Timestamp` |
| 高连接数下 OOM | WS 缓冲区是**按连接预分配**的（与是否收发消息无关):512KB / 1MB 时每连接约占 2.37MB,2,000 连接就是 4.7GB。把 `ws.max-text-buffer-size` / `ws.max-binary-buffer-size` 设为 `8192` / `8192`,每连接约 119KB |
| 启动报缺少 `ws.max-text-buffer-size` | 该配置项必须在 Nacos 的 `im` 配置里显式填写；`Docker/deploy/nacos-config/im.yml` 与 `nacos配置.md` 提供了模板 |
| 建连风暴后服务假死（HTTP 也超时) | `java -jar` 启动时，Spring Boot 嵌套 JAR 的类加载锁会与虚拟线程下的类加载交叉死锁，触发点是 JWT 的 `ServiceLoader` 查找。改用解压目录 `-cp "BOOT-INF/classes;BOOT-INF/lib/*"` 启动，或启动后先手动连一条 WS 预热 |
---