# im-gateway（网关配置）
```yaml
server:
  port: 8444
  address: "127.0.0.1"
  ssl:
    enabled: false
    enabled-protocols: TLSv1.3,TLSv1.2
    ciphers: >-
      TLS_AES_256_GCM_SHA384,
      TLS_AES_128_GCM_SHA256,
      TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
      TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384,
      TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
      TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256,
      TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256,
      TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256
    key-store-type: PKCS12
    key-store: classpath:cert/keystore.p12
    key-store-password: xxxxxxxx
    key-alias: xxxxxxx
# JWT 本地验签密钥(必须与 im-auth 的 jwt.secret-key 完全一致,HS512)
jwt:
  secret-key: xxxxxxxx
# Redis配置（IP黑名单缓存）
spring:
  data:
    redis:
      host: localhost              # 与业务层保持同一 Redis 实例
      port: 6379                   # Redis服务器端口
      password:
      database: 0                  # 数据库索引，须与 im-business 一致
      timeout: 5000ms              # 命令执行超时
  # Sentinel 限流/降级规则 → Nacos 动态下发(规则内容见下方两个 DataId)
  # 注意: Sentinel 数据源是独立的 Nacos 客户端,不会继承 spring.cloud.nacos 的凭据;
  #       Nacos 开启鉴权时必须显式提供 username/password,否则报 403 user not found!
  cloud:
    sentinel:
      datasource:
        gw-flow:                   # 网关路由维度限流规则(im-gateway-flow-rules.json)
          nacos:
            server-addr: 127.0.0.1:8848
            username: nacos
            password: xxxxxxxx
            namespace: cyanranye
            group-id: DEFAULT_GROUP
            data-id: im-gateway-flow-rules.json
            # custom: 走下方 converter-class 指定的转换器;用 json 会套用内置转换器(产出 List)而抛 ClassCastException
            data-type: custom
            rule-type: gw-flow
            converter-class: com.im.gateway.config.GatewayFlowRuleConverter
        degrade:                   # 熔断降级规则(im-gateway-degrade-rules.json)
          nacos:
            server-addr: 127.0.0.1:8848
            username: nacos
            password: xxxxxxxx
            namespace: cyanranye
            group-id: DEFAULT_GROUP
            data-id: im-gateway-degrade-rules.json
            data-type: json
            rule-type: degrade
# IP 黑名单本地缓存(网关侧独立一份,键前缀 gateway.* 与业务层 im.* 区分)
gateway:
  ip-blacklist:
    cache-ttl-seconds: 30             # 缓存刷新间隔(秒),黑名单变更最多延迟这么久在网关生效
    cache-max-size: 50000             # 本地缓存条目上限
    loader-threads: 8                 # 加载/刷新黑名单的线程数
  # refreshToken 入口闸门：无凭据 / 验签失败的刷新请求在网关就地拒绝，不转发到业务侧
  refresh-token-gate:
    enabled: true                     # 关掉后完全透传（仅排查问题时使用）
    per-minute: 600                   # 同一 IP 每分钟允许的刷新尝试次数（含非法凭据），<=0 不限
# 日志配置
logging:
  charset:
    console: UTF-8    # 控制台输出使用UTF-8编码，防止中文乱码
# 日志开关（改后重启模块生效；Spring Boot 的 springProperty 不支持 logback scan）
im:
  log:
    level: INFO               # TRACE < DEBUG < INFO < WARN < ERROR < OFF
    file-enabled: false       # false=仅控制台；true=额外写本地 los/im-gateway/
    root: los                 # 日志根目录，默认 los（各模块工作目录下）
    # 控制台「日志查询」页只在本进程里读文件：本地同时跑三个模块时，
    # 把三份配置的 root 都填同一个绝对路径（如 D:/EIM/logs），否则只能看到本模块的日志；
    # Docker 部署三容器共享 im-logs 卷，保持默认 los 即可
```
# im-gateway 限流规则（DataId: im-gateway-flow-rules.json / 命名空间 cyanranye / group DEFAULT_GROUP / type=json）
```json
[
  {
    "resource": "im-business",
    "count": 1200,
    "intervalSec": 1,
    "burst": 200
  },
  {
    "resource": "im-business",
    "count": 100,
    "intervalSec": 1,
    "burst": 50,
    "paramItem": {
      "parseStrategy": 2,
      "fieldName": "X-Username"
    }
  },
  {
    "resource": "login_route",
    "count": 300,
    "intervalSec": 1,
    "burst": 100
  },
  {
    "resource": "auth_route",
    "count": 200,
    "intervalSec": 1,
    "burst": 50
  },
  {
    "resource": "file_upload_route",
    "count": 30,
    "intervalSec": 1
  },
  {
    "resource": "file_download_route",
    "count": 30,
    "intervalSec": 1
  },
  {
    "resource": "ai_route",
    "count": 20,
    "intervalSec": 1
  },
  {
    "resource": "client_package_download_route",
    "count": 3,
    "intervalSec": 1
  }
]
```
> 规则按资源名（路由 ID）匹配，**JSON 数组顺序不影响生效结果**。
> 需注意：`im-business` 是兜底路由，只覆盖未被具体路由匹配的 `/api/**`；
> `login_route`、`auth_route`、`file_*`、`ai_route` 已在网关路由中提升优先级（order 1~7），
> 这些路由的限流/降级规则会独立生效。
> 按用户维度的规则依赖 `X-Username`：网关 Sentinel 过滤器 order=-1，晚于鉴权过滤器(-100)，
> 才能读到验签后注入的用户名；外部伪造的 `X-Username` 会被鉴权过滤器剥离。

# im-gateway 降级规则（DataId: im-gateway-degrade-rules.json / 命名空间 cyanranye / group DEFAULT_GROUP / type=json）
```json
[
  {
    "resource": "im-business",
    "grade": 0,
    "count": 500,
    "slowRatioThreshold": 0.5,
    "timeWindow": 10,
    "minRequestAmount": 20
  },
  {
    "resource": "im-business",
    "grade": 1,
    "count": 0.3,
    "timeWindow": 10,
    "minRequestAmount": 20
  },
  {
    "resource": "login_route",
    "grade": 0,
    "count": 600,
    "slowRatioThreshold": 0.5,
    "timeWindow": 10,
    "minRequestAmount": 20
  },
  {
    "resource": "auth_route",
    "grade": 1,
    "count": 0.5,
    "timeWindow": 10,
    "minRequestAmount": 10
  },
  {
    "resource": "file_upload_route",
    "grade": 2,
    "count": 5,
    "timeWindow": 10,
    "minRequestAmount": 5
  }
]
```
> `grade` 取值：`0`=慢调用比例（RT + slowRatioThreshold）、`1`=异常比例、`2`=异常数。
> Sentinel 1.8.9 仅支持 0/1/2

# im-auth（认证配置）
```yaml
server:
  port: 8081
jwt:
  secret-key: xxxxxxx
  access-token-expiration: 1800000
  refresh-token-expiration: 604800000
# 日志配置
logging:
  charset:
    console: UTF-8    # 控制台输出使用UTF-8编码，防止中文乱码
# 日志开关
im:
  log:
    level: INFO               # TRACE < DEBUG < INFO < WARN < ERROR < OFF
    file-enabled: false       # false=仅控制台；true=额外写本地 los/im-auth/
    root: los                 # 日志根目录，默认 los（各模块工作目录下）
    # 控制台「日志查询」页只在本进程里读文件：本地同时跑三个模块时，
    # 把三份配置的 root 都填同一个绝对路径（如 D:/EIM/logs），否则只能看到本模块的日志；
    # Docker 部署三容器共享 im-logs 卷，保持默认 los 即可
auth:
  internal-secret: xxxxxxxxxxx
```
# im（业务配置）
```yaml
server:
  port: 8080
  address: "127.0.0.1"
  # Nacos 注册为 localhost，网关可正常转发
spring:
  cloud:
    nacos:
      discovery:
        ip: 127.0.0.1
  application:
    name: im
  # 开启虚拟线程
  threads:
    virtual:
      enabled: true
  # SQL配置
  datasource:
    # rewriteBatchedStatements=true：让 JdbcTemplate.batchUpdate 的多条单行 INSERT 合并发送，
    # 私聊异步落库的关键参数；日常/生产都应保持 true，只有排查批量写入问题时才临时改 false 做对比。
    # 保持 useServerPrepStmts 默认 false，避免服务端预编译阻止批量改写。
    url: jdbc:mysql://localhost:3306/im?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC&rewriteBatchedStatements=true
    username: xxxxxxxxxx
    password: xxxxxxxxxx
    driver-class-name: com.mysql.cj.jdbc.Driver
    # HikariCP连接池
    hikari:
      connection-timeout: 30000  # 30秒连接获取超时
      maximum-pool-size: 100     # 最大连接数
      minimum-idle: 10           # 最小空闲连接数
      idle-timeout: 300000       # 5分钟空闲连接超时时间
      max-lifetime: 540000       # 9分钟连接的最大生命周期
  # 邮件配置
  mail:
    host: smtp.163.com
    port: 465
    username: xxxxxxxxx
    password: xxxxxxxxx
    protocol: smtp
    default-encoding: UTF-8
    properties:
      mail:
        smtp:
          auth: true
          ssl:
            enable: true
            socketFactory: javax.net.ssl.SSLSocketFactory
          timeout: 5000
          connectiontimeout: 5000
          writetimeout: 5000
  # Redis配置
  data:
    redis:
      enabled: true
      host: localhost              # Redis服务器地址
      port: 6379                   # Redis服务器端口
      password:
      database: 0                  # 数据库索引
      connect-timeout: 5000ms      # 连接超时
      timeout: 5000ms              # 命令执行超时
      lettuce:
        pool:
          max-active: 500          # 最大活跃连接数
          max-idle: 30             # 最大空闲连接
          min-idle: 20             # 最小空闲连接
          max-wait: 10000ms        # 最大等待时间
        shutdown-timeout: 20000ms  # 关闭超时时间
  # JPA配置
  jpa:
    hibernate:
      ddl-auto: none
    show-sql: false
    properties:
      hibernate:
        jdbc:
          time_zone: Asia/Shanghai
          # 批量写入：配合 datasource 的 rewriteBatchedStatements=true 生效。
          batch_size: 200
        # 同一事务内把同类 INSERT/UPDATE 排到一起，提升批量命中率
        order_inserts: true
        order_updates: true
        globally_quoted_identifiers: true
        dialect: org.hibernate.dialect.MySQLDialect
  servlet:
    # 上传文件配置
    multipart:
      max-file-size: 500MB # 最大文件大小
      max-request-size: 500MB # 最大请求大小
# 日志配置
logging:
  charset:
    console: UTF-8    # 控制台输出使用UTF-8编码，防止中文乱码
# 日志开关
im:
  log:
    level: INFO               # TRACE < DEBUG < INFO < WARN < ERROR < OFF
    file-enabled: false       # false=仅控制台；true=额外写本地 los/im-business/
    root: los                 # 日志根目录，默认 los（各模块工作目录下）
    # 控制台「日志查询」页只在本进程里读文件：本地同时跑三个模块时，
    # 把三份配置的 root 都填同一个绝对路径（如 D:/EIM/logs），否则只能看到本模块的日志；
    # Docker 部署三容器共享 im-logs 卷，保持默认 los 即可
# 文件上传总夹
file:
  upload-dir: uploads/
# 对象存储（S3 兼容：SeaweedFS / RustFS / MinIO 等）
# type=local: 继续使用 uploads/ 本地目录（默认，行为与改造前一致）
# type=s3:    写入对象存储；对外 URL 仍是 /uploads/**，由 im-business 从对象存储回源
# 启动时自动检查对象存储连接；连接失败会降级为本地存储，并在控制台打印当前生效的 type
# 容器化部署请使用 Docker/deploy/nacos-config/im.yml（endpoint 为 seaweedfs:8333）
# Nacos 中的 dataId 为 im（不带 .yml 后缀，对应 spring.config.import: nacos:im）
# 注意: access-key/secret-key 必须与 SeaweedFS 启动时的AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY 完全一致

storage:
  type: s3
  s3:
    endpoint: http://127.0.0.1:8333   # weed mini 默认 S3 端口；im-business 在 Docker 中时改为 http://host.docker.internal:8333
    access-key: xxxxxxxxx
    secret-key: xxxxxxxxx
    bucket: eim-uploads
    region: us-east-1
    path-style: true                  # 自建 S3 兼容存储使用 path-style
    auto-create-bucket: true          # 桶不存在时自动创建
# 百度地图AK配置
baidu:
  ak: xxxxxxxxxxxxx
# AI对话key配置
ai:
  api-key: xxxxxxxxxxxx
  timeout-seconds: 60                 # AI 流式调用超时(秒)
  # AI 角色信息本地缓存
  role:
    cache:
      max-size: 200                   # 最多缓存多少个角色
      ttl-seconds: 60                 # 缓存 TTL(秒)
  # AI 模型清单本地缓存
  model:
    cache:
      ttl-seconds: 60                 # 缓存 TTL(秒)
# 邮件验证码相关配置
verify-code:
  expire-seconds: 300                 # 验证码 5 分钟过期
  resend-interval-seconds: 60         # 同一邮箱 60 秒内不允许重发
  daily-limit: 10                     # 同一邮箱每天最多发 10 次
  length: 6                           # 验证码长度
# Auth服务地址
auth:
  service:
    url: http://localhost:8081
  # 内部服务共享密钥：调用 im-auth 签发 Token 时携带X-Internal-Secret 头
  internal-secret: xxxxxxxxxxxxx
# refreshToken HttpOnly Cookie 的 Secure 属性策略
# 取值: auto(默认,跟随请求协议;反代读 X-Forwarded-Proto) / true(始终加) / false(始终不加,仅内网 http 调试)
cookie:
  secure: auto
# JWT 本地验签密钥(必须与 im-auth 的 jwt.secret-key 完全一致,HS512)
jwt:
  secret-key: xxxxxxxx
# RocketMQ 配置
rocketmq:
  name-server: 127.0.0.1:9876
  producer:
    group: im-chat-producer # 生产者组名
    send-message-timeout: 3000 # 发送消息超时时间
    retry-times-when-send-failed: 2 # 发送失败重试次数
    retry-times-when-send-async-failed: 2 # 异步发送失败重试次数
  startup-check:
    enabled: true # 启动检查是否启用
    timeout-millis: 5000 # 启动检查超时时间    
im:
  # RTC 媒体面模式
  # native: 内网模式，自建 WebRTC
  # trtc:   公网模式，腾讯云 TRTC
  rtc:
    mode: native
    # TRTC 应用凭证（腾讯云控制台 > 应用管理），仅 trtc 模式生效
    sdk-app-id: xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx
    secret-key: xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx
    # userSig 有效期（秒）不要设太长
    sig-expire-seconds: 7200
    # 各场景的数字房间号基址（TRTC roomId 必须是 uint32，四个场景必须互不重叠）
    room-id-base:
      live: 100000000
      call: 200000000
      voiceroom: 300000000
      remote: 400000000
  # SFU 媒体服务地址（Node.js mediasoup 服务）
  # 必须与 sfu-server 的 SFU_INTERNAL_TOKEN（未设置时为内置默认值）完全相同，否则握手被拒。
  sfu:
    url: ws://127.0.0.1:3350
    token: eim-dev-sfu-token
  # 全局 Redis 启动清理开关（RedisCacheCleaner）：
  # true = 启动时清理在线状态/Token/扩列等本项目缓存（适合开发环境）
  # false = 不做任何启动清理（适合生产环境，避免滚动重启误清活跃数据）
  cache:
    clean-on-startup: true
  # 扩列
  expand:
    match:
      # 全局匹配池容量（所有业务节点共享）
      pool-capacity: 3000
      # 全局排队队列上限
      queue-capacity: 200
      # 池内最长等待时间（秒），超时直接退出匹配并关闭连接
      pool-max-wait-seconds: 300
      # 池人数连续不变多久后主动扫描（秒）
      idle-scan-seconds: 60
      # 单次贪心扫描最多配对多少对
      scan-max-pairs: 500
      # 匹配关系 TTL（秒），略长于前端 3 分钟聊天
      pair-ttl-seconds: 240
      # 连接存活标记 TTL 与超时清理周期（秒）
      alive-ttl-seconds: 90
      evict-interval-seconds: 10
      # 主动扫描分布式锁 TTL（秒）
      scan-lock-seconds: 15
  # MQ 发送反压：每个通道独立配额，在途消息达到上限立即快速失败
  # 许可数经验公式：目标 tps × 发送 p99(秒) × 2
  mq:
    backpressure:
      # 总开关，关闭后全量直通（仍采集指标），用于线上紧急降级
      enabled: true
      # 私聊落库：WS 线程 -> PRIVATE_CHAT_PERSIST
      private-persist:
        permits: 10000
        # WS 线程不得阻塞排队，必须为 0（立即拒绝）
        max-wait-millis: 0
      # 群聊落库：WS 线程 -> GROUP_CHAT
      group-persist:
        permits: 4000
        max-wait-millis: 0
      # 群扇出：消费线程 -> GROUP_FANOUT，可短暂等待以吸收瞬时突发
      group-fanout:
        permits: 6000
        max-wait-millis: 500
      # 消费 lag 背压
      # 各消费组的 lag 分档限流；采集失败一律放行（退化为只有在途闸门）
      lag:
        enabled: true
        # 采集间隔，同时是 lag 变化的最短感知周期
        interval-millis: 10000
        # 超过 soft 进入 SOFT 档（令牌桶限速），超过 hard 进入 HARD 档（全量拒收）
        # 按落库 12.8k 行/s 估算：50000 ≈ 4s 积压，200000 ≈ 16s 积压
        soft-threshold: 50000
        hard-threshold: 200000
        # SOFT 档每通道每秒准入上限；<=0 表示 SOFT 只做在途限制、不额外限速
        soft-admit-per-second: 3500
  # 滑动验证（服务端判卷的拼图滑块）：前端只采集拖动位移，缺口坐标签发与校验都在服务端
  captcha:
    # 总开关：false 时登录不再强制要求凭证（应急降级）
    enabled: true
    # 挑战有效期（秒）：缺口坐标只在此时间内有效，且校验一次立即作废
    challenge-ttl-seconds: 120
    # 免验证凭证有效期（天）：同一设备每次登录成功自动续期
    pass-ttl-days: 7
    # 允许的像素偏差
    tolerance-px: 6
    # 合理的最短拖动耗时（毫秒），低于该值视为脚本瞬移
    min-duration-ms: 90
    # 单 IP 每分钟最多签发多少个挑战，<=0 表示不限流
    max-challenges-per-minute: 20
    # 凭证签名密钥：留空则从 jwt.secret-key 派生（与用户 Token 密钥分离）
    secret-key:
    # 派生盐，改动等同换密钥，所有已签发凭证立即失效
    key-salt: eim-captcha-pass:cyan
# WebSocket 扇出参数
ws:
  # 单条消息上限 + 每连接预分配的缓冲区大小(字节)。
  max-text-buffer-size: 8192
  max-binary-buffer-size: 8192
  world:
    # 核心引擎:世界频道/群聊/临时聊天室/远程控屏
    # 每个连接的有界发送队列容量,满了丢最旧消息
    outbound-queue-capacity: 64
    # 连续丢弃达到该值后关闭慢客户端
    max-drops-before-close: 500
    # 扇出 worker 数量(虚拟线程)
    fanout-workers: 128
    # 连接分片数,把遍历连接入队的开销拆到多个线程
    fanout-shards: 16
  fanout:
    # 帧合批总开关(三个引擎共用)
    frame-batch-enabled: true
  live:
    # 直播专用引擎:队列更浅,允许丢弃迟到帧
    outbound-queue-capacity: 4
    max-drops-before-close: 200
    fanout-workers: 48
    fanout-shards: 8
  private:
    # 私聊专用引擎:1:1 投递,延迟敏感
    outbound-queue-capacity: 64
    max-drops-before-close: 500
    fanout-workers: 32
    fanout-shards: 8
# 直播弹幕洪峰控制(DanmakuBatcher) —— 飘屏通道,只有开启弹幕的观众订阅
live:
  danmaku:
    # 合批窗口(ms):窗口内的弹幕合并成一帧下发。
    flush-interval-ms: 50
    # 每房间每秒最多进入帧的弹幕条数;超出部分随机采样丢弃(主播消息不受此限)。
    max-msg-per-sec: 300
    # 单帧最多携带条数,兜底防止一帧过大
    max-per-frame: 20
    # 每房间缓冲硬上限,内存保护:超出直接丢弃,不进入合批
    max-buffered-per-window: 256
  # 直播间消息通道(ChatBatcher) —— 聊天列表用,房间内所有人(含主播)都订阅。
  chat:
    flush-interval-ms: 50
    max-msg-per-sec: 600
    max-per-frame: 40
    max-buffered-per-window: 512
# 私聊好友关系本地缓存(每条私聊消息热路径)
contact:
  cache:
    # 最多缓存多少条好友关系
    max-size: 200000
    # 好友关系缓存 TTL(秒),好友变更时会主动失效
    ttl-seconds: 60
# IP 黑名单本地缓存(登录/注册等热路径按 IP 查黑名单)
ip-blacklist:
  cache-ttl-seconds: 30               # 缓存刷新间隔(秒),黑名单变更延迟生效
  cache-max-size: 50000               # 本地缓存条目上限
  loader-threads: 8                   # 加载/刷新黑名单的线程数
# 敏感词词表对账间隔(毫秒),兜底漏收变更通知的场景
sensitive-word:
  reload-interval-ms: 300000
# 封禁到期自动解封的 cron
user-ban:
  expire-cron: "0 0 0 * * ?"
```