# EIM 即时通讯平台

> 一个基于 **Spring Cloud Alibaba 微服务 + Vue 3 + Electron + Android** 的即时通讯(IM)平台,支持文字/图片/语音消息、群聊、语音通话、直播、屏幕录制、远程控制、AI 对话等多种社交与协作能力,并提供 Windows 桌面端安装包与 Android 手机端 App

- **后端**:Java 25 / Spring Boot 4.0.6 / Spring Cloud 2025.1.2 / Spring Cloud Alibaba 2025.1.0.0
- **前端**:Vue 3.5 / Vite 8 / Pinia
- **桌面端**:Electron 34 / electron-builder(NSIS 安装包)
- **移动端**:Android(Kotlin + Compose `Material3`)
- **数据库**:MySQL 8.0
- **Docker**:内置 Docker Compose 编排,一条命令拉起基础设施 + 全部微服务
- **消息可靠性**:私聊异步持久化(Snowflake ID + `client_id` 幂等 + 批量 `INSERT IGNORE`)、Redis 未读计数、撤回补偿、多连接投递
- **高并发扇出**:世界频道 / 群聊 / 直播 / 聊天室统一扇出引擎(有界队列 + 虚拟线程 worker + 慢客户端丢弃)
- **压测数据**:统一见 [`压测报告.md`](压测报告.md)

---

## 目录

- [一、功能总览](#一功能总览)
- [二、技术栈](#二技术栈)
- [三、系统架构](#三系统架构)
- [四、微服务模块](#四微服务模块)
- [五、核心流程设计](#五核心流程设计)
- [六、数据库设计](#六数据库设计)
- [七、目录结构](#七目录结构)
- [八、Docker 一键部署](#八docker-一键部署)
- [九、快速开始](#九快速开始)
- [十、配置说明](#十配置说明)
- [十一、安全设计](#十一安全设计)
- [十二、常见问题](#十二常见问题)

---

## 一、功能总览

### 1. 即时通讯核心

| 功能 | 说明 |
| --- | --- |
| 私聊 | 文字 / 图片消息,支持撤回、已读回执、正在输入提示、未读计数;异步落库、多连接投递、一键已读 |
| 群聊 | 建群、入群申请审批、群成员管理、群消息广播 |
| 世界大厅 | 全局公开聊天频道 |
| 匿名匹配 | 随机匹配陌生人匿名聊天(基于 Redis 跨节点匹配) |
| 临时聊天室 | 按房间号加入的临时会话 |
| 敏感词过滤 | 私聊/群聊/世界大厅/匿名匹配/临时聊天室全文本通道在后端统一敏感词打码 |

### 2. 社交与内容

| 功能 | 说明 |
| --- | --- |
| 好友系统 | 好友申请 / 同意 / 拒绝、好友分组、备注 |
| 朋友圈 | 发帖、配图、点赞、评论,展示 IP 属地 |
| 灵魂匹配 | 匿名匹配交友 |

### 3. 实时协作(WebRTC / 流媒体)

| 功能 | 说明 |
| --- | --- |
| 语音通话 | WebRTC P2P 直连(信令经 WebSocket 转发,支持多人语音房间) |
| 语音聊天室 | 多人语音房间 |
| 视频直播 | 主播推流 / 观众观看(SFU 架构,主播 simulcast 三层推流,观众可选 自动/1080P/720P/480P 清晰度挡位) |
| 位置共享 | 实时位置共享(接入百度地图) |
| 远程控制 | 远程控屏信令转发 |
| 屏幕录制 | 浏览器 / Electron 端屏幕 + 系统音频录制 |

### 4. 效率工具

| 功能 | 说明 |
| --- | --- |
| 备忘录 | 文本 / 语音备忘 |
| 日程管理 | 优先级 + 定时提醒 |
| 文件传输 | 点对点 / 服务端中转文件 |
| AI 对话 | 流式(SSE)多模型对话(DeepSeek V4 / GLM 5.2 等) |

### 5. 平台运营

| 功能 | 说明 |
| --- | --- |
| 用户体系 | 用户名 / 邮箱验证码注册登录、个人资料、等级头衔 |
| 举报 / 反馈 | 用户举报审核、用户反馈采纳 |
| 管理后台 | 用户管理、封禁、公告发布、举报审核、反馈处理、数据看板(Chart.js) |
| 公告系统 | 版本化更新公告(FEATURE / BUGFIX / IMPROVEMENT) |
| IP黑名单 | 动态封禁客户端IP |
| 服务监控 | 服务器 CPU / 内存 / 磁盘 / JVM 堆 + 各 WebSocket 通道实时连接数 |

---

## 二、技术栈

### 后端

| 分类 | 技术 |
| --- | --- |
| 基础框架 | Spring Boot 4.0.6、Spring Cloud 2025.1.2、Spring Cloud Alibaba 2025.1.0.0 |
| 运行环境 | JDK 25(开启**虚拟线程**) |
| 微服务组件 | Nacos(注册 / 配置中心)、Spring Cloud Gateway(响应式网关)、Sentinel(限流) |
| 消息中间件 | RocketMQ(私聊异步持久化、群聊持久化与扩散) |
| 缓存 / 订阅 | Redis(跨节点消息、在线状态、未读计数、用户→节点路由、IP 黑名单缓存) |
| 本地缓存 | Caffeine(私聊好友关系) |
| 数据访问 | Spring Data JPA(Hibernate)、MySQL 8、P6Spy(SQL 日志) |
| 实时通信 | Spring WebSocket(9 个信令端点)+ 自研多频道扇出引擎 |
| 安全 | JWT(双 Token)、网关与业务本地验签(HS512)、RSA + AES 接口加密、BCrypt 密码散列、网关 IP 黑名单(Redis) |
| 外部服务 | 火山方舟 Ark(LLM)、百度地图、163 SMTP(邮件验证码) |

### 前端(Web)

| 分类 | 技术 |
| --- | --- |
| 框架 | Vue 3.5、Vue Router 4、Pinia |
| 构建 | Vite 8(HTTPS 开发环境) |
| 通信 | Fetch(统一加密请求客户端)、原生 WebSocket / STOMP |
| 实时能力 | WebRTC、屏幕捕获、系统音频捕获 |
| 可视化 | Chart.js |
| 安全 | 前端 AES 生成 + RSA 加密负载、Token 主动预刷新、反调试、敏感词过滤 |

### 桌面端(Electron)

| 分类 | 技术 |
| --- | --- |
| 运行环境 | Electron 34(主进程 / preload 分层) |
| 打包 | electron-builder(NSIS 安装包、开机自启、托盘、UAC 提权) |
| 多媒体 | 系统音频回环捕获、屏幕捕捉、fluent-ffmpeg |
| 网络 | multicast-dns / bonjour-service |
| 存储 | electron-store |

### 移动端(Android App)

| 分类 | 技术 |
| --- | --- |
| 运行环境 | Android 原生应用,minSdk 28 / targetSdk 36(包名 `com.im.eimapp`) |
| 界面 | 原生启动壳(Kotlin + Compose `Material3`)+ WebView 承载前端页面 |
| 加载模式 | WebView 加载远端 Vue3 页面,业务逻辑全部由前端承载 |
| 生命周期桥 | 前后台切换(`notifyForeground/Background`)补心跳、物理返回键拦截、Cookie 落盘 |
| 权限管理 | `prompt` 桥(`EIM_PERM:q:/r:`)查询 / 申请**真实安卓运行时权限**(麦克风/摄像头/存储/位置/通知) |
| 通讯 | 自签证书信任(开发)、自动探测本机 IPv4、加载失败自动重试 |
| 构建 | 原生 Android Gradle + Kotlin DSL,`build.gradle.kts` 管理编译 |

---

## 三、系统架构

```mermaid
flowchart TB
    subgraph Client["客户端层"]
        Web["Web 前端<br/>Vue 3 + Vite + Pinia<br/>(HTTPS :5173)"]
        Desk["Electron 桌面端<br/>主进程 + preload + 渲染层"]
        App["Android App<br/>Kotlin + WebView 套壳"]
    end

    subgraph Access["接入层"]
        GW["im-gateway (HTTPS :8443)<br/>Spring Cloud Gateway · WebFlux<br/>JWT 本地验签(HTTP + WS, HS512)<br/>Sentinel 限流 · 真实 IP<br/>IP 黑名单(Redis)"]
    end

    subgraph Service["微服务层"]
        AUTH["im-auth (:8081)<br/>JWT 签发 / 刷新 · 密钥托管<br/>邮箱验证码"]
        BIZ["im-business (:8080) × N<br/>REST API + 9 个 WS 端点<br/>本地二次验签<br/>多频道扇出引擎<br/>私聊异步持久化消费者"]
        SFU["sfu-server (:3350)<br/>Node.js + mediasoup<br/>simulcast · 观众选层"]
    end

    subgraph Infra["中间件层"]
        NACOS["Nacos<br/>注册中心 + 配置中心"]
        MYSQL[("MySQL 8<br/>users / private_messages / chatql ...")]
        REDIS[("Redis<br/>online / unread / user-node<br/>node channel / world cache / IP blacklist")]
        MQ["RocketMQ<br/>PRIVATE_CHAT_PERSIST<br/>GROUP_CHAT / GROUP_FANOUT"]
    end

    Web -->|"HTTPS / WSS"| GW
    Desk -->|"HTTPS / WSS"| GW
    App -->|"HTTPS / WSS"| GW
    Web -->|"WebRTC 媒体流 (DTLS/SRTP UDP)"| SFU
    Desk -->|"WebRTC 媒体流 (DTLS/SRTP UDP)"| SFU
    App -->|"WebRTC 媒体流 (DTLS/SRTP UDP)"| SFU
    GW -->|"/api/**  /wss/** (+ X-Username)"| BIZ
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
```

> `im-gateway` 与 `im-business` 各自持有同一份 HS512 密钥(`jwt.secret-key`),在本地完成 JWT 验签;`im-auth` 只负责签发 / 刷新令牌与托管密钥,不参与业务请求的校验。

### 消息链路(核心亮点)

- **私聊**:发送方 WS → Caffeine 好友关系校验 → Snowflake ID + `client_id` → RocketMQ `PRIVATE_CHAT_PERSIST` → 消费者批量 `INSERT IGNORE` → Redis 未读 `INCRBY` → 按 `user → node` 路由 → Redis 节点频道 → 接收方所有在线 session。发送方在 MQ 发送成功即收到 ACK,不等待落库。
- **群聊**:发送 → RocketMQ `GROUP_CHAT` 异步落库 → `GROUP_FANOUT` 扩散 → `WorldFanoutEngine` 的 `group:{id}` 频道 → 本节点在线群成员;MQ 线程只入队,不直接写 socket。
- **世界频道**:上行 → `WorldFanoutEngine` 的 `world` 频道本地扇出 + Redis `websocket:cross-node:world_chat` 跨节点广播;历史消息在 Redis List 中保留最近 50 条。
- **直播 / 临时聊天室**:使用 `live:{roomId}`、`lts:lobby`、`lts:room:{name}` 频道隔离,一条房间消息只投递给订阅该房间的连接。
- **匿名匹配**:基于 Redis 发布 / 订阅 + 节点身份(`NodeIdentity`)实现跨节点匹配。
- **实时音视频**:直播媒体流经 `sfu-server` 中转,主播 simulcast 三层推流,观众按带宽选层;语音通话为 WebRTC P2P,仅 SDP / ICE 信令经 WebSocket 转发。

### WebSocket 端点

| 端点 | 说明 |
| --- | --- |
| `/wss/chat` | 世界大厅 |
| `/wss/private-chat` | 私聊(消息 / 撤回 / 已读回执 / 正在输入) |
| `/wss/group-chat` | 群聊 |
| `/wss/anonymous-chat` | 匿名匹配聊天 |
| `/wss/lts-chat` | 临时聊天室 |
| `/wss/voice-chat` | 语音通话 / 语音房间信令 |
| `/wss/location-share` | 位置共享 |
| `/wss/live-stream` | 视频直播信令 |
| `/wss/remote-control` | 远程控屏信令 |

所有端点统一经 `?token=` 参数认证,握手时由 `AuthHandshakeInterceptor` 使用共享 HS512 密钥**本地验签**(不调用 `im-auth`),并注入 `username`、`deviceId`、`ip`;若网关透传了 `X-Username`,必须与自验结果一致。业务层不信任外部伪造的 `X-Username`。

### WebSocket 连接治理

- **双认证、fail-closed**:网关 `AuthGlobalFilter` 先本地验签一次,业务 `AuthHandshakeInterceptor` 再用同一密钥本地自验一次;无 token、token 无效、token 过期一律拒绝握手,全程无网络调用。
- **真实连接统计**:`SessionRegistry` 在各端点 `afterConnectionEstablished` / `afterConnectionClosed` 按 `sessionId` 登记 / 注销,不受账号去重影响;直播通道额外维护 `host` / `audience` 角色。
- **私聊多连接**:同一用户允许多条私聊连接(页面 + 消息弹窗 / 多标签页),投递时发给该用户所有在线 session;只有最后一条连接关闭时才摘除 `user → node` 路由。
- **WS buffer 可配置**:`ws.max-text-buffer-size` / `ws.max-binary-buffer-size`,默认 1MB。buffer 按 session 预分配,1MB 会显著增加每连接内存;高连接场景建议 64KB / 128KB。
- **统一扇出引擎**:世界频道 / 群聊 / 直播 / 聊天室共用 `WorldFanoutEngine`,每连接一个有界队列、分片 dispatcher、虚拟线程 worker,慢客户端丢弃 / 关闭,不阻塞广播线程。

### 服务监控(运维能力)

平台内置**服务监控接口**,供管理后台监控服务器与 WebSocket 运行状态。沿用既有 Java WebSocket 9 个端点统一接入,所有采集均使用**原生 JDK API**,零第三方依赖。

| 接口 | 说明 |
| --- | --- |
| `GET /api/monitor/server` | 服务器 CPU 使用率、物理内存总量 / 可用、各磁盘分区容量与可用,以及 JVM 内存(堆 used / committed / max、非堆)与 GC 统计 |
| `GET /api/monitor/ws` | 各 WebSocket 通道实时连接数与总数,直播通道额外附"主播 / 观众"细分 |

- **鉴权**:两个接口统一挂载在 `JwtAuthInterceptor` 上,需携带合法 `Authorization: Bearer <token>`,与现有后台接口规则一致,缺失 / 无效均拒绝(fail-closed)。
- **真实连接统计**:`SessionRegistry` 在各端点的 `afterConnectionEstablished` / `afterConnectionClosed` 统一按 `sessionId` 登记 / 注销,得到不受账号去重、业务状态影响的**真实连接数**(建立 +1、断开 -1);直播通道在 create / join / leave 时额外同步 `host` / `audience` 角色用于细分。
- **数据展示**:管理后台「服务监控」页(默认落地页)每 5 秒自动刷新,支持手动刷新;卡片式展示 CPU / 内存 / 磁盘 / JVM 堆与 GC,表格展示各 WebSocket 通道连接数。

---

## 四、微服务模块

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `im-common` | - | 公共库:统一响应体 `R`、分页结果 `PageResult`、JWT 本地验签 `JwtVerifier`、统一异常、自定义日志滚动策略 |
| `im-gateway` | 8443(HTTPS) | 统一入口:JWT 本地验签全局过滤器(HTTP + WS)、IP 黑名单过滤(Redis)、Sentinel 限流、HSTS、客户端真实 IP 解析与透传、剥离伪造内部密钥头 |
| `im-auth` | 8081 | 令牌签发与密钥托管:登录 / 注册 / 邮箱验证码、JWT 签发与刷新、内部服务密钥校验 |
| `im-business` | 8080 | 业务核心:用户 / 好友 / 群组 / 消息 / 朋友圈 / 日程 / 文件 / AI / IP 黑名单管理 / 服务监控 / 后台管理等 REST API;9 个 WebSocket 端点;`WorldFanoutEngine` 多频道扇出;私聊异步持久化 consumer;Redis 未读计数与 `user → node` 路由 |
| `sfu-server` | 3350 | 流媒体服务(Node.js + mediasoup):WebRTC SFU 媒体中转、多人房间管理、simulcast 多层转发与观众选层(`set_preferred_layers`)、媒体面 UDP |

> 模块间通过 Nacos 服务发现通信;`im-business` 调用 `im-auth` 签发 Token 时携带 `X-Internal-Secret` 内部密钥,**且网关会主动剥离外部请求伪造的该请求头**,防止越权调用。`im-gateway`、`im-business` 与 `im-auth` 共用同一份 HS512 密钥,前两者在本地完成验签,`im-auth` 不参与业务请求校验。`sfu-server` 作为独立媒体服务,负责**直播**的媒体流中转(语音通话走 P2P 直连、不经 SFU),信令由 `im-business` 的 WebSocket 端点协调。

---

## 五、核心流程设计

### 5.1 认证与 Token 刷新

```mermaid
sequenceDiagram
    participant C as 客户端
    participant GW as 网关 :8443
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

链路要点:

- **双 Token 体系**:accessToken 有效期 30min,refreshToken 有效期 7 天,前端仅在访问令牌剩余有效期不足 10min 时主动调用刷新接口,避免业务请求途中返回 401。
- **HTTP 与 WS 统一验签**:`AuthGlobalFilter` 在网关入口用共享 HS512 密钥一次性完成 HTTP 与 WebSocket 的 JWT 验签,通过后向业务注入 `X-Username` 与 `X-Real-IP`;验签为纯 CPU 计算,不产生网络调用与额外连接。
- **业务二次自验**:WebSocket 握手由 `AuthHandshakeInterceptor`、文件与 AI 接口由 `JwtAuthInterceptor` / `AIController` 用同一密钥本地再验一次,并校验 `X-Username` 与自验结果一致,防止内网直连或伪造头绕过网关;任一步失败都拒绝(fail-closed)。
- **im-auth 职责**:只负责签发 / 刷新令牌与托管 HS512 密钥,登录与刷新时由 `im-business` 携带 `X-Internal-Secret` 调用,不参与业务请求的校验。
- **内部服务认证**:`im-business` 调用 `im-auth` 内部接口时携带 `X-Internal-Secret` 密钥,网关会主动剥离外部请求伪造的该请求头,防止越权调用。
- **刷新生效**:前端用 refreshToken 换取新 accessToken 后,后续请求自动携带新令牌;refreshToken 过期则需重新登录。

### 5.2 接口加密(RSA + AES)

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

链路要点:

- **混合加密**:非对称 RSA 只用来护送对称密钥,实际请求 / 响应体用性能更优的 AES 加密,兼顾安全与加解密开销。
- **请求加密**:前端每次请求生成随机 AES 密钥,先用 AES 加密请求体,再用服务端下发的 RSA 公钥加密该 AES 密钥,连同 `X-Encrypted: true` 头一并提交;服务端 `DecryptRequestBodyAdvice` 用 RSA 私钥解出 AES 密钥,再解密请求体。
- **响应加密**:`EncryptResponseBodyAdvice` 统一对响应体做 AES 加密,前端用本地持有的 AES 密钥解密,防止明文抓包与中间人篡改。
- **密钥保管**:RSA 私钥仅存于服务端配置(`rsa-key.private-key`),公钥经 `/api/crypto/publicKey` 公开下发;AES 密钥为一次性会话密钥,不落库。

### 5.3 私聊消息链路(异步持久化 + 节点路由)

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
    MQ-->>WS: SendResult
    WS-->>S: message_ack
    MQ->>P: 批量消费-默认100条
    P->>DB: INSERT IGNORE-批量-client_id幂等
    P->>R: 未读 INCRBY-total/conv-Lua
    P->>R: 查询 user 到 node 路由
    P->>N: 发布到节点频道
    N->>B: 推送给该用户所有在线 session
    Note over P,B: 落库后投递,pending recall 跳过,重复消息由 client_id 幂等
```

链路要点:

- **ACK 不等落库**:WS 线程只做好友校验、Snowflake 生成、MQ 异步发送,发送成功即回 `message_ack`;DB 写入完全移出 WS 热路径。
- **幂等落库**:`private_messages.id` 为 Snowflake(无自增),`client_id` + `(sender_id, client_id)` 唯一索引配合 `INSERT IGNORE`;MQ 重试 / 客户端重发不会产生重复行。
- **批量写入**:consumer 默认 100 条一批,配合 `rewriteBatchedStatements=true`,显著减少网络往返;`rewriteBatchedStatements` 应常开,不要只压测时开。
- **未读计数**:落库成功后用 Lua 同时 `INCRBY` 总未读与会话未读;上线时从 DB 重建,Redis 异常回源 DB。
- **节点路由**:`im:private:user-node:{username}` 存 `nodeId`,TTL 120s,心跳续期;私聊按接收方所在节点投递到 `im:private:node:{nodeId}`,不在全节点广播。
- **多连接投递**:同一用户允许多条私聊 WS 连接(页面 + 弹窗 / 多标签页),投递时发给该用户所有在线 session;最后一条连接关闭才摘除节点路由。
- **撤回补偿**:撤回先按 `id + senderId` 删除;消息还在 MQ 未落库时写入 pending recall,消费者插入后立即删除并跳过投递;撤回事件的 `messageId` 必须字符串化,避免 Snowflake 在 JS 中丢精度。
- **时间字段**:`sent_time` 以 `yyyy-MM-dd HH:mm:ss` 字符串绑定,避免 JDBC `serverTimezone=UTC` 与 JPA 读取之间的 8 小时偏移;群聊走 JPA save 无此问题。
- **一键已读**:`POST /api/v1/private-messages/mark-all-read` 批量更新全部未读,并清空 Redis 总未读/会话未读缓存。
- **已知边界**:私聊主要瓶颈在 MySQL 批量落库 / consumer,不是 WebSocket 发送;具体容量数据见压测报告。

### 5.4 群聊消息链路(异步持久化 + 广播扩散)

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
    WS->>MQ: asyncSend GROUP_CHAT:MSG<br/>(发送线程不碰 DB,立即返回,削峰解耦)
    MQ->>PC: 消费 GROUP_CHAT
    Note over PC: 幂等落库:clientId + groupId 唯一索引查重<br/>重复消费直接复用已存记录
    PC->>PC: saveAndFlush 写入 MySQL,取自增 id
    PC->>MQ: asyncSend GROUP_FANOUT:MSG<br/>(payload 携带落库 id + clientId)
    MQ->>FC: 广播投递(BROADCASTING)<br/>同组所有节点实例都收到同一份
    FC->>R: 推送给本节点该群所有在线会话
    Note over R: 按 id 渲染,替换本地乐观占位(clientId 匹配)
    Note over C,R: 离线用户:消息已落库<br/>上线后经历史拉取兜底
```

链路要点:

- **削峰解耦**:发送线程仅发消息到 MQ 就返回响应给客户端,不阻塞等待 DB 写入;由 `GROUP_CHAT` 消费者幂等落库,削平写入峰值。
- **两阶段投递**:第一阶段(`GROUP_CHAT`):消息持久化到 MySQL,幂等检查(依赖前端 `clientId + groupId` 唯一键),重发/重复消费不脏写;第二阶段(`GROUP_FANOUT`):将落库完成的消息(含自增 id)广播投递,同组所有节点都收到一份,本地直接推送给在线成员。
- **幂等兜底**:重复消费由 `clientId + groupId` 唯一索引去重:已存在就复用已有记录再扩散一次,不会插入两条重复消息。
- **乐观渲染**:前端发送成功后在对话列表乐观插入占位,服务端落地并广播后客户端按 `clientId` 匹配,替换占位为真实 id,保证一致。
- **离线兜底**:离线用户上线后拉取历史消息(以对话最后一条 id 或时间为锚点),自动补全离线期间未读消息。
- **频道化扇出**:`GROUP_FANOUT` 由 `GroupChatFanoutConsumer` 投递到 `WorldFanoutEngine` 的 `group:{id}` 频道,只遍历该群连接;worker 异步写 socket,慢客户端丢弃/关闭,不在 MQ 消费线程直接写 socket。

### 5.5 多频道扇出引擎

世界频道 / 群聊 / 直播 / 临时聊天室共用 `WorldFanoutEngine`:

- **频道隔离**:`world`、`group:{id}`、`live:{roomId}`、`lts:lobby`、`lts:room:{name}`;一条消息只投递给订阅该频道的连接,不会串到其他房间。
- **每连接有界队列**:`SessionSink` 使用 `ArrayBlockingQueue`(默认 64);满时丢最旧消息,连续丢弃达到 `max-drops-before-close`(默认 500)后异步关闭慢客户端。
- **分片 + worker**:连接按 `sessionId` 哈希分片(默认 16),每分片一个 dispatcher;固定数量虚拟线程 worker(默认 128)从 `readyQueue` 取 sink,`drainBatch(32)` 后让出,保证公平。
- **不阻塞上游**:MQ 消费者 / Redis 订阅线程 / WS 广播线程只做非阻塞 `offer`,真正 `sendMessage` 由 fanout worker 执行。
- **跨节点**:世界频道走 Redis `websocket:cross-node:world_chat`;群聊走 RocketMQ `GROUP_FANOUT` BROADCASTING;直播 / 房间按节点路由。
- **参数**:`ws.world.outbound-queue-capacity`、`ws.world.max-drops-before-close`、`ws.world.fanout-workers`、`ws.world.fanout-shards`。
- **容量边界**:高扇出场景需要拆频道、增加 worker/分片和多节点;具体数据见压测报告。

### 5.6 SFU 直播链路

直播采用 **SFU(Selective Forwarding Unit)中继架构**:浏览器与 `im-business` 之间是 WebSocket 信令,媒体流则经 `sfu-server`(mediasoup)中继;`im-business` 与 `sfu-server` 之间通过内部 WebSocket 长连接承载"请求-响应"媒体信令与"事件"推送。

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

链路要点:

- **信令中转**:浏览器发出的 `sfu_*` 媒体信令(如 `sfu_get_router_rtp_capabilities`)由 `LiveStreamHandler` 原样透传给 `SfuInternalClient` 的内部长连接,应答按 `requestId` 匹配后回传浏览器(`sfu_response`);`sfu-server` 侧 `new_producer`、`stream_ended` 等事件经 `SfuEventConsumer` 回调后以 `sfu_event` 推回房间内对应会话。
- **分层推流**:主播以 **simulcast** 推三路编码(`r0/r1/r2`),源为 1080p 时依次对应 480P / 720P / 1080P;各层码率上限由开播前设定的「推流码率」按比例派生,**开播后一次锁定、不提供调整入口**(主播端控制栏只保留麦克风 / 摄像头)。
- **观众选层**:观众端顶栏提供 `自动 / 1080P / 720P / 480P` 挡位,切换时下发 `sfu_set_preferred_layers`,由 `sfu-server` 调用 `consumer.setPreferredLayers()` 并立即请求关键帧,避免等下一个 I 帧造成短暂花屏。该值是**码率上限而非硬锁**——弱网时 mediasoup 仍会自动降到更低层;「自动」即设为最高层(与不指定首选层时的默认行为等价,且仅在主播确实推了多层时才展示选择器)。
- **媒体中继**:主播经 `Producer` 推流到房间 Router,每个观众各自建立 `Consumer` 拉流并独立选层,SFU 只做转发不做混流,支持低延迟多人互动。
- **生命周期**:房间元数据以 Redis 为权威(主播心跳续期,断线 5s 后可重连);主播结束直播调用 `close_room` 销毁该房间全部媒体链路并删除 Redis 元数据,观众离开调用 `leave_room` 清理其 `transport / producer / consumer`。

### 5.7 语音通话链路

语音通话采用 **P2P 架构**:WebSocket 仅负责 SDP / ICE 信令转发,一旦协商完成,媒体流在通话双方之间点对点直连,**服务器不中转任何音视频数据**。

```mermaid
sequenceDiagram
    participant A as 主叫方(浏览器 / Electron)
    participant G as im-gateway :8443
    participant S as im-business :8080<br/>VoiceChatHandler
    participant B as 被叫方(浏览器 / Electron)

    A->>G: WSS 连接 /wss/voice-chat(认证)
    B->>G: WSS 连接 /wss/voice-chat(认证)
    A->>S: call_request { target, offer(SDP) }
    Note over S: 被叫在线?空闲?<br/>登记通话对 → RINGING(40s 超时)
    S->>B: call_request { from, offer }
    B->>S: call_response { accepted: true, answer(SDP) }
    S->>A: call_response { from, answer }
    Note over A,B: SDP 协商完成 → ESTABLISHED(通话建立)
    loop ICE 候选交换(双向)
        A->>S: ice_candidate
        S->>B: ice_candidate
        B->>S: ice_candidate
        S->>A: ice_candidate
    end
    Note over A,B: 媒体流经由 P2P 直连完成传输<br/>DTLS/SRTP 加密,服务器不中转任何媒体数据
    A->>S: end_call / reject_call
    S->>B: end_call / call_rejected(清理通话状态)
    Note over G,S: 离线 → user_offline<br/>忙线 → user_busy<br/>40s 未接 → no_response / call_timeout
```

链路要点:

- **信令转发**:`call_request`(带 offer)由主叫发出,`im-business` 校验被叫在线且空闲后转发;被叫回 `call_response`(带 answer)后会话置为 `ESTABLISHED`;`ice_candidate` 双向透传完成 NAT 穿透。
- **媒体直连**:协商完成后双方建立 UDP 点对点媒体流(DTLS/SRTP 加密),不占用服务器带宽,支持多人语音房间时各自点对点。
- **跨节点**:多实例部署下信令经 Redis 发布订阅(channel `voice_chat`)跨节点送达,`sendMessage` 本地直发 + 发布双重投递,任意节点持有对方会话均可路由。
- **兜底**:被叫离线 / 忙线 / 40 秒未接听分别返回 `user_offline` / `user_busy` / `no_response`,任一方断开连接时服务端自动向对端推送 `end_call` 并清理通话状态。

### 5.8 敏感词过滤(Aho-Corasick 多模式匹配)

内容合规采用 **Aho-Corasick 多模式匹配算法(AC 自动机)**,在**后端各文本消息通道统一过滤**

```mermaid
flowchart LR
    subgraph IN["输入"]
        T["原始消息文本"]
        W["敏感词表"]
    end
    subgraph B["构建(离线/启动时)"]
        N1["① 敏感词构建 Trie(树)"]
        N2["② BFS 构造 fail 失配指针"]
    end
    subgraph M["匹配(在线单趟扫描)"]
        N3["按字符逐位扫描文本"]
        N4["失配则沿 fail 链回退"]
        N5["命中词 → 等长 '*'(mask 回填)"]
    end
    OUT["过滤后文本"]
    T --> N1
    W --> N1
    N1 --> N2
    N2 --> N3
    N3 --> N4
    N4 --> N3
    N4 --> N5
    N5 --> OUT
```

链路要点:

- **工作原理**:先把全部敏感词构建成一棵 Trie(前缀树),再通过 BFS 为每个节点补上 fail 指针;匹配时单次从左到右扫描文本,当前字符匹配失败就沿 fail 链回退,无需回退已扫描的字符,即可命中全部敏感词。
- **复杂度**:建表 O(词库总字符数);每次匹配 **O(n + m)**(n=文本长度,m=命中词总数),远优于对每个敏感词逐一子串匹配的 O(n · k)(k=词数)。词库规模越大收益越明显。
- **中文友好**:Trie 按**字符级**匹配,天然适配中文,无需分词;`AhoCorasickFilter` 用 `HashMap` 存储子边,一个 Char 即一个节点。
- **重叠/嵌套取舍**:命中整体按 mask 回填为等长 `*`,重叠优先覆盖最长词,避免打码后二次产生可读内容;`fail` 链上继承词尾标记,保证嵌套词不漏。
- **过滤时机**:每条文本消息在后端入口处打码后再落库 / 转发 / 广播

---

## 六、数据库设计

数据库为 MySQL 8.0,库名 `im`,建表脚本见 [`数据库表文件/im.sql`](数据库表文件/im.sql)。

> 说明:所有表统一使用 **InnoDB** 引擎与 **utf8mb4_0900_ai_ci** 字符集,**禁止任何物理外键**,核心表之间采用逻辑外键 + 应用层校验,方便 IM 高频写入场景;索引覆盖了高频查询路径的复合索引,尽量避免全表扫描

### 6.1 ER 图(核心表)

```mermaid
erDiagram
    users ||--o{ user_contacts : "好友关系(username)"
    users ||--o{ friend_requests : "好友申请(from/to)"
    users ||--o{ private_messages : "私聊(sender_id)"
    users ||--o{ private_messages : "私聊(receiver_id)"
    users ||--o{ ql : "创建群(owner)"
    ql ||--o{ chatql : "群消息(group_id)"
    users ||--o{ sq : "入群申请(applicant)"
    ql ||--o{ sq : "入群申请(group_id)"
    users ||--o{ pyq_posts : "发帖(user_id)"
    pyq_posts ||--o{ post_comments : "帖子评论(post_id)"
    users ||--o{ bwl_memo : "备忘录(username)"
    users ||--o{ rc_schedule : "日程(user_id)"
    users ||--o{ hy_file_transfer : "收发文件(sender/receiver)"
    users ||--o{ user_feedback : "反馈(username)"
    users ||--o{ user_report : "举报(reporter/reported)"
    users ||--o{ sq_videos : "上传视频(uploader)"
    users ||--o{ tz : "发帖(username)"
    users o|--o| ec_users : "EC社区绑定(eim_user_id)"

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
        tinyint is_read
        varchar tp "消息类型"
        datetime sent_time
        varchar client_id "幂等键"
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
    pyq_posts {
        bigint id PK
        bigint user_id
        varchar username
        varchar avatar
        text content
        text images
        int likes
        text comments
    }
    post_comments {
        bigint id PK
        bigint post_id
        varchar username
        varchar avatar
        text content
        datetime create_time
    }
    bwl_memo {
        bigint id PK
        varchar username
        varchar content
        varchar audio_path
    }
    rc_schedule {
        bigint id PK
        varchar user_id
        varchar content
        int priority
        datetime schedule_time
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
    sq_videos {
        bigint id PK
        varchar uploader_username
        varchar uploader_avatar
        varchar title
        varchar description
        varchar file_path
        varchar file_type
        int view_count
        int like_count
    }
    tz {
        bigint id PK
        varchar username
        varchar title
        text content
        enum category "BOOK / DESIGN / GAME / LIFE / TECH"
        int likes
    }
    ec_users {
        bigint id PK
        bigint eim_user_id
        varchar username UK
        varchar password
        varchar avatar
        varchar bio
    }
    ip_blacklist {
        bigint id PK
        varchar ip UK
        varchar remark "拉黑原因/备注"
        datetime created_at
    }
```

> **私聊表 Phase 2 变更**:`private_messages.id` 改为 Snowflake 生成(去掉 `AUTO_INCREMENT`),新增 `client_id`,唯一索引 `uk_private_sender_client(sender_id, client_id)`;`id` 超过 JS 安全整数范围,序列化时统一转字符串。`sent_time` 以 `yyyy-MM-dd HH:mm:ss` 字符串绑定,避免 `serverTimezone=UTC` 与 JPA 读取之间的 8 小时偏移。迁移脚本见 [`数据库表文件/migration_phase2_private_chat.sql`](数据库表文件/migration_phase2_private_chat.sql)。

---

## 七、目录结构

```text
EIM即时通讯平台/
├── Docker/                    # Docker 部署(一键启动全部组件)
│   ├── docker-compose.yml     #   Compose 编排
│   ├── .env.example           #   环境变量模板(密钥等,复制为 .env)
│   ├── deploy/
│   │   ├── nacos-init.sh      #   Nacos 初始化:建命名空间 cyanranye 并发布配置
│   │   ├── nacos-config/      #   容器化服务配置(im / im-auth / im-gateway)
│   │   └── rocketmq/          #   RocketMQ broker.conf 容器化配置
├── im/                        # Java 后端(Spring Cloud Alibaba 微服务)
│   ├── im-common/             #   公共模块(统一响应、日志)
│   ├── im-auth/               #   令牌签发服务(:8081,签发/刷新/密钥托管,Dockerfile 多阶段构建)
│   ├── im-business/           #   业务核心(:8080, REST + WebSocket,扇出引擎,私聊异步持久化)
│   ├── im-gateway/            #   网关(:8443, Spring Cloud Gateway,Dockerfile 多阶段构建)
├── im-frontend/               # Web 前端(Vue 3 + Vite,含 Dockerfile + nginx.conf)
│   └── src/
│       ├── views/             #   页面(40+)
│       ├── components/        #   公共组件
│       ├── stores/            #   Pinia 状态
│       ├── router/            #   路由
│       ├── js/                #   加密、Token、IP、录制、远程控制等
│       └── cdn-js/            #   STOMP / WebRTC / SweetAlert 等本地化依赖
├── electron/                  # Electron 桌面端
│   ├── main.js                #   主进程(窗口、托盘、IPC、屏幕/音频捕获)
│   ├── preload.js             #   预加载脚本(安全暴露 IPC)
│   └── input-simulator.js     #   键鼠输入模拟
├── app/                       # Android 手机端 App(Kotlin + WebView 套壳)
│   ├── app/src/main/java/com/im/eimapp/
│   │   ├── MainActivity.kt    #   入口 Activity(WebView 容器、权限申请、返回键)
│   │   ├── config/AppConfig.kt#   加载地址(开发/生产域名、超时、重试)
│   │   ├── web/               #   LifecycleBridge 生命周期桥、EimChromeClient prompt 桥、
│   │   │                      #   EimWebViewClient、PermissionRegistry、WebViewFactory
│   │   ├── net/ util/         #   自签证书信任、网络探测等工具
│   │   └── res/ AndroidManifest.xml  #   UI 资源 / 原生权限声明
│   └── build.gradle.kts       #   gradle 编译配置(minSdk 28 / targetSdk 36)
├── sfu-server/                #   SFU服务器(:3350，含 Dockerfile)
├── 数据库表文件/
│   ├── im.sql                 #   MySQL 建表脚本
│   └── migration_phase2_private_chat.sql  #   私聊 Phase 2 迁移(id → Snowflake、client_id)
├── 压测报告.md     #   单机连接/私聊/世界频道压测报告
└── nacos配置.md               #   各服务 Nacos 配置参考
```

---

## 八、Docker 一键部署

> 平台提供一套完整的 **Docker Compose 编排**,一条命令即可拉起**基础设施(MySQL / Redis / Nacos / RocketMQ)+ 后端微服务 + SFU 流媒体 + Web 前端**,无需手工安装中间件、建库导表或发布 Nacos 配置。镜像均由项目内置 Dockerfile **多阶段本地构建**。

### 8.1 部署文件说明

| 文件 | 说明 |
| --- | --- |
| `Docker/docker-compose.yml` | Compose 编排(基础设施 + 微服务 + SFU + 前端) |
| `Docker/.env.example` | 环境变量模板,部署前复制为 `.env` 并填写密钥 |
| `Docker/deploy/nacos-init.sh` | Nacos 初始化脚本:自动创建命名空间 `cyanranye` 并发布三份配置 |
| `Docker/deploy/nacos-config/*.yml` | 容器化服务配置(`im.yml` / `im-auth.yml` / `im-gateway.yml`) |
| `Docker/deploy/rocketmq/broker.conf` | RocketMQ Broker 容器化配置(服务名互访、Topic 自动创建) |

### 8.2 前置要求

| 组件 | 说明 |
| --- | --- |
| Docker Engine | 20.10+(含 Compose v2 插件) |
| 内存 | 建议 6G+ 以上(Java 微服务 ×3 + 中间件 ×4) |

**端口占用**:

| 端口 | 用途 |
| --- | --- |
| 80 | 前端页面(Nginx) |
| 8443 | 应用网关 |
| 3306 / 6379 | MySQL / Redis |
| 8848 / 9848 | Nacos |
| 9876 | RocketMQ NameServer |
| 10909/10911/10912 | RocketMQ Broker |
| 3350 | SFU 信令 |
| 40000-49999/UDP | SFU 媒体流(直播) |

### 8.3 一键启动

```bash
# 1. 进入部署目录
cd Docker

# 2. 生成 .env 并填写密钥(必填: JWT_SECRET / INTERNAL_SECRET / RSA_PRIVATE_KEY)
cp .env.example .env

# 3. 构建镜像并启动全部容器(首次构建较慢,后端走 Maven 多阶段缓存)
docker compose up -d --build

# 4. 查看状态 / 日志
docker compose ps
docker compose logs -f
```

> 首次启动:MySQL 容器会在**首次建库时自动导入 `数据库表文件/im.sql`**;`nacos-init` 容器会在 Nacos 就绪后自动创建命名空间 `cyanranye` 并发布 `im` / `im-auth` / `im-gateway` 三份配置,整体就绪需等待数分钟。

### 8.4 访问入口

| 入口 | 地址 | 说明 |
| --- | --- | --- |
| Web 前端 | `http://宿主机IP/` | Vue3 构建产物 + Nginx |
| 应用网关 | `https://宿主机IP:8443` | 自签证书,浏览器需手动信任 |
| Nacos 控制台 | `http://宿主机IP:8848/nacos` | 建议仅内网/本机使用 |

### 8.5 密钥要点(`.env`)

| 变量 | 建议生成方式 |
| --- | --- |
| `JWT_SECRET` | `openssl rand -base64 64`;`im-auth` / `im-business` / `im-gateway` 共用同一值 |
| `INTERNAL_SECRET` | `openssl rand -hex 32` |
| `RSA_PRIVATE_KEY` | 生成 RSA 2048 后转单行 PKCS#8 Base64(见 `.env.example` 注释) |

可选:`MAIL_USERNAME` / `MAIL_PASSWORD`(163 SMTP)、`AI_API_KEY`(AI 对话)、`BAIDU_AK`(位置共享)、`SFU_ANNOUNCED_IP`(局域网演示填宿主机 IP,见下)。

### 8.6 注意事项

- **直播/语音可用性**:浏览器会直连 `SFU_ANNOUNCED_IP` 的 UDP 40000-49999 端口接收媒体流——仅本机演示填 `127.0.0.1`,局域网需填宿主机局域网 IP(如 `192.168.1.100`)。
- **8443 固定暴露**:前端部分 JS 的 WebSocket / 资源地址硬编码为 `主机名:8443`,因此网关 8443 端口必须对外暴露。
- **修改配置**:业务配置全部托管在 Nacos(命名空间 `cyanranye`),由 `nacos-init` 自动发布;需改配置时直接修改 `Docker/deploy/nacos-config/*.yml`,再重建 `nacos-init` 容器生效。
- **RocketMQ 换镜像版本**:`docker-compose.yml` 中 broker.conf 的挂载路径带版本号(`rocketmq-5.3.1/conf/`),升级镜像 tag 时需同步修改挂载路径。
- **停止 / 清理**:

  ```bash
  docker compose down          # 停止并移除容器(数据卷保留)
  docker compose down -v       # 连数据卷一并删除(慎用,清空所有数据)
  ```

---

## 九、快速开始

> 若希望**一条命令拉起全部组件**,可直接使用 [第八章 Docker 一键部署](#八docker-一键部署),跳过本节的中间件手工初始化。本节为手动源码部署方式。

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

### 9.2 初始化基础设施

1. 启动 MySQL,创建数据库并导入脚本:

   ```bash
   mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS im DEFAULT CHARSET utf8mb4;"
   mysql -uroot -p im < 数据库表文件/im.sql
   ```

2. 启动 Redis(默认 6379)。

3. 启动 RocketMQ 的 NameServer(9876)与 Broker。

4. 启动 Nacos(8848),按 [`nacos配置.md`](nacos配置.md) 创建以下配置(服务名即 dataId 前缀):

   | dataId | 服务 |
   | --- | --- |
   | `im-gateway.yml` | 网关(8443) |
   | `im-auth.yml` | 令牌签发(8081) |
   | `im.yml` | 业务核心(8080) |

   > `im-gateway.yml` 与 `im.yml` 需配置 `jwt.secret-key`,且与 `im-auth.yml` 的值完全一致(对应环境变量 `JWT_SECRET`)。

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
mvn spring-boot:run -pl im-auth
mvn spring-boot:run -pl im-business
mvn spring-boot:run -pl im-gateway
```

> 已有数据库从旧版本升级时,先执行 [`数据库表文件/migration_phase2_private_chat.sql`](数据库表文件/migration_phase2_private_chat.sql);全新部署直接导入 `im.sql` 即可。

验证:
- SFU 服务:`http://localhost:3350`(mediasoup HTTP API)
- 网关健康检查:`https://localhost:8443/...(白名单接口)`
- 服务注册:Nacos 控制台 → 服务列表应出现 `im-auth`、`im`、`im-gateway`

### 9.4 启动前端(Web)

```bash
cd im-frontend
npm install
npm run dev
```

浏览器访问 `https://localhost:5173`(开发环境已启用 HTTPS 与代理)。

### 9.5 启动桌面端(Electron)

```bash
cd electron
npm install
npm run start          # 开发运行
npm run dist           # 打包 Windows 安装包(输出到 dist/)
```

### 9.6 启动 Android App(移动端)

Android 端原生命中 `app/` 目录构建出 APK 即可,无需单独跑前端。支持 *Android Studio* 直接打开 `app/` 工程或命令行构建:

```bash
cd app
# 构建 Debug APK(输出至 app/build/outputs/apk/ 下)
./gradlew assembleDebug
```

运行前配置加载地址([`AppConfig.kt`](app/app/src/main/java/com/im/eimapp/config/AppConfig.kt)):

- **开发调试**:`USE_PRODUCTION = false`,把 `DEV_SERVER_HOST` 指向运行 Vite 开发服务的**电脑局域网 IP**(先 `npm run dev` 启动前端),端口默认 `5173`,入口 `/app/login`。`ENABLE_WEBVIEW_DEBUG` 开启后可经 Chrome `chrome://inspect` 远程调试。
- **生产上线**:`USE_PRODUCTION = true`,页面由 Nginx 托管在 `PROD_HOST` 固定域名(生产默认走 HTTPS 与默认端口)。

> 启动时原生层会:加载超时(30s)/自动重试 → 失败展示错误页可手动重试;Android 11+ 已配置 `<queries>` 声明语音服务等系统能力;侧边栏「权限管理」页会经 `prompt` 桥申请**真实安卓运行时权限**(麦克风/摄像头/存储/位置/通知),并随生命周期桥同步授权状态;根层按物理返回键 = 退到后台保留进程。

---

## 十、配置说明

所有服务配置统一托管在 **Nacos 配置中心**,要点如下:

| 配置项 | 说明 |
| --- | --- |
| `jwt.secret-key` | JWT 签名与本地验签密钥(HS512,建议 64 字节 Base64 随机串);`im-auth`、`im-gateway`、`im-business` 三处必须完全一致 |
| `jwt.access-token-expiration` | accessToken 有效期,默认 1800000ms(30min) |
| `jwt.refresh-token-expiration` | refreshToken 有效期,默认 604800000ms(7d) |
| `auth.internal-secret` | 服务间内部密钥,用于 `im-business` 调用 `im-auth` 签发 Token |
| `rsa-key.private-key` | 服务端 RSA 私钥(解密前端 AES 密钥用),公钥经 `/api/crypto/publicKey` 下发 |
| `ai.api-key` | 火山方舟 API Key(AI 对话) |
| `baidu.ak` | 百度地图 AK(位置共享) |
| `verify-code.*` | 邮箱验证码:5min 过期、60s 重发间隔、单日上限 10 次 |
| `spring.mail.*` | 163 SMTP 邮件服务 |
| `rocketmq.name-server` | RocketMQ 地址,默认 `127.0.0.1:9876`;私聊使用 `PRIVATE_CHAT_PERSIST`,群聊使用 `GROUP_CHAT` / `GROUP_FANOUT` |
| `spring.data.redis.*` | Redis 地址与连接池;未读计数、`user → node` 路由、节点频道、IP 黑名单共用 |
| `spring.datasource.*` | MySQL 连接(HikariCP 连接池);URL 建议常开 `rewriteBatchedStatements=true` |
| `ws.world.*` | 扇出参数:`outbound-queue-capacity=64`、`max-drops-before-close=500`、`fanout-workers=128`、`fanout-shards=16` |
| `contact.cache.*` | 私聊好友关系 Caffeine 缓存:`max-size=200000`、`ttl-seconds=60` |
| `ws.max-text-buffer-size` / `ws.max-binary-buffer-size` | WS session buffer,默认 1MB;高连接场景建议 64KB / 128KB |
| `auth.service.url` | `im-auth` 地址,默认 `http://localhost:8081`;仅登录 / 刷新令牌时调用 |
| `im.sfu.url` | `sfu-server` 内部 WebSocket 地址,默认 `ws://127.0.0.1:3350` |

> **开源提示**:提交公开仓库前,请把 `nacos配置.md`、`.env`、Nacos 实际配置中的真实密钥(数据库密码、JWT / RSA / 内部密钥、邮箱 / AI / 地图 Key)全部替换为占位符;本 README 只保留占位示例,不要提交真实凭据。

---

## 十一、安全设计

1. **JWT 双 Token**:短效 accessToken(30min)+ 长效 refreshToken(7d),前端在剩余有效期不足 10min 时主动预刷新。
2. **接口负载加密**:请求体使用随机 AES 密钥加密,密钥再用 RSA 公钥加密传输,响应体同样 AES 加密返回,防止明文抓包。
3. **内部密钥防伪造**:网关在转发请求时主动剥离 `X-Internal-Secret` 头,仅允许 `im-auth` 与 `im-business` 服务间直连携带。
4. **网关本地验签 + 业务二次自验**:网关 `AuthGlobalFilter` 用共享 HS512 密钥在入口完成 HTTP / WebSocket 验签,通过后注入 `X-Username`;业务 `AuthHandshakeInterceptor`、文件与 AI 接口用同一密钥再本地自验一次,并核对 `X-Username`,任一步失败即 401 / 拒绝握手(fail-closed)。校验不产生网络调用,`im-auth` 只负责签发与密钥托管。
5. **敏感词过滤(后端全链路)**:基于 **Aho-Corasick 多模式匹配算法**构建敏感词过滤器,在**私聊、群聊、世界大厅、匿名匹配、临时聊天室**全部文本消息通道后端统一打码,保证前端可被绕过时仍具备兜底合规能力;前端保留反调试保护,IP 属地展示仅到省区粒度。
6. **密码安全**:密码使用 BCrypt 散列存储。
7. **网关 IP 黑名单(Redis 驱动)**:黑名单由管理端在 `im-business` 维护,MySQL 持久化 + Redis 缓存(`ip:blacklist:{ip}`,键无 TTL);`im-gateway` 全局过滤器在认证之前对每个请求解析真实 IP,命中缓存键即返回 403。业务启动时按批(200 条)将库中 IP 灌入 Redis(已有键跳过),增删走接口即时写/删缓存、无需重启;网关兜底 fail-open,Redis 异常时放行保证可用性。
8. **WS 连接标识**:握手阶段记录 `username`、`deviceId`(`did`)、客户端真实 IP;业务侧按 `sessionId` 登记每条真实连接,支持同一账号多连接识别与后续顶号治理。

---

## 十二、常见问题

| 问题 | 排查建议 |
| --- | --- |
| 前端 401 | 确认 `im-gateway`、`im-business` 已配置 `jwt.secret-key` 且与 `im-auth` 的 `JWT_SECRET` 完全一致;检查 Token 是否过期 |
| WebSocket 连不上 | 确认 `im-business` 已启动、网关 `wss` 路由与 `vite.config.js` 中 `VITE_WSS_TARGET` 一致 |
| 消息无法跨端送达 | 确认 RocketMQ NameServer 可达,且 `PRIVATE_CHAT_PERSIST` / `GROUP_CHAT` / `GROUP_FANOUT` 的消费者组正常 |
| 启动即退出 | 检查 Nacos 配置是否齐全、MySQL / Redis / RocketMQ 是否就绪(`RocketMQStartupChecker` 会做启动检查) |
| 上传文件失败 | 检查 `file.upload-dir` 目录权限与 `spring.servlet.multipart.max-file-size` |
| 私聊时间整体偏移 8 小时 | 检查 JDBC URL 的 `serverTimezone`;`sent_time` 已按字符串绑定,若仍偏移,确认是否走了旧的 `Timestamp` 写入路径 |
| 撤回后对方仍能看到原消息 | 确认撤回事件 `messageId` 已字符串化(Snowflake 防 JS 丢精度),且前端维护了 `recalledMessageIds`;未落库的撤回要写 pending recall |
| 未读红点清不掉 | 确认调用了 `POST /api/v1/private-messages/mark-all-read`,并检查 Redis `im:unread:*` 是否已清理 |
| 高连接数下 OOM | 把 `ws.max-text-buffer-size` / `ws.max-binary-buffer-size` 从 1MB 降到 64KB / 128KB,并确认堆大小 |
| 世界频道消息延迟高/丢失 | 检查 `ws.world.fanout-workers` / `fanout-shards` / 队列丢弃日志;大频道需要拆房间或多节点 |

---
