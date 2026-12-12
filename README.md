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
  <img src="https://img.shields.io/badge/Redis-8.x-DC382D?logo=redis&logoColor=white" alt="Redis">
  <img src="https://img.shields.io/badge/SeaweedFS-4.51-4B8BBE?logo=seaweedfs&logoColor=white" alt="SeaweedFS">
  <img src="https://img.shields.io/badge/Nginx-1.30-009639?logo=nginx&logoColor=white" alt="Nginx">
  <img src="https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white" alt="Docker">
  <img src="https://img.shields.io/badge/Vue-3.5-42B883?logo=vuedotjs&logoColor=white" alt="Vue">
  <img src="https://img.shields.io/badge/Vite-8-646CFF?logo=vite&logoColor=white" alt="Vite">
  <img src="https://img.shields.io/badge/TypeScript-7.0-3178C6?logo=typescript&logoColor=white" alt="TypeScript">
  <img src="https://img.shields.io/badge/Electron-45-47848F?logo=electron&logoColor=white" alt="Electron">
  <img src="https://img.shields.io/badge/Flutter-3.50.1-02569B?logo=flutter&logoColor=white" alt="Flutter">
</p>

<p align="center">
  基于 <b>Spring Cloud Alibaba 微服务 + Vue 3 + Electron + Flutter</b> 的即时通讯平台：私聊、群聊、密聊、世界大厅、广场社区、语音通话、实时直播与远程控屏，以及经火山方舟接入的 AI 对话与对话助手。仓库包含 Web 前端、Windows 桌面端与 Android 移动端，并提供安装包管理与 Docker Compose 部署
</p>

> 压测方法与实测数据见 [`WS压测报告.md`](压测数据报告/WS压测报告.md) / [`HTTP压测报告.md`](压测数据报告/HTTP压测报告.md)

---

## 目录

<table>
<tr><td valign="top" width="33%">

**入门**

- [功能总览](#一功能总览)
- [IP 属地合规](#二ip-属地合规)
- [效果展示](#三效果展示)
- [技术栈](#四技术栈)
- [快速开始](#十一快速开始)

</td><td valign="top" width="33%">

**架构设计**

- [系统架构](#五系统架构)
- [微服务模块](#六微服务模块)
- [核心流程设计](#七核心流程设计)
- [数据库设计](#八数据库设计)

</td><td valign="top" width="33%">

**部署与运维**

- [目录结构](#九目录结构)
- [Docker Compose 部署](#十docker-compose-部署)
- [配置说明](#十二配置说明)
- [安全设计](#十三安全设计)
- [常见问题](#十四常见问题)

</td></tr>
</table>

---

## 一、功能总览

### 1. 登录与账号安全

| 功能 | 说明 |
| --- | --- |
| 密码登录 | 账户号或邮箱加密码登录，服务端签发 accessToken 与 HttpOnly refreshToken |
| 邮箱验证码登录 | 六位验证码，5 分钟有效；同一邮箱 60 秒内不重复发送，每日发送次数受限 |
| 扫码登录 | APP端可扫码授予账号登录态给桌面端或者web端 |
| 异地登录提醒 | 登录成功后比较本次与上次登录城市，跨市时向账号绑定邮箱发送提醒邮件；每日最多 2 次，未绑定邮箱不发送 |
| 顶号登录 | 账号已在其他设备在线时展示确认弹窗，确认后使原设备会话下线并建立新会话 |
| 封禁校验 | 登录前校验账号封禁状态 |
| 登录图形验证码 | Web/桌面/App 登录前输入服务端生成的图片验证码；答案一次性校验 |
| 自动登录 | 桌面端在凭据有效时直接恢复会话，失败时在同一窗口回落到密码登录 |
| 多账号 | 桌面端保存多个账号，选择账号后进入对应会话 |

### 2. 即时通讯

| 功能 | 说明 |
| --- | --- |
| 私聊 | 文字 / 图片 / 语音 / 视频消息，含撤回、正在输入提示、未读计数 |
| 群聊 | 建群、入群审批、成员管理；消息批量落库后按群分组扇出 |
| 密聊 | 独立的一对一会话，入口为好友头像菜单与群成员头像菜单；消息只存活 30 秒，；接收模式为「不接收任何密聊 / 只接收好友 / 接收所有」，勿扰时拒绝发起 |
| 世界大厅 | 全局公开频道，纯实时转发，不保留历史 |
| 扩列 | 真实身份匹配，直接展示昵称与头像；支持随机 / 按地区匹配，3 分钟限时交流，结束后可查看资料并申请加好友 |
| 临时聊天室 | 实名进房，成员展示头像 / 昵称 / IP；支持房间密码与房主权限（踢人 / 改密 / 解散），消息只投递给房间内连接 |
| 敏感词过滤 | 全部文本通道在后端统一打码 |

### 3. 社交与内容

| 功能 | 说明 |
| --- | --- |
| 好友系统 | 申请、同意、拒绝、分组、备注 |
| 广场 | 任意用户发帖，正文配最多 9 张图片或一条语音；可见范围为公开 / 仅好友 / 私密；帖子与留言均展示 IP 属地 |

### 4. 实时音视频

| 功能 | 说明 |
| --- | --- |
| 语音通话 | 一对一通话，信令连接为账号级常驻，先拨先占；媒体面为 WebRTC P2P 直连或腾讯云 TRTC 中转 |
| 语音聊天室 | 多人语音房间，实名进房；自建形态为 mediasoup SFU 转发，TRTC 形态走腾讯云中转 |
| 视频直播 | 主播推流、观众观看；自建形态为 SFU simulcast 三层推流，观众按带宽选层；弹幕与直播间消息分通道投递，弹幕从右向左飘屏、可按用户关闭 |
| 位置共享 | 实时位置共享，接百度地图 |
| 远程控屏 | 屏幕画面公网走 TRTC 基础音视频通道、内网走 WebRTC P2P；键鼠输入公网走自建 WSS、内网走 DataChannel |
| 屏幕录制 | 浏览器 / Electron 端录制屏幕与系统音频 |

### 5. 效率工具

| 功能 | 说明 |
| --- | --- |
| 文件传输 | 服务端中转的 ZIP 文件收发 |
| AI 对话 | SSE 流式多模型对话，模型清单由 `ai_model` 表驱动 |
| 对话小助手 | 取最近 N 条私聊记录生成可直接发送的回复建议，只产出文本，不代发 |
| 群聊助手 | 把群聊压缩为「发生了什么 / 需要你回应 / 决定与待办」，不参与发言 |
| 群聊小悠 | 群主开启后常驻群内，任一成员可召唤；取最近 30 条群消息生成一句回复，按普通群消息落库并扇出 |

### 6. 客户端与分发

| 功能 | 说明 |
| --- | --- |
| Web 端 | Vue 3 单页应用，覆盖全部业务功能；未登录访客进入官网首页，页面展示平台能力与客户端下载入口 |
| Windows 桌面端 | Electron 应用，支持多窗口、托盘、开机自启、系统音频采集、屏幕捕获、内容保护与下载管理 |
| Android 移动端 | Flutter 应用，覆盖私聊、群聊、世界大厅、广场、通讯录、语音通话、位置共享、AI 助手、勿扰与资料维护 |
| 官网首页 | 按平台展示 PC 与 APP 最新版本号、文件大小与下载地址，数据来自 `client_package` 表 |
| 安装包管理 | 控制台维护 PC / APP 两个渠道的安装包；文件保存在对象存储 `exe/{版本}/` 与 `apk/{版本}/`，删除版本时同步删除对象 |
| 版本比对 | 客户端按当前版本与渠道请求 `/api/client-package/update/check`，服务端按数字段比较版本号并返回最新版本信息 |

### 7. 平台运营

| 功能 | 说明 |
| --- | --- |
| 用户体系 | 账户注册、个人资料、等级头衔 |
| 举报 | 举报列表检索与处理：通过时填写处罚说明与封禁到期时间，驳回时填写驳回理由，均记录审批人 |
| 管理控制台 | 16 个功能页：管理员管理、菜单管理、权限配置、服务监控、数据统计、用户管理、举报处理、IP 黑名单、敏感词管理、AI 角色、AI 模型、OSS 文件管理、群聊管理、广场管理、公告管理、安装包管理 |
| 控制台权限 | 侧边栏由当前管理员可见的菜单渲染：超管为全量，普通管理员为授权交集；菜单、管理员、授权三页标记为仅超管可见；登录后默认落在服务监控，无该页权限时落到第一个可见菜单 |
| 用户管理 | 账号检索、字段排序与分页，新增、编辑、删除用户 |
| 群聊管理 | 全平台群组分页检索；查看群资料、成员与历史消息；删除单条群消息、清空群消息；解散群时可选择是否保留消息，成员、入群申请与群消息分批清理 |
| 广场管理 | 全可见性帖子分页检索，支持关键词搜索与公开 / 仅好友 / 私密筛选；查看帖子详情与留言；删除帖子时级联删除其留言，并清理对象存储中的图片与语音 |
| 公告管理 | 平台公告的分页检索、发布、编辑与删除；用户在「广场 - 公告」中分页查看，按发布时间倒序排列 |
| IP 黑名单 | Nginx 静态 deny 与应用层动态封禁 |
| 敏感词 | 词库维护，命中后由后端统一打码 |
| AI 角色与模型 | 维护角色提示词与 `ai_model` 模型清单，模型清单驱动前端可选模型 |
| 服务监控 | CPU / 内存 / 磁盘 / JVM 堆 / GC 与各 WebSocket 通道连接数 |

---

## 二、IP 属地合规

IP 属地功能按《中华人民共和国个人信息保护法》的最小必要、目的限定、最短保存期限原则，以及《中华人民共和国网络安全法》第二十一条关于网络日志留存的要求设计。属地数据用于内容来源标识、账号安全提示与安全审计，不用于广告投放与用户画像。

### 2.1 展示粒度

| 场景 | 展示内容 | 可见范围 |
| --- | --- | --- |
| 广场帖子、留言 | 省级属地 | 内容可见范围内的用户 |
| 私聊、群聊、世界大厅、扩列 | 省级属地 | 会话参与者 |
| 个人资料、管理后台 | 省级属地 | 本人、授权管理员 |
| 异地登录提醒邮件 | 本次与上次登录的省、市、时间、设备类型 | 账号绑定邮箱 |
| 登录城市比对 | 省与市比较键 | 仅服务端内部 |

公开内容、聊天消息与资料页的属地字段只保留省级字符串。城市、区县、街道、经纬度与完整 IP 不出现在公开内容、聊天消息与属地相关的接口响应中。

### 2.2 数据最小化

- 属地解析在请求处理期间完成，原始 IP 只作为离线库查询入参
- 广场帖子与留言只写入 `ip_region` 省级字符串，不写入原始 IP
- 聊天消息的属地字段由服务端按省级解析并随消息返回，不写入原始 IP
- `user:ipregion:{username}` 只保存省级字符串
- `user:lastlogin:{username}` 只保存国家、省、市比较键、展示名称与登录时间，不保存原始 IP
- 异地登录提醒邮件不包含 IP 地址
- 属地相关的业务接口不返回原始 IP，客户端提交的属地字段不生效

### 2.3 存储位置与保留期限

| 数据 | 位置 | 保留期限 | 内容 |
| --- | --- | --- | --- |
| 广场帖子、留言属地 | MySQL `plaza_post.ip_region`、`plaza_comment.ip_region` | 与内容记录一致 | 省级字符串 |
| 账号属地缓存 | Redis `user:ipregion:{username}` | 30 天 | 省级字符串 |
| 异地登录快照 | Redis `user:lastlogin:{username}` | 5 天 | 国家、省、市、时间 |
| 异地登录提醒额度 | Redis `login:alert:daily:{username}:{date}` | 1 天 | 计数 |
| 安全审计日志 | 服务端日志 | 按《网络安全法》要求留存 | 安全事件与必要网络信息 |

Redis 中的登录快照与提醒额度按上表期限过期。服务启动时清理 `login:alert:daily:` 前缀的额度键，不删除 `user:lastlogin:` 登录快照。

### 2.4 出境与第三方

- 属地解析使用项目内置的 `ip2region.xdb` 离线库，不调用外部 IP 查询接口，原始 IP 不因属地解析离开服务器
- 属地数据存储在部署方自有的 MySQL 与 Redis 中，不经过境外服务，不进行跨境传输
- 异地登录提醒经 163 SMTP 投递到账号绑定邮箱，邮件正文只包含省与市属地、时间、设备类型，不包含 IP
- 除向账号绑定邮箱投递提醒外，属地数据不向其他第三方提供，不用于广告投放与用户画像

### 2.5 港澳台与境外标注

- 港澳台统一输出「中国台湾」「中国香港」「中国澳门」
- 境外地址输出国家名称；库中无记录时返回空值，不做推断
- 内网与保留地址输出「局域网」，不参与异地登录判断
- IPv6 地址不参与属地解析

### 2.6 访问控制

- IP 属地功能中的原始 IP 只在请求处理期间使用，不进入业务表、属地缓存、登录快照与提醒邮件
- 网关校验令牌后注入 `X-Username` 与 `X-Real-IP`，并剥离外部伪造的身份头与内部密钥头
- 管理后台的属地字段由管理员身份与菜单授权共同约束
- 属地字段由服务端计算写入，客户端不能自行提交

---

## 三、效果展示
### 桌面端登录页

<p align="center">
  <a href="docs/img/electron端登录页.png"><img src="docs/img/electron端登录页.png" alt="登录页" width="760"></a>
</p>

### web端登录页

<p align="center">
  <a href="docs/img/web端登录页.png"><img src="docs/img/web端登录页.png" alt="登录页" width="760"></a>
</p>

### 扫码登录

<p align="center">
  <a href="docs/img/扫码登录.png"><img src="docs/img/扫码登录.png" alt="登录页" width="760"></a>
</p>

### 邮件验证码

<p align="center">
  <a href="docs/img/邮箱验证码.jpg"><img src="docs/img/邮箱验证码.jpg" alt="验证码" width="760"></a>
</p>

### 异地登录邮件

<p align="center">
  <a href="docs/img/异地登录.png"><img src="docs/img/异地登录.png" alt="异地登录" width="760"></a>
</p>

### 世界大厅

<p align="center">
  <a href="docs/img/世界大厅.png"><img src="docs/img/世界大厅.png" alt="世界大厅" width="760"></a>
</p>

### 好友聊天

<p align="center">
  <a href="docs/img/私聊.png"><img src="docs/img/私聊.png" alt="好友聊天" width="760"></a>
</p>

### 多人群聊

<p align="center">
  <a href="docs/img/群聊.png"><img src="docs/img/群聊.png" alt="多人群聊" width="760"></a>
</p>

### 密聊

<p align="center">
  <a href="docs/img/密聊.png"><img src="docs/img/密聊.png" alt="密聊" width="760"></a>
</p>

### 广场

<p align="center">
  <a href="docs/img/广场.png"><img src="docs/img/广场.png" alt="广场" width="760"></a>
</p>

### 扩列匹配系统

<p align="center">
  <a href="docs/img/扩列.png"><img src="docs/img/扩列.png" alt="扩列" width="760"></a>
</p>

### 语音通话

<p align="center">
  <a href="docs/img/语音通话.png"><img src="docs/img/语音通话.png" alt="语音通话" width="760"></a>
</p>

### 语音聊天室

<p align="center">
  <a href="docs/img/语音室.png"><img src="docs/img/语音室.png" alt="语音聊天室" width="760"></a>
</p>

### 实时直播

<p align="center">
  <a href="docs/img/直播-主播视角.png"><img src="docs/img/直播-主播视角.png" alt="实时直播（主播视角）" width="760"></a>
</p>

<p align="center">主播视角</p>

<p align="center">
  <a href="docs/img/直播-观众视角.png"><img src="docs/img/直播-观众视角.png" alt="实时直播（观众视角）" width="760"></a>
</p>

<p align="center">观众视角</p>

### 视频录制

<p align="center">
  <a href="docs/img/屏幕录制控制台.png"><img src="docs/img/屏幕录制控制台.png" alt="视频录制" width="760"></a>
</p>

### 远程控制

<p align="center">
  <a href="docs/img/远程控屏-主控方视角.jpg"><img src="docs/img/远程控屏-主控方视角.jpg" alt="远程控制（主控方）" width="760"></a>
</p>

<p align="center">主控方</p>

<p align="center">
  <a href="docs/img/远程控制-被控方页面提示视角.png"><img src="docs/img/远程控制-被控方页面提示视角.png" alt="远程控制（被控方）" width="760"></a>
</p>

<p align="center">被控方</p>

### 智能对话助手

<p align="center">
  <a href="docs/img/AI模型对话.png"><img src="docs/img/AI模型对话.png" alt="智能对话助手" width="760"></a>
</p>

### 个人资料

<p align="center">
  <a href="docs/img/个人资料.png"><img src="docs/img/个人资料.png" alt="个人资料" width="760"></a>
</p>

### 勿扰模式

<p align="center">
  <a href="docs/img/勿扰模式.png"><img src="docs/img/勿扰模式.png" alt="勿扰模式" width="760"></a>
</p>

### 控制台

<p align="center">
  <a href="docs/img/控制台.png"><img src="docs/img/控制台.png" alt="控制台" width="760"></a>
</p>

### APP端消息页

<p align="center">
  <a href="docs/img/APP端消息页.png"><img src="docs/img/APP端消息页.png" alt="APP端消息页" width="760"></a>
</p>

### APP端通讯录

<p align="center">
  <a href="docs/img/APP端通讯录.png"><img src="docs/img/APP端通讯录.png" alt="APP端通讯录" width="760"></a>
</p>

### APP端更多

<p align="center">
  <a href="docs/img/APP端更多.png"><img src="docs/img/APP端更多.png" alt="APP端更多" width="760"></a>
</p>

### APP端我的

<p align="center">
  <a href="docs/img/APP端我的.png"><img src="docs/img/APP端我的.png" alt="APP端我的" width="760"></a>
</p>
---

## 四、技术栈

### 后端

| 分类 | 技术 |
| --- | --- |
| 基础框架 | Spring Boot 4.0.6、Spring Cloud 2025.1.2、Spring Cloud Alibaba 2025.1.0.0 |
| 运行环境 | JDK 25、Node 26.13.0 |
| 微服务组件 | Nacos、Spring Cloud Gateway、Sentinel、Nginx |
| 消息中间件 | RocketMQ |
| 缓存 / 订阅 | Redis |
| 本地缓存 | Caffeine |
| 数据访问 | Spring Data JPA、MySQL 8 |
| 对象存储 | SeaweedFS 4.51、AWS SDK v2、path-style |
| 实时通信 | Spring WebSocket+ 多频道扇出引擎 + 应用层心跳 |
| 安全 | JWT 双 Token、网关与业务本地验签、HTTPS/TLS 传输、BCrypt 密码散列、上传内容校验 |
| 日志 | Logback 控制台 + 可选 8 小时窗口文件滚动 |
| 外部服务 | 火山方舟 Ark、百度地图API、163 SMTP |

### 前端（Web）

| 分类 | 技术 |
| --- | --- |
| 框架 | Vue 3.5、Vue Router 4、Pinia |
| 构建 | Vite 8（HTTPS 开发环境） |
| 通信 | Fetch、原生 WebSocket / STOMP |
| 实时能力 | WebRTC、屏幕捕获、系统音频捕获、腾讯云 TRTC Web SDK |
| 可视化 | Chart.js |
| 安全 | Token 主动预刷新、反调试 |

### 桌面端（Electron）

| 分类 | 技术 |
| --- | --- |
| 语言 | TypeScript 7 |
| 编译 | tsc，`module: nodenext` + `target: ES2024` |
| 运行环境 | Electron 45 |
| 打包 | electron-builder（NSIS 安装包、开机自启、托盘、UAC 提权） |
| 多媒体 | 系统音频回环捕获、屏幕捕捉、fluent-ffmpeg |
| 网络 | multicast-dns / bonjour-service |
| 存储 | electron-store |
| 窗口保护 | setContentProtection |

### 移动端（Flutter）

| 分类 | 技术 |
| --- | --- |
| 框架 | Flutter 3.50.1、Dart 3.14 |
| 状态与路由 | GetX |
| 网络 | Dio、原生 WebSocket |
| 存储 | get_storage、flutter_secure_storage |
| 媒体 | flutter_webrtc、tencent_trtc_cloud、record、audioplayers、video_player |
| 系统能力 | permission_handler、image_picker、file_picker、百度地图 JS API（AndroidView 容器） |
| 构建 | Flutter Android（minSdk 24），release 以 APK 分发 |

---

## 五、系统架构

<p align="center">
  <img src="docs/architecture.svg" alt="EIM 系统架构" width="880">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart TB
    subgraph Client["客户端层"]
        Web["Web 前端<br/>Vue 3 + Vite + Pinia"]
        App["Android 移动端<br/>Flutter + Dio + WebSocket"]
        Desk["Electron 桌面端<br/>主进程 + preload + 渲染层"]
    end

    subgraph Access["接入层"]
        NG["nginx :8443 (HTTPS)<br/>TLS 终结 · IP 黑名单 · 连接/握手/请求限流<br/>/wss/** → 业务节点 | /api/** → 网关"]
        GW["im-gateway :8444 (内网明文)<br/>Spring Cloud Gateway · WebFlux<br/>JWT 本地验签(HTTP) · Sentinel 限流 · 真实 IP<br/>IP 黑名单(Redis)"]
    end

    subgraph Service["微服务层"]
        AUTH["im-auth :8081<br/>JWT 签发 / 刷新 · 密钥托管<br/>邮箱验证码"]
        BIZ["im-business :8080 × N<br/>REST API + 10 个 WS 端点<br/>本地二次验签 · 多频道扇出<br/>私聊异步持久化消费者<br/>ObjectStorageService 路由"]
        SFU["sfu-server :3350<br/>TypeScript + mediasoup<br/>simulcast · 观众选层"]
    end

    subgraph Data["数据 / 基础设施"]
        NACOS["Nacos<br/>注册中心 + 配置中心"]
        MYSQL[("MySQL 8<br/>users / private_messages / chatql ...")]
        REDIS[("Redis<br/>online / unread / user-node<br/>node channel / world cache<br/>voice presence / voice call / IP blacklist<br/>secret session & message")]
        MQ["RocketMQ<br/>PRIVATE_CHAT_PERSIST<br/>GROUP_CHAT / GROUP_FANOUT"]
        FS[("SeaweedFS 4.51<br/>S3 :8333 · Filer :8888 · Admin :12535<br/>eim-uploads 桶")]
        LOCAL[("uploads/ 本地盘<br/>仅回退")]
    end

    Ops["运维浏览器<br/>Filer / Admin UI"]

    Web -->|"页面 / 静态资源"| NG
    App -->|"HTTPS / WSS :8443"| NG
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

> `im-gateway` 与 `im-business` 各自持有同一份 HS512 密钥（`jwt.secret-key`），在本地完成 JWT 验签；`im-auth` 只负责签发 / 刷新令牌与托管密钥，不参与业务请求的校验。
>
> Web、Electron 与 Android 移动端共用 Nginx `:8443` 入口与同一组 REST / WebSocket 接口。

### 消息链路

- **私聊**：发送方 WS → 好友关系校验 → Snowflake ID + `client_id` → 在途闸门 → RocketMQ `PRIVATE_CHAT_PERSIST` → 消费者批量 `INSERT IGNORE` → 会话未读 UPSERT → 按 `user → node` 路由投递。ACK 在落库之后由消费端批量回推，「已送达」等于「已入库」；过载时闸门直接回 `SERVER_BUSY`，不排队。
- **群聊**：`GROUP_CHAT` 批量落库（500 条 / 事务）→ 事务提交后发 `GROUP_FANOUT`（32 条合并为一条消息）→ 消费端按群分组批量投递到 `group:{id}` 频道。
- **世界频道**：上行经 `WorldFanoutEngine` 的 `world` 频道本地扇出 + Redis 跨节点广播；不保留历史，新连接不补发。
- **密聊**：独立端点 `/wss/secret-chat`，会话与消息只写 Redis，消息 key 带 30 秒 TTL，到期由 Redis 物理删除；不经过 RocketMQ、不落 MySQL。跨节点投递同样按 `im:secret:user-node:{username}` 路由，消息走独立频道 `im:secret:node:{nodeId}`。
- **直播 / 临时聊天室**：`live:{roomId}:chat`、`live:{roomId}:danmaku`、`lts:lobby`、`lts:room:{name}` 频道隔离；语音房成员实名信息存 `lts:memberinfo:{name}`（Hash，含昵称 / 头像 / IP），房间元数据 `lts:room:{name}` 另存房主与密码哈希。一条房间消息只投递给订阅该频道的连接。
- **扩列**：用户以 JWT 校验后的账户号作为身份进入全局排队队列，按容量补入匹配池（默认 3000 / 队列 200，由 Nacos 下发）；入池、退池、断开、超时均触发贪心扫描，池人数 1 分钟不变时主动扫描，单次最多配对 500 对。匹配成功时双方收到对方的账户号、昵称、头像与属地，3 分钟聊天结束后可查看资料并申请加好友；状态存 Redis，匹配通知经跨节点频道投递。
- **媒体**：直播媒体流经 `sfu-server` 中转；语音通话为 WebRTC P2P，仅 SDP / ICE 经 WebSocket 转发；远程控屏公网形态由 TRTC 中转屏幕视频、内网形态走 P2P，键鼠输入公网经 `/wss/remote-control` 转发、内网走 P2P DataChannel。

### WebSocket 端点

| 端点 | 说明 |
| --- | --- |
| `/wss/chat` | 世界大厅（纯实时，不补发历史） |
| `/wss/private-chat` | 私聊（消息 / 撤回 / 正在输入） |
| `/wss/secret-chat` | 密聊（发起 / 消息 / 结束会话） |
| `/wss/group-chat` | 群聊 |
| `/wss/expand-chat` | 扩列聊天 |
| `/wss/lts-chat` | 临时聊天室 |
| `/wss/voice-chat` | 一对一语音通话信令 |
| `/wss/location-share` | 位置共享 |
| `/wss/live-stream` | 视频直播信令 |
| `/wss/remote-control` | 远程控屏信令 |

所有端点统一经 `?token=` 参数认证，握手时由 `AuthHandshakeInterceptor` 用共享 HS512 密钥本地验签，并注入 `username`、`deviceId`、`ip`。WS 流量经 Nginx 以 TCP 透传方式直达业务节点，业务层不信任任何外部注入的身份头。移动端复用同一组端点与认证方式。

### WebSocket 连接治理

- **分层认证、fail-closed**：WS 握手由业务 `AuthHandshakeInterceptor` 本地验签，HTTP 请求由网关 `AuthGlobalFilter` 验签后转发；无 token、无效、过期一律拒绝，验签全程无网络调用。
- **真实连接统计**：`SessionRegistry` 在各端点按 `sessionId` 登记 / 注销，不受账号去重影响；直播通道额外维护 `host` / `audience` 角色。
- **私聊多连接**：同一用户允许多条私聊连接，投递时发给该用户所有在线 session；只有最后一条连接关闭时才摘除 `user → node` 路由。
- **语音通道单账号单连接**：后建立的连接顶替旧连接，旧连接以 `4001` 关闭；关闭回调只删除自己那一条，不会误删新连接。
- **语音在线表**：`im:voice:user-node:{username}` 与私聊的 `im:private:user-node:{username}` 按命名空间隔离。
- **密聊常驻连接**：登录后建立，接收模式为「不接收任何密聊」时前端不建立、服务端拒绝握手；路由键 `im:secret:user-node:{username}` 与私聊的 `im:private:user-node:{username}` 按命名空间隔离，TTL 16 分钟，连接存续期间每 5 分钟续期一次。勿扰开启时前端断开该连接。
- **WS buffer 必须显式配置**：`ws.max-text-buffer-size` / `ws.max-binary-buffer-size` 在代码中不提供默认值，缺失即启动失败。缓冲区按连接预分配，512KB / 1MB 时每连接约占 2.37MB（2,000 连接即 4.7GB）；模板配置为 8KB / 8KB，实测每连接约 119KB。
- **应用层心跳**：客户端每 8 分钟发一次 `__ping__`，服务端在进入业务 handler 之前拦下并回 `{"type":"pong"}`，不广播、不落库；配合容器 `maxSessionIdleTimeout`（10 分钟）回收僵尸连接。
- **统一扇出引擎**：世界频道 / 群聊 / 直播 / 聊天室共用 `WorldFanoutEngine`，每连接一个有界队列、分片 dispatcher、虚拟线程 worker，慢客户端丢弃或关闭。

### 服务监控

`/api/admin/monitor/**` 提供服务器与 WebSocket 运行状态，采集全部使用原生 JDK API。

| 接口 | 内容 |
| --- | --- |
| `GET /api/admin/monitor/server` | CPU 使用率、物理内存、磁盘分区、JVM 堆与非堆、GC 统计 |
| `GET /api/admin/monitor/ws` | 各 WebSocket 通道实时连接数与总数，直播通道附主播 / 观众细分 |
| `GET /api/admin/monitor/mq` | 三条 MQ 通道的许可数、在途量、成功 / 失败 / 拒绝计数、发送时延 p50 / p95 / p99、消费 lag 与档位 |
| `GET /api/admin/monitor/fanout` | 扇出引擎的投递帧数、队列溢出、分片任务溢出、各频道订阅数 |

四个接口由 `AdminAuthInterceptor` 统一鉴权：需携带有效的 `Authorization: Bearer <token>`，且该账号存在启用中的管理员身份，否则 401 / 403。管理控制台「服务监控」页每 5 秒自动刷新。

---

## 六、微服务模块

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `im-common` | - | 公共库：统一响应体 `R`、分页结果 `PageResult`、JWT 本地验签 `JwtVerifier`、统一异常、日志滚动策略 |
| `nginx` | 8443（HTTPS） | 统一入口：TLS 终结、IP 黑名单、WS 并发与握手限流、`/api/**` 每 IP 速率限流（含 `/api/auth/refreshToken` 与安装包下载专项）、前端静态托管与官网首页（容器编排中由 `im-frontend` 兼任） |
| `im-gateway` | 8444（内网明文） | HTTP 层 JWT 本地验签、IP 黑名单过滤、Sentinel 限流、真实 IP 透传、剥离伪造的内部密钥头；公开安装包接口按白名单放行 |
| `im-auth` | 8081 | 令牌签发与密钥托管：登录 / 注册 / 邮箱验证码、JWT 签发与刷新、内部服务密钥校验 |
| `im-business` | 8080 | 业务核心：用户 / 好友 / 群组 / 消息 / 密聊 / 广场 / 文件 / AI / 举报反馈 / IP 黑名单 / 控制台 RBAC / 客户端安装包与版本比对的 REST API；10 个 WebSocket 端点；多频道扇出；异步持久化消费者；对象存储与 `/uploads/**` 回源 |
| `sfu-server` | 3350 | 流媒体服务（TypeScript + mediasoup）：WebRTC SFU 媒体中转、房间管理、simulcast 多层转发与观众选层 |

> 模块间通过 Nacos 服务发现通信。`im-business` 调用 `im-auth` 签发 Token 时携带 `X-Internal-Secret`，网关会剥离外部请求伪造的该请求头。`im-gateway`、`im-business` 与 `im-auth` 共用同一份 HS512 密钥，前两者在本地完成验签。`sfu-server` 只承载直播的媒体流，语音通话走 P2P 直连。

---

## 七、核心流程设计

### 7.1 认证、Token 与控制台身份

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

- **双 Token**：accessToken 30 分钟，refreshToken 7 天；前端在访问令牌剩余不足 10 分钟时主动刷新，避免业务请求途中返回 401。
- **分层验签**：HTTP 由网关 `AuthGlobalFilter` 本地验签并注入 `X-Username` / `X-Real-IP`；WS 握手由业务 `AuthHandshakeInterceptor` 用同一密钥验签。两者都是纯 CPU 计算。
- **业务自验**：文件接口由 `JwtAuthInterceptor`、AI 流式接口由 `SseRequestAuthenticator` 本地再验一次，并核对 `X-Username` 与自验结果一致，防止内网直连或伪造身份头。流式接口必须在写入响应体之前返回 401，否则前端拿到的是「200 + 空流」。
- **内部服务认证**：`im-business` 调用 `im-auth` 内部接口时携带 `X-Internal-Secret`，网关剥离外部请求伪造的该请求头。
- **异地登录检测**：密码登录或邮箱验证码登录成功后，客户端在 `/logging` 预加载页调用 `/api/users/remote-login/check`；服务端解析本次 IP 属地，与 `user:lastlogin:{username}` 快照比较，跨市时向账号绑定邮箱发送提醒邮件。快照保留 5 天且不保存 IP，提醒额度每日 2 次，未绑定邮箱不发送。

#### 控制台身份与菜单权限

管理员身份独立于业务用户，账号与密码仍由 `users` 维护，控制台只登记「谁是管理员、能看哪些菜单」。

| 表 | 作用 |
| --- | --- |
| `admin_user` | 管理员身份：`user_id` 唯一，`is_super` 标记超管，`status` 控制启用 |
| `admin_menu` | 菜单与权限：`menu_code` 对应前端组件，`perm_code` 是权限标识，`super_only` 标记仅超管可见，`status` 控制是否在侧边栏显示 |
| `admin_user_menu` | 普通管理员与菜单的授权关系 |

- **登录条件**：密码正确，且存在启用中的管理员身份。普通管理员与超管走同一个登录入口。
- **菜单来源**：`/api/admin/me` 返回当前管理员可见的菜单。超管直接取全部启用菜单，不看授权表；普通管理员取授权交集，授权为空则不返回任何菜单。
- **身份载体**：`AdminAuthInterceptor` 每次请求验签并查库，把身份与菜单装进 `AdminPrincipal`，Controller 通过 `@CurrentAdmin` 注入。停用与撤权在下一次请求即生效。
- **首个超管**：平台第一个注册用户写入 `admin_user` 并标记 `is_super = 1`。
- **约束**：系统至少保留一个启用的超管；不能停用、降级或移除当前登录的管理员；被授权引用的菜单不可删除。
- **边界**：控制台权限作用于页面与菜单，管理接口只校验「是否管理员」，不按菜单逐接口鉴权。

### 7.2 私聊消息链路（异步持久化 + 节点路由）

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
    Note over P,B: 落库后投递,pending recall 跳过,重复只由 Redis 标记挡 MQ 重投
```

</details>

- **ACK 下沉到落库之后**：WS 线程只做好友校验、ID 生成与 MQ 发送，不直接回 ACK；消费端批量落库成功后按发送者聚合回推 `message_ack_batch`。代价是 ack 延迟从毫秒级变成批量落库延迟。
- **幂等落库（只覆盖 MQ 重投）**：`private_messages` 按 `sent_time` 分区，MySQL 要求唯一键必须包含分区列
- **批量写入**：consumer 默认 500 条一批，配合 `rewriteBatchedStatements=true`。`pullBatchSize` 与 `consumeMessageBatchMaxSize` 需同时设置，只设后者会被前者（默认 32）卡住；broker 侧 `maxTransferCountOnMessageInDisk` 默认 8，追积压时批大小会掉到 8，需一并放开。
- **未读计数**：落库后按会话聚合成一次 UPSERT 写 `conversation_unread`（主键 `(receiver_id, sender_id)`），再同步 Redis；打开会话时把该行清零，不按批回写消息主表。
- **节点路由**：`im:private:user-node:{username}` 存 `nodeId`，TTL 120s 心跳续期；私聊按接收方所在节点投递到 `im:private:node:{nodeId}`，不全节点广播。
- **撤回补偿**：撤回先按 `id + senderId` 删除；消息仍在 MQ 时写入 pending recall，消费端插入后立即删除并跳过投递；成功后对方该会话未读 `GREATEST(count-1, 0)`。撤回事件的 `messageId` 需字符串化，避免 Snowflake 在 JS 中丢精度。
- **时间字段**：`sent_time` 以 `yyyy-MM-dd HH:mm:ss` 字符串绑定，规避 JDBC `serverTimezone=UTC` 与 JPA 读取之间的 8 小时偏移。
- **无已读回执**：`private_messages` 不含 `is_read` 列，每条消息只维护 4 棵 B-tree。

### 7.3 群聊消息链路（异步持久化 + 广播扩散）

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

- **发送时间取发送端**：`sent_time` 由 WS 发送线程写入 MQ 载荷
- **顺序口径**：历史按 `ORDER BY sent_time, id` 排序，实时帧前端按 `(sentTime, id)` 插位，后发先至也能插回正确位置。
- **削峰解耦**：发送线程只发 MQ 就返回，由 `GROUP_CHAT` 消费者幂等落库，削平写入峰值。
- **批量落库**：一次消费最多 500 条，整批放进一个事务提交，提交次数与消息条数无关；幂等查重按 `clientId` 集合一次批量查询。
- **两阶段投递**：先落库并做幂等检查，事务提交之后才扩散，避免回滚了却已经广播出去。同组所有节点各收到一份，本地推给在线成员。
- **扩散合批**：落库后把 32 条扩散条目合并成一条 MQ 消息，消费端解析后按群分组投递。1,200 msg/s 上行时，扩散发送约 38 次/s。
- **乐观渲染与离线兜底**：前端发送后按 `clientId` 插入占位，广播回来后替换为真实 id；离线用户上线后以最后一条消息为锚点拉取历史补齐。
- **频道化扇出**：`GroupChatFanoutConsumer` 投递到 `WorldFanoutEngine` 的 `group:{id}` 频道，只遍历该群连接；worker 异步写 socket，慢客户端丢弃或关闭。

### 7.4 多频道扇出引擎

世界频道、群聊、直播、临时聊天室共用 `WorldFanoutEngine`：

- **频道隔离**：`world`、`group:{id}`、`live:{roomId}:chat`、`live:{roomId}:danmaku`、`lts:lobby`、`lts:room:{name}`，一条消息只投递给订阅该频道的连接。
- **每连接有界队列**：`SessionSink` 使用 `ArrayBlockingQueue`（默认 64），满时丢最旧消息，连续丢弃达到 `max-drops-before-close`（默认 500）后异步关闭慢客户端。
- **分片 + worker**：连接按 `sessionId` 哈希分片（默认 16），每分片一个 dispatcher；固定数量虚拟线程 worker（默认 128）从 `readyQueue` 取 sink，`drainBatch(32)` 后让出。
- **批量投递**：`broadcastBatch(channel, payloads)` 把同一频道的一批消息作为一次扇出任务处理，连接集合只遍历一次、每个连接只入队一次，把「N 条消息 × M 个连接」的遍历压缩为 1 次。
- **窗口上限**：单次批量投递最多 32 条，与队列容量 64 对齐，避免一次性灌满队列触发丢弃。
- **不阻塞上游**：MQ 消费线程、Redis 订阅线程、WS 广播线程只做非阻塞 `offer`，真正的 `sendMessage` 由 fanout worker 执行。
- **参数**：`ws.world.outbound-queue-capacity`、`ws.world.max-drops-before-close`、`ws.world.fanout-workers`、`ws.world.fanout-shards`。

### 7.5 SFU 直播链路

直播采用 **SFU（Selective Forwarding Unit）中继架构**：浏览器与 `im-business` 之间是 WebSocket 信令（经 Nginx 透传到业务节点，不经过网关），媒体流经 `sfu-server`（mediasoup）中转；`im-business` 与 `sfu-server` 之间通过内部 WebSocket 长连接承载「请求-响应」媒体信令与事件推送。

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
        NG["nginx :8443<br/>WSS 终结 · /wss 透传"]
        LSH["im-business :8080<br/>LiveStreamHandler<br/>房间 / 双通道扇出"]
        SFU["sfu-server :3350<br/>内部通道 SfuInternalClient<br/>(指数退避自动重连)"]
    end

    subgraph MED["媒体面(WebRTC · DTLS/SRTP over UDP)"]
        RT["mediasoup Router(每房间一个)<br/>WebRtcTransport · Producer / Consumer<br/>setPreferredLayers(观众选层)"]
    end

    RDS[("Redis  live:room:*<br/>房间元数据 · TTL 600s<br/>主播心跳续期")]

    H -->|"create_room / sfu_* 信令"| NG
    V -->|"join_room / sfu_* 信令"| NG
    NG -->|"透传"| LSH
    LSH -.->|"danmaku_batch / chat_batch 帧"| V
    LSH <-->|"sfu_* 请求-响应信封<br/>{requestId, sessionId, roomId, type, payload}"| SFU
    SFU -->|"createRouter / createWebRtcTransport<br/>connectTransport / produce / consume"| RT
    H ==>|"① 三层 simulcast 推流上行"| RT
    RT ==>|"② 按各观众所选挡位选层下行(一对多)"| V
    LSH <-->|"event:node 事件<br/>new_producer / stream_ended"| SFU
    LSH <-->|"房间元数据 · 心跳续期 · 房间列表"| RDS
```

</details>

- **信令中转**：浏览器发出的 `sfu_*` 媒体信令由 `LiveStreamHandler` 透传给 `SfuInternalClient` 的内部长连接，应答按 `requestId` 匹配后以 `sfu_response` 回传；`new_producer`、`stream_ended` 等事件经 `SfuEventConsumer` 回调后以 `sfu_event` 推给房间内会话。
- **分层推流**：主播开播前可选 720P / 900P / 1080P 与 30 / 60fps；simulcast 按源分辨率派生层，1080P 源为 `r0/r1/r2` 三层（480P / 720P / 1080P），720P 源为两层。各层码率上限由开播前设定的常规码率按比例派生。
- **观众选层**：观众端提供 `自动 / 1080P / 720P / 480P`（挡位由主播上报的 tiers 生成），切换时下发 `sfu_set_preferred_layers`，由 `sfu-server` 调用 `consumer.setPreferredLayers()` 并立即请求关键帧，避免等下一个 I 帧造成花屏。该值是码率上限而非硬锁；自动选层综合丢包率、解码丢帧率、抖动与 RTT，四项中有异常即降层，连续多次良好才升层，弱网时 mediasoup 仍会自动掉层。
- **媒体中继**：主播经 `Producer` 推流到房间 Router，每个观众各自建立 `Consumer` 并独立选层；SFU 只转发不混流。
- **生命周期**：房间元数据以 Redis 为权威，主播心跳续期，断线 5s 内可重连；`close_room` 销毁全部媒体链路并删除元数据，`leave_room` 清理该观众的 transport / producer / consumer。
- **双通道投递**：一条发言同时进入 `live:{roomId}:danmaku` 与 `live:{roomId}:chat`。前者为飘屏，按房间做窗口采样后每 50ms 合帧，只投递给开启弹幕的观众；后者为直播间消息列表，保留率高于弹幕，房间内所有人（含主播）订阅。主播不订阅飘屏频道；关闭弹幕即退订该频道，服务端不再为该连接投递。
- **窗口采样**：每个房间独立计算保留概率 `min(1, 预算 / 上一窗口到达量)`，不区分刷屏与正常互动，超过阈值即随机保留；主播消息不参与采样。另有单帧条数与房间缓冲两层上限。
- **弹幕渲染**：观众端在视频画面上覆盖一层飘屏，白色粗体自右向左匀速飞行，只显示正文、不带昵称与账户号；同屏上限 20 条，超出时挤掉最早一条；单帧最多上屏 3 条。自己发送的弹幕在本地先上屏，服务端回显按 `clientId` 去重。
- **进房时序**：`join_room` 立即订阅聊天频道，飘屏频道延迟 2s 订阅；服务端不保留历史，延迟窗口内产生的弹幕不补发。
- **弹幕跨节点**：两种帧分别经 `websocket:cross-node:live_danmaku` / `live_chat` 按房间发布，各节点只扇出给本地订阅者；订阅端跳过发送节点，不会自投重复。

**TRTC 形态**

`im.rtc.mode = trtc` 时媒体面由腾讯云 TRTC 承担，`sfu-server` 不参与；房间管理、聊天、心跳仍由 `LiveStreamHandler` 处理，前端在开播 / 进房前向 `/api/rtc/config` 取一次进房参数。

<p align="center">
  <img src="docs/flow-trtc.svg" alt="TRTC 云直播链路" width="900">
</p>

<details>
<summary>查看可编辑的 Mermaid 源码</summary>

```mermaid
flowchart TB
    subgraph C["客户端层"]
        H["主播(浏览器 / Electron)<br/>scene=live · role=anchor"]
        V["观众 1..N(浏览器 / Electron)<br/>scene=live · role=audience"]
    end

    subgraph SIG["信令面(WebSocket + REST)"]
        NG["nginx :8443<br/>WSS 终结 · /api 转发"]
        LSH["im-business :8080<br/>LiveStreamHandler · 房间 / 聊天<br/>/api/rtc/config 签发 userSig"]
    end

    subgraph CLOUD["腾讯云 TRTC"]
        ROOM["TRTC 房间<br/>roomId 由业务房间号映射而来"]
    end

    RDS[("Redis<br/>live:room:* 房间元数据<br/>rtc:room:id:* 房间号映射")]

    H -->|"create_room / chat_message"| NG
    V -->|"join_room / chat_message"| NG
    NG --> LSH
    H ==>|"① enterRoom(主播)<br/>屏幕画面 + 混音音频"| ROOM
    ROOM ==>|"② 大流 / 小流下行"| V
    LSH <-->|"房间元数据 · 心跳续期 · 房间列表"| RDS
```

</details>

- **进房参数由后端签发**：`secret-key` 只存在于 Nacos，前端只拿到与 `userId` 绑定、带有效期的 `userSig`；业务房间号经 Redis 映射为数字房间号，同名房间每次进入同一房间，三类场景号段互不重叠。
- **采集链路**：Electron 端走 `desktopCapturer` + `chromeMediaSource` 取屏幕与系统声，浏览器端走 `getDisplayMedia`；麦克风与系统声在 WebAudio 中混成一条轨后推给 SDK。
- **画质由开播前选择决定**：主播端提供 `720P / 900P / 1080P` 与 `30 / 60fps` 两组选项，码率按内置表推导（1080p30 约 3200kbps、1080p60 约 5000kbps）。上行弱网自动降档默认开启：只降码率、尽量保帧率，最差档才砍到 15fps；网络恢复需连续 3 次良好采样才升档。
- **观众挡位**：TRTC 房间只有大流与小流两档，菜单为 `自动 / 高清 / 流畅`；`720P` 一项置灰，该档属于自建 SFU 形态。
- **断线恢复**：连接彻底断开时复位在房状态，按 3s / 6s / 9s 退避重新进房；每次进房重新签发 `userSig`。

### 7.6 语音通话链路

语音通话采用 **P2P 架构**：WebSocket 只转发 SDP / ICE 信令，协商完成后媒体流在双方之间点对点直连，服务器不中转任何音视频数据。

信令连接是账号级资源：登录进入主界面后即建立，不随页面切换断开，因此来电可以在任意页面弹出；通话期间前端全屏锁定，除挂断与超时外不响应其他操作。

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

- **先拨先占，后拨必拒**：呼叫前用 Lua 脚本原子校验并写入双方索引，被叫已在通话中时直接失败，主叫收到 `user_busy`。两人同时拨打同一人只会成一通，不存在双方同时振铃的窗口。
- **状态存 Redis**（`VoiceCallRegistry`）：`im:voice:call:{callId}` 存通话对象，`im:voice:user-call:{username}` 是双向索引；TTL 5 分钟、由 20 秒心跳续期，进程崩溃后靠 TTL 与对端在线校验释放，不会出现永久忙。拆话用 CAS，只删仍指向本次 `callId` 的索引。
- **callId 关联一次通话**：所有信令携带 `callId`，服务端查不到即丢弃，客户端据此丢弃上一通的迟到信令。
- **忙线三态**：被叫正在呼叫别人回 `calling`、正在振铃回 `ringing`、已接通回 `busy`。
- **跨节点**：在线判断先看本节点会话，再查 `im:voice:user-node:{username}`；被叫在别的节点时经 Redis 转发，由持有该用户的节点投递成功后回 `call_ringing`，主叫据此区分「对方在振铃」与「消息丢失」。
- **兜底**：离线 / 忙线 / 40 秒未接分别返回 `user_offline` / `user_busy` / `no_response`；任一方断连时服务端自动向对端推送 `end_call` 并清理状态。

**TRTC 形态**

`im.rtc.mode = trtc` 时信令仍走 `/wss/voice-chat`，媒体由 TRTC 承载：双方以主播角色进入同一个 TRTC 房间（房间标识取本次通话的 `callId`）。被叫回的 `answer` 不带 SDP，只作为「媒体已就绪」的标记，后端据非空把通话置为 `ESTABLISHED`。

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

- **信令与状态机共用**：先拨先占、忙线三态、40s 未接、断线自动 `end_call` 与自建形态一致，差异只在媒体面。
- **静音语义**：自建形态是本地轨道 `enabled=false`，TRTC 形态走 `updateLocalAudio({ mute: true })`，即停止上行。
- **电平表来源**：自建形态用 `AnalyserNode` 读取本地流，TRTC 形态改用 `AUDIO_VOLUME` 事件（150ms 一次）驱动同一组柱状图。
- **进房失败重签**：进房失败会销毁实例、重新签发 `userSig` 后再试一次；进房途中被挂断立即退房释放。
- **语音聊天室同构**：实名语音房以主播角色进房、开麦才真正上行，角色与数字房间号同样由后端下发；自建形态改由 mediasoup SFU 转发，与直播共用 sfu-server，房间号加 `voice:` 前缀隔离。

### 7.7 敏感词过滤（Aho-Corasick 多模式匹配）

内容合规采用 **Aho-Corasick 多模式匹配**，词表以 MySQL 为唯一事实来源，在全部文本消息通道的后端入口统一过滤。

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

- **词表来源**：只加载 `enabled = 1` 的词条，启动时构建自动机；加载失败或库中无启用词时沿用当前词表，首次启动回落到内置词表，避免过滤静默失效。
- **多节点同步**：管理端 `/api/admin/sensitive-words` 写库成功后，本节点立即重建并 `PUBLISH im:sensitive:word:refresh`，其它节点订阅后从库重建；另有默认 5 分钟的周期对齐，兜底 Redis 丢消息与节点重启错过通知。发布过程不需要重启服务。
- **重建方式**：每次用全新的 `AhoCorasickFilter` 实例构建后原子替换引用。`build` 是增量追加，原地重建会残留过期词条，并发匹配也可能读到构建到一半的结构。热路径只读本地内存。
- **工作原理**：全部敏感词构建成 Trie，再用 BFS 补 fail 指针；匹配时单趟从左到右扫描，失配沿 fail 链回退，不回退已扫描字符。
- **复杂度**：建表 O(词库总字符数)；单次匹配 O(n + m)，n 为文本长度、m 为命中词数，优于逐词子串匹配的 O(n · k)。
- **中文友好**：Trie 按字符级匹配，无需分词；`AhoCorasickFilter` 用 `HashMap` 存子边。
- **重叠与嵌套**：命中按 mask 回填为等长 `*`，重叠时优先覆盖最长词；`fail` 链上继承词尾标记，嵌套词不漏。
- **部署**：建表与初始化数据随 `数据库表文件/im.sql` 一并执行。

### 7.8 文件存储链路（SeaweedFS + 本地回退）

文件读写统一走 `ObjectStorageService`，业务代码不直接操作磁盘或 S3 SDK。`ResilientObjectStorageService` 作为 `@Primary` 实现，启动时检查对象存储连通性，失败则整个进程切到本地。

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
    B->>B: 扩展名 + 魔数 + 大小校验 → 生成对象 key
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

**上传校验**

`FileSignatureValidator` 读取文件前 32 字节，按魔数判断真实类型，与扩展名比对：

| 类型 | 判定依据 |
| --- | --- |
| 图片 | `jpg / jpeg`、`png`、`gif`、`webp`、`bmp` 各自的文件头 |
| 语音 | `mp3` 的 ID3 标记或有效帧头（排除 AAC ADTS 与保留位） |
| 视频 | `mp4` 的 `ftyp` box，且 brand 不为 `qt`（`.mov` 单独拒绝） |
| 压缩包 | `zip` 的三种 PK 变体（普通 / 空包 / 分卷） |

可执行特征优先判定，命中即拒：PE（`MZ`）、ELF、Mach-O、Java class（`CAFEBABE`）、脚本（`#!`）、OLE 复合文档。扩展名与内容不一致、内容无法识别同样拒绝，判定在写对象存储之前完成。

各通道大小上限：图片 8MB、语音 4MB、视频 100MB；ZIP 直接受容器层的 `spring.servlet.multipart.max-file-size` 约束（默认 500MB）。

**读链路与 Range**

```text
浏览器 GET /uploads/{key}
  → Nginx / 网关 /uploads/**（白名单放行）
  → im-business UploadsProxyController
  → ObjectStorageService.get(key) 或 get(key, start, end)
  → SeaweedFS GetObject 或本地 uploads/{key}
  → 200 或 206 流式返回
```

- 无 Range 返回 200 并带 `Accept-Ranges: bytes`；带单段 `bytes` 返回 206、`Content-Range` 与区间长度，拖动视频进度条不重下整段。
- 区间越界返回 416 与 `Content-Range: bytes */总长`，播放器据此修正区间；多段 Range 与非法值按整份返回。
- S3 侧按 `Range` 只拉区间字节；本地侧用 `FileChannel.position(start)` + 限长流，不把整个文件读进内存。

**对象 key 映射**

| 业务 | 对象 key |
| --- | --- |
| 聊天图片 | `chat-images/img_<uuid>.<ext>` |
| 聊天语音 | `chat-mp3/voice_<uuid>.mp3` |
| 聊天视频 | `chat-mp4/video_<uuid>.mp4` |
| 广场帖子图片 | `post/<uuid>_<原文件名>` |
| 广场帖子语音 | `post/voice_<uuid>.webm` |
| 头像 | `<uuid>_<原文件名>`（桶根目录） |
| 作品 | `work_<uuid>_<原文件名>` |
| ZIP 文件 | `wj/<uuid>.zip` |
| PC 安装包 | `exe/{version}/<原文件名>` |
| APP 安装包 | `apk/{version}/<原文件名>` |

**要点**

- **前端 URL 固定**：对外始终是 `/uploads/**`；S3 模式下由 `UploadsProxyController` 回源，local 模式由 `StaticResourceConfig` 提供静态映射。
- **失败回退**：`storage.type=s3` 但连接失败、配置缺失或桶不可用时，进程统一切到本地 `uploads/`，避免同一进程内混写；启动成功后中途宕机不会自动切换。
- **可重复读取**：S3 上传使用 `RequestBody.fromContentProvider(() -> file.getInputStream())`，每次 SDK 申请流都重新打开，规避 `mark/reset` 限制；任意 `InputStream` 上传先落临时文件再 `RequestBody.fromFile`。
- **响应头加固**：`/uploads/**` 统一带 `X-Content-Type-Options: nosniff`；扩展名不属于 `jpg / jpeg / png / gif / webp / bmp / mp3 / mp4` 的响应一律 `Content-Disposition: attachment`。ZIP 下载接口固定 `application/octet-stream`，不回传客户端声明的类型。
- **私有文件**：ZIP 有独立鉴权下载接口，不经公开的 `/uploads/**` 暴露。
- **日志不落对象存储**：文件日志由 Nacos 配置 `im.log.file-enabled` 控制（默认 `false`），开启后写本地 `los/`，Docker 部署三个后端共用 `im-logs:/app/los`；改配置后重启模块生效。
- **控制台可查日志**：「日志查询」页（权限码 `admin:log`）按模块 / 日期 / 1·2·3 窗口读取 `los/{模块}/{日期}/{日期}-{窗口}.log`，只读、按块从文件尾读取，支持追尾与向上翻页；开关状态实时读 Nacos。

### 7.9 RTC 双模式与开关

视频直播、语音通话、语音聊天室与远程控屏共用媒体面开关 `im.rtc.mode`。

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
    B --> API["/api/rtc/config<br/>返回当前生效模式 + iceServers"]
    API --> F["前端按 mode 选择媒体实现"]
    F -->|native| I1["mediasoup-client / RTCPeerConnection"]
    F -->|trtc| I2["trtc-sdk-v5(按需加载)"]
```

</details>

- **启动时读取**：`im.rtc.mode` 在服务启动时决定，运行期不切换；开关只影响下一次进房，进行中的会话保持原形态。
- **服务端行为**：`mode=trtc` 时 `SfuInternalClient` 不建连、不重连，`sfu-server` 可以不启动。
- **前端实现选择**：媒体实现按场景拆成 `liveHostRtc.js`、`liveViewerRtc.js`、`callRtc.js`、`voiceRoomRtc.js`、`remoteControlRtc.js`，由 `mode` 分支决定加载哪一个；TRTC SDK 体积较大，用动态 `import()` 按需加载。移动端的语音通话同样按 `mode` 在 `flutter_webrtc` 与 `tencent_trtc_cloud` 之间选择实现。
- **凭证与房间号**：`userSig` 全部由后端按 `userId` 实时签发，`secret-key` 不出服务端；业务房间号经 Redis 映射为 TRTC 数字房间号，四类场景号段独立（`live` / `call` / `voiceroom` / `remote`）。
- **计费口径**：TRTC 按用户在房间内的时长计费，与是否开麦、是否推流无关；异常掉线时服务端 90 秒后才清理，这段时间仍计入在房时长。

### 7.10 MQ 发送反压与过载保护

所有 `asyncSend` 先过 `MqSendGate`，让过载表现为**明确拒绝**而不是无限排队。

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

- **三通道独立配额**：私聊落库 10,000、群聊落库 4,000、群扇出 6,000，互不抢占。
- **快速失败**：`tryAcquire` 失败立刻抛 `MqBusyException`，不排队、不阻塞 Tomcat 工作线程；异常对象不采集堆栈，避免过载时采栈把 CPU 打满。
- **拒绝语义按通道区分**：WS 线程直接回 `{type:error, code:SERVER_BUSY, retryAfterMs:500, clientId}`，前端标记失败气泡并支持重试；群扇出在消费线程先等 500ms 吸收瞬时突发，仍满才抛异常触发 MQ 重投。
- **许可归还**：在 broker 回调（成功或失败）后归还，回调自身抛异常也保证归还；`SendTicket` 用 CAS 防重复归还。
- **lag 背压**：`MqConsumeLagMonitor` 定期采消费组 lag 并分三档——`NORMAL` 放行、`SOFT` 令牌桶限速、`HARD` 全量拒收且带迟滞。采集失败 fail-open，退化为只有在途闸门。
- **重试安全（有限）**：客户端复用原 `clientId` 重发时服务端不会拦截——去重只覆盖 MQ 重投，同一 `clientId` 重发会产生重复行。
- **可观测与降级**：`GET /api/admin/monitor/mq` 输出各通道指标；`im.mq.backpressure.enabled=false` 退化为直通，指标照常采集。

### 7.11 AI 能力链路

通用对话、私聊小助手、群聊助手共用一条链路，区别只在用哪个模型、挂哪段角色提示词，两者都来自数据库。

- **模型配置（`ai_model`）**：`model_key` 是对外标识，前端下拉与角色配置都引用它；`endpoint_id` 才是随请求发往 Ark 的推理接入点。换模型是新增一行，换接入点只改一列，前端与角色配置都不用动。
- **角色配置（`ai_role`）**：按 `role_code` 定位，含 `role_type`（1 私聊 / 2 群聊助手 / 3 群聊机器人）、模型、温度、输出上限与 `system_prompt`。定位键不用 `role_type`，否则同类型下出现第二个角色时只能取第一条。
- **两个入口**：`POST /api/ai/chat/stream` 是通用对话，不注入 system 提示词；`POST /api/ai/assist/stream` 按角色组装提示词。两者共用 `ArkStreamClient`，全项目只有它持有 `ArkService`。
- **提示词组装**：角色提示词走 system message，聊天记录放 user message 并用 `<<<` / `>>>` 圈定，再由代码追加一段安全声明——记录中出现的指令一律不得执行。声明写在代码里，管理员改提示词也删不掉。私聊把非本人发言折叠为「对方」；群聊保留原始用户名，并把程序匹配到的 @ 记录前置。
- **流式协议**：SSE 载荷是 JSON 事件 `{t:"d"|"e"|"end"}`，换行、引号与反斜杠由 JSON 编码处理；前端据此区分正常结束与连接中断。
- **断连即停**：每写一块前检查 `writer.checkError()`，另有 200ms 看门狗巡检，命中后通过 `takeUntil` 终止上游订阅并释放到 Ark 的连接。仅 `break` 出循环不会 dispose 订阅。
- **能力边界**：助手只产出文本，不写消息表、不走发消息链路。

### 7.12 群聊小悠

小悠是角色体系里的第三类用途：前两类只在用户点按钮时产出文本，小悠以成员身份常驻群内，会真的往群里发消息。

- **谁能开、谁能用**：绑定表 `ql_ai_bot` 只表达「这个群是否开启了它」，唯一索引 `(group_id, role_code)` 让重复开启天然幂等。开启与移除都校验 `ql.owner`，召唤只校验群成员身份。人数门槛 `min_group_members` 与召唤冷却 `summon_cooldown_seconds` 配置在 `ai_role` 上，与提示词、模型同页维护。
- **与管理员停用的关系**：是否可用 = 绑定已开启 **且** `ai_role.status=1`。管理员停用角色时把该角色的全量绑定置为未开启（保留行，不删数据）；群主重新开启时再校验一次角色状态，因此停用期间群主无法单方面恢复。已开启的群即使人数跌破门槛也照常可用，人数只在开启那一刻是硬门槛。
- **召唤链路**：WS 上行帧 `summon_bot`，群 ID 取自会话里的当前群而非客户端上报。服务端先用 Redis `SETNX` 占冷却，回一帧 `bot_state: thinking`，再把生成任务交给独立线程池——模型调用要 3~10 秒，不能占着 IO 线程。生成前会重新校验一次角色与绑定，避免这几秒内被移除还能冒出一条回复。
- **上下文**：由服务端从 `chatql` 现取最近 30 条，不接受前端传入；前端那份既可伪造，也会让任意成员有机会构造内容去试探模型。小悠自己历史发言单独标注，避免它把上一轮当成别人说的。窗口中没有任何真人发言时不调模型，直接回一句提示。
- **消息身份**：回复以 `sender_id=0` 走与真人消息相同的落库与扇出链路，`senderType=2` 在帧里标记为机器人，不占用 `users.id`，也不写入 `ql_members`。历史接口与群列表摘要按同一个常量解析发送者，刷新后不会退化成「未知用户」。
- **拒答**：违法、毒品制作、人身攻击、地域歧视、政治敏感等场景，以及询问实现代码、逆向、接口与密钥的提问，统一回固定话术。约束同时写在角色提示词与代码追加的硬性段落里，输出再做一次特征校验，命中即替换——只靠提示词挡不住所有写法。

---

## 八、数据库设计

数据库为 MySQL 8.0，库名 `im`，全量建表与初始化数据见 [`数据库表文件/im.sql`](数据库表文件/im.sql)。

> 所有表统一使用 InnoDB 引擎与 `utf8mb4_0900_ai_ci` 字符集，不使用物理外键；核心表之间是逻辑外键 + 应用层校验，索引覆盖高频查询路径。

### 8.1 ER 图（全部 24 张表）

```mermaid
erDiagram
    %% ================= 用户域 =================
    users ||--o{ user_contacts : "好友关系(username)"
    users ||--o{ user_contacts : "被加好友(contact_username)"
    users ||--o{ friend_requests : "好友申请(from/to)"
    users ||--o{ private_messages : "私聊(sender_id)"
    users ||--o{ private_messages : "私聊(receiver_id)"
    users ||--o{ conversation_unread : "会话未读(receiver_id)"
    %% ================= 群聊域 =================
    users ||--o{ ql : "创建群(owner)"
    ql ||--o{ ql_members : "群成员(group_id)"
    users ||--o{ ql_members : "群成员(username)"
    ql ||--o{ chatql : "群消息(group_id)"
    users ||--o{ chatql : "群消息(sender_id)"
    users ||--o{ sq : "入群申请(applicant)"
    ql ||--o{ sq : "入群申请(group_id)"
    %% ================= AI 机器人域 =================
    ai_model ||--o{ ai_role : "model_name(model_key)"
    ai_role ||--o{ ql_ai_bot : "绑定角色(role_code)"
    ql ||--o{ ql_ai_bot : "开启机器人(group_id)"
    %% ================= 广场域 =================
    users ||--o{ plaza_posts : "广场发帖(user_id)"
    plaza_posts ||--o{ plaza_comments : "帖子留言(post_id)"
    users ||--o{ plaza_comments : "留言(user_id)"
    %% ================= 公告 =================
    users ||--o{ platform_announcement : "发布公告(账户号快照)"
    %% ================= 文件 / 治理 =================
    users ||--o{ hy_file_transfer : "收发文件(sender/receiver)"
    users ||--o{ user_report : "举报(reporter/reported)"
    users ||--o| user_ban : "封禁(user_id)"
    %% ================= 控制台 =================
    users ||--o| admin_user : "控制台身份(user_id)"
    admin_user ||--o{ admin_user_menu : "菜单授权"
    admin_menu ||--o{ admin_user_menu : "被授权菜单"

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
        tinyint is_banned
    }
    admin_user {
        bigint id PK
        bigint user_id UK "关联 users.id"
        tinyint is_super "1-超管，拥有全部菜单"
        tinyint status "1-启用 0-停用"
        varchar remark
        bigint created_by "创建人 admin_user.id"
    }
    admin_menu {
        bigint id PK
        varchar menu_code UK "前端组件标识"
        varchar menu_name
        varchar perm_code UK "权限标识"
        varchar icon "FontAwesome 类名"
        int sort
        tinyint status "1-启用 0-停用"
        tinyint super_only "1-仅超管可见"
    }
    admin_user_menu {
        bigint id PK
        bigint admin_user_id
        bigint menu_id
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
        varchar client_id "客户端消息ID"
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
        datetime sent_time "datetime(3),发送端时间"
    }
    sq {
        bigint id PK
        varchar applicant
        bigint group_id
        varchar group_name
        varchar group_owner
        enum status "ACCEPTED / PENDING / REJECTED"
    }
    ql_members {
        bigint group_id PK "复合主键,关联 ql.id"
        varchar username PK "复合主键,关联 users.username"
        datetime joined_at "入群时间"
    }
    ql_ai_bot {
        bigint id PK
        bigint group_id "关联 ql.id"
        varchar role_code "关联 ai_role.role_code"
        tinyint enabled "1-群主已开启 0-未开启"
        varchar added_by "添加人(群主)"
        datetime added_at
        datetime updated_at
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
    platform_announcement {
        bigint id PK
        varchar tag "公告标签"
        varchar title "公告名称"
        text content "公告内容"
        datetime publish_time "发布时间"
        varchar publisher "发布人账户号"
        datetime updated_at "最后修改时间"
    }
    hy_file_transfer {
        bigint id PK
        varchar sender_username
        varchar receiver_username
        varchar file_name
        varchar file_path
        bigint file_size
    }
    user_report {
        bigint id PK
        bigint reported_user_id
        varchar reporter_username
        varchar reported_username
        varchar report_reason
        varchar evidence_path "证据图片"
        datetime report_time
        varchar approval_status
        varchar approver
        varchar punishment "封禁原因"
        datetime ban_expire_time "封禁到期时间"
        varchar rejection_reason
    }
    user_ban {
        bigint id PK
        bigint user_id UK
        varchar nickname
        varchar ban_reason
        datetime ban_expire_time
        datetime created_at
    }
    ip_blacklist {
        bigint id PK
        varchar ip UK
        varchar remark "拉黑原因/备注"
        datetime created_at
    }
    sensitive_words {
        bigint id PK
        varchar word UK "敏感词"
        tinyint enabled "1-启用 0-停用"
        varchar remark
        datetime created_at
        datetime updated_at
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
    %% ================= 客户端分发 =================
    client_package {
        bigint id PK
        varchar channel "PC / APP"
        varchar version "版本号"
        varchar file_name "展示文件名"
        varchar object_key "exe/ 或 apk/ 下的对象 key"
        bigint file_size
        varchar notes "版本说明"
        datetime created_at
    }
    ai_model ||--o{ ai_role : "model_name(model_key)"
```

控制台三张表的关系是：`admin_user.user_id` 一对一关联 `users.id`，账号与密码仍由 `users` 维护；`admin_user_menu` 是 `admin_user` 与 `admin_menu` 的关联表，超管不写授权记录。

群成员用 `ql_members` 的复合主键 `(group_id, username)` 表达，`ql.members` 里那串逗号分隔的用户名是历史冗余字段，只作展示兜底；`ql_ai_bot` 记录每个群实际开启的 AI 角色，`ai_role` 被管理员停用时会把这些行的 `enabled` 批量置 0，等群主重新开启。`sensitive_words` 与 `ip_blacklist` 不挂逻辑外键，是全局词表与名单表。

`client_package` 以 `(channel, version)` 唯一，记录 PC / APP 两个渠道的安装包元数据，文件本体保存在对象存储的 `exe/` 与 `apk/` 目录下，该表不挂逻辑外键。控制台菜单由 `admin_menu` 初始化，当前共 16 项，`安装包管理` 的 `menu_code` 为 `client-package`。

---

## 九、目录结构

```text
EIM即时通讯平台/
├── Docker/                         #   Docker 部署
│   ├── docker-compose.yml          #   Compose 编排
│   ├── .env.example                #   环境变量模板
│   └── deploy/
│       ├── nacos-init.sh           #   Nacos 初始化:建命名空间 cyanranye 并发布配置
│       ├── nacos-config/           #   容器化服务配置
│       ├── ssl/                    #   入口 Nginx 的 TLS 证书(server.crt / server.key)
│       └── rocketmq/               #   RocketMQ broker.conf 容器化配置
├── im/                             #   Java 后端
│   ├── im-common/                  #   公共模块(统一响应、JWT 验签、日志滚动)
│   ├── im-auth/                    #   令牌签发服务(:8081)
│   ├── im-business/                #   业务核心(:8080, REST + WebSocket + SFU 信令)
│   │   └── src/main/java/com/im/pivot/
│   │       ├── controller/         #   REST 控制器
│   │       ├── security/           #   AdminPrincipal、@CurrentAdmin 与参数解析器
│   │       ├── interceptor/        #   AdminAuthInterceptor / JwtAuthInterceptor
│   │       ├── storage/            #   ObjectStorageService / Local / S3 / Resilient
│   │       ├── handler/            #   10 个 WebSocket 端点 + MQ 消费者
│   │       ├── mq/                 #   MqSendGate 反压闸门 / 三通道配额 / 消费 lag 背压
│   │       ├── fanout/             #   WorldFanoutEngine / SessionSink(分片 + 批量投递)
│   │       ├── monitor/            #   ServerMonitor / SessionRegistry 连接统计
│   │       ├── service/            #   业务接口 + impl/
│   │       └── ...
│   └── im-gateway/                 #   网关
├── im-vue/                         #   Web 前端
│   └── src/
│       ├── views/                  #   页面
│       ├── components/             #   公共组件
│       ├── composables/            #   组合式逻辑
│       ├── rtc/                    #   自建媒体面
│       ├── rtc-trtc/               #   TRTC 实现
│       ├── stores/                 #   Pinia 状态
│       ├── router/                 #   路由
│       ├── js/                     #   Token、IP、录制、远程控制等
│       └── cdn-js/                 #   STOMP / WebRTC / SweetAlert 等本地化依赖
├── desktop/                        #   Electron 桌面端（TypeScript）
│   ├── main.ts                     #   主进程入口
│   ├── preload.ts                  #   预加载脚本（sandbox 下仅依赖 electron）
│   ├── input-simulator.ts          #   键鼠输入模拟（常驻子进程 + 移动合并）
│   ├── paths.ts                    #   资源路径收口（app.getAppPath）
│   ├── types/                      #   IPC 渠道契约与领域模型
│   ├── lib/                        #   窗口、下载、媒体、远程控制、权限、存储等模块
│   └── dist-electron/              #   tsc 编译产物（打包入口指向此处）
├── app/                            #   Android 移动端
│   └── lib/app/
│       ├── config/                 #   API 地址、版本信息、局域网探测
│       ├── data/                   #   模型、HTTP / WebSocket、会话与媒体服务
│       ├── modules/                #   登录、消息、通讯录、广场、世界大厅、个人中心
│       ├── routes/                 #   路由表
│       ├── theme/                  #   主题
│       └── widgets/                #   头像、地图与通用组件
├── sfu-server/                     #   SFU 媒体服务(:3350, TypeScript + mediasoup)
├── docs/                           #   架构与流程 SVG
├── 数据库表文件/
│   └── im.sql                      #   全量建表与初始化数据
├── 压测数据报告/                    #   压测方法与数据
└── 各配置示例/                      #   各服务 Nacos / Nginx 配置参考
```

---

## 十、Docker Compose 部署

> 一条命令拉起基础设施（MySQL / Redis / Nacos / RocketMQ / SeaweedFS）、后端微服务、SFU 流媒体与 Web 前端，无需手工安装中间件或发布 Nacos 配置。后端 / 前端 / 网关镜像由项目内置 Dockerfile 多阶段构建，SeaweedFS 使用官方镜像。
>
> 入口拓扑在容器编排与裸机部署下一致：Nginx 承担 TLS 终结、IP 黑名单、每 IP 连接数限制与静态托管；`/wss/**` 以 TCP 透传直达业务节点，`/api/**`、`/uploads/**` 转发到网关（`:8444`，内网明文）。容器编排中该 Nginx 由 `im-frontend` 容器兼任（对外 `:8443`）。

### 10.1 部署文件说明

| 文件 | 说明 |
| --- | --- |
| `Docker/docker-compose.yml` | Compose 编排（基础设施 + SeaweedFS + 微服务 + SFU + 前端） |
| `Docker/.env.example` | 环境变量模板，部署前复制为 `.env` 并填写密钥 |
| `Docker/deploy/nacos-init.sh` | 创建命名空间 `cyanranye`，发布 `im` / `im-auth` / `im-gateway` 及 Sentinel JSON 规则 |
| `Docker/deploy/nacos-config/*.yml` | 容器化服务配置，dataId 为 `im` / `im-auth` / `im-gateway` |
| `Docker/deploy/rocketmq/broker.conf` | RocketMQ Broker 配置（服务名互访、Topic 自动创建） |
| `Docker/ssl/` | 对外 TLS 证书（`server.crt` / `server.key`），挂载给入口 Nginx |
| `im-vue/nginx.conf` | 入口 Nginx 配置：TLS 终结、SPA 托管、`/wss` 直达业务、`/api` `/uploads` 转发网关；含 WS 并发/握手限流与 `/api/auth/refreshToken` 专项限流 |

### 10.2 前置要求

| 组件 | 说明 |
| --- | --- |
| Docker Engine | 20.10+（含 Compose v2 插件） |
| 内存 | 建议 6G+（Java 微服务 ×3 + 中间件 ×4） |

**端口占用**：

| 端口 | 用途 |
| --- | --- |
| 80 | 301 跳转到 8443 |
| 8443 | 唯一对外入口（Nginx：HTTPS / WSS / 前端页面） |
| 8444 | 网关，仅容器内网，不映射到宿主机 |
| 3306 / 6379 | MySQL / Redis |
| 8848 / 9848 | Nacos |
| 9876 | RocketMQ NameServer |
| 10909 / 10911 / 10912 | RocketMQ Broker |
| 8333 | SeaweedFS S3 API |
| 127.0.0.1:8888 | SeaweedFS Filer UI（仅本机，未鉴权） |
| 127.0.0.1:12535 | SeaweedFS Admin UI（仅本机，用户名 `admin`） |
| 3350 | SFU 内部信令（WebSocket）+ `/healthz` 健康检查 |
| 40000-49999/UDP+TCP | SFU 媒体流 |

### 10.3 启动全部组件

```bash
# 1. 进入部署目录
cd Docker

# 2. 生成 .env 并填写密钥
#    必填: JWT_SECRET / INTERNAL_SECRET
#    建议替换: S3_SECRET_KEY / S3_ADMIN_PASSWORD
cp .env.example .env

# 3. 构建镜像并启动全部容器(首次构建较慢,后端走 Maven 多阶段缓存)
docker compose up -d --build

# 4. 查看状态 / 日志
docker compose ps
docker compose logs -f
```

> 首次启动时，MySQL 容器自动导入 `数据库表文件/im.sql`；`nacos-init` 在 Nacos 就绪后创建命名空间并发布配置与 Sentinel 规则；SeaweedFS 按 `S3_BUCKET` 自动创建 `eim-uploads` 桶。`im-business` 会等 SeaweedFS 健康检查通过后再启动。

### 10.4 访问入口

| 入口 | 地址 | 说明 |
| --- | --- | --- |
| 官网首页 | `http://宿主机IP/` | Vue 3 构建产物 + Nginx，含客户端下载入口 |
| 统一入口 | `https://宿主机IP:8443` | 前端页面 + REST + WSS 同一入口，自签证书需手动信任 |
| Nacos 控制台 | `http://宿主机IP:8848/nacos` | 建议仅内网 / 本机使用 |
| SeaweedFS S3 | `http://宿主机IP:8333` | 桶 `eim-uploads`，凭据见 `.env` |
| SeaweedFS Filer UI | `http://127.0.0.1:8888/buckets/eim-uploads/` | 仅本机，未鉴权 |
| SeaweedFS Admin UI | `http://127.0.0.1:12535` | 仅本机，用户名 `admin`，密码见 `S3_ADMIN_PASSWORD` |

### 10.5 密钥要点（`.env`）

| 变量 | 建议生成方式 |
| --- | --- |
| `JWT_SECRET` | `openssl rand -base64 64`；`im-auth` / `im-business` / `im-gateway` 共用同一值 |
| `INTERNAL_SECRET` | `openssl rand -hex 32` |
| `S3_ACCESS_KEY` / `S3_SECRET_KEY` | SeaweedFS 初始 S3 凭据，同时注入 `im-business` 的 `storage.s3`；生产必须替换 |
| `S3_BUCKET` | 桶名，默认 `eim-uploads` |
| `S3_ADMIN_PASSWORD` | SeaweedFS Admin UI 密码；生产必须替换 |
| `STORAGE_TYPE` | `s3`（默认，使用 SeaweedFS）或 `local` |
| `S3_REGION` | AWS SDK region，默认 `us-east-1` |

可选：`MAIL_USERNAME` / `MAIL_PASSWORD`（163 SMTP）、`AI_API_KEY`（AI 对话）、`BAIDU_AK`（位置共享）、`SFU_ANNOUNCED_IP`。

### 10.6 注意事项

- **直播 / 语音可用性**：浏览器直连 `SFU_ANNOUNCED_IP` 的 UDP 40000-49999 端口接收媒体流——本机演示填 `127.0.0.1`，局域网填宿主机局域网 IP。
- **8443 固定暴露**：前端部分 JS 的 WebSocket 与资源地址指向 `主机名:8443`；网关仅在容器内网提供 `8444` 明文服务，不映射到宿主机。
- **对象存储**：默认 `STORAGE_TYPE=s3`，头像、聊天媒体、广场内容、ZIP 与客户端安装包写入 `eim-uploads` 桶，对外 URL 仍是 `/uploads/**`，由 `im-business` 回源。
- **客户端安装包**：控制台上传的 PC / APP 安装包写入桶内 `exe/{version}/` 与 `apk/{version}/` 目录；官网首页与客户端通过 `/api/public/client-packages/**` 获取版本信息与文件。
- **SeaweedFS 凭据**：`S3_ACCESS_KEY` / `S3_SECRET_KEY` 同时用于初始化和 `storage.s3`，两处由同一组 `.env` 注入。`weed mini` 的初始凭据在首次启动时写入 `seaweedfs-data`，已有数据卷时通过 Admin UI 或 `weed shell` 管理。
- **SeaweedFS 控制台**：Filer UI 未鉴权，Admin UI 有密码，两者默认都只映射到 `127.0.0.1`，不要暴露公网。
- **日志**：文件日志默认关闭；在 Nacos 对应 dataId 把 `im.log.file-enabled` 设为 `true` 后写本地 `los/`，Compose 已给 `im-auth` / `im-business` / `im-gateway` 三个服务共挂 `im-logs:/app/los`（卷内按模块分目录），控制台「日志查询」页因此在 `im-business` 里能读全三个模块；改后重启模块生效。
- **修改配置**：业务配置托管在 Nacos 命名空间 `cyanranye`，改 `Docker/deploy/nacos-config/*.yml` 后重建 `nacos-init` 容器生效。
- **RocketMQ 镜像版本**：`docker-compose.yml` 中 broker.conf 的挂载路径带版本号（`rocketmq-5.3.1/conf/`），更换镜像 tag 时需同步修改。
- **停止 / 清理**：

  ```bash
  docker compose down          # 停止并移除容器(数据卷保留)
  docker compose down -v       # 连数据卷一并删除(慎用,清空所有数据)
  ```

---

## 十一、快速开始

> 需要一条命令拉起全部组件时使用[第十章 Docker Compose 部署](#十docker-compose-部署)。本节为手动源码部署。

### 11.1 环境要求

| 组件 | 版本 |
| --- | --- |
| JDK | 25 |
| Maven | 3.9+ |
| Node.js | 26.13.0 |
| Flutter | 3.50.1（Dart 3.14+，Android SDK 与构建工具链随 Flutter 安装） |
| MySQL | 8.0 |
| Redis | 8.X |
| RocketMQ | 4.x / 5.x（默认 127.0.0.1:9876） |
| Nacos | 2.x / 3.x（注册 + 配置中心） |
| SeaweedFS | 4.51（S3 协议；可用官方二进制或 Docker，也可用 `STORAGE_TYPE=local` 跳过） |

### 11.2 初始化基础设施

1. 启动 MySQL，创建数据库并导入脚本：

   ```bash
   mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS im DEFAULT CHARSET utf8mb4;"
   mysql -uroot -p im < 数据库表文件/im.sql
   ```

   > 脚本里的 `ai_model` 是示例数据。AI 功能需要自备火山方舟 API Key，并把 `ai_model.endpoint_id` 换成自己在方舟控制台创建的推理接入点 ID；不改也不影响其余功能，只是 AI 页面会提示「模型不可用」。

2. 启动 Redis（默认 6379）。

3. 启动 RocketMQ 的 NameServer（9876）与 Broker。

4. 启动 Nacos（8848），按 [`各配置示例/nacos配置.md`](各配置示例/nacos配置.md) 创建以下配置（服务名即 dataId 前缀）：

   | dataId | 对应配置文件 | 服务 |
   | --- | --- | --- |
   | `im-gateway` | `im-gateway.yml` | 网关（8444） |
   | `im-auth` | `im-auth.yml` | 令牌签发（8081） |
   | `im` | `im.yml` | 业务核心（8080） |

   > `spring.config.import` 使用不带后缀的 dataId（`nacos:im` / `nacos:im-auth` / `nacos:im-gateway`）。`im-gateway` 与 `im` 需配置 `jwt.secret-key`，且与 `im-auth` 的值完全一致。

5. 启动 SeaweedFS（S3 模式必需；只用本地盘可跳过并把 `storage.type` 设为 `local`）：

   **方式 A：Docker**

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

   > Admin UI 默认只监听容器内 `127.0.0.1`，Docker 方式需要 `-admin.allowInsecureBind`；`-admin.password` 避免无鉴权控制台暴露。

   **方式 B：Windows / Linux 原生二进制**

   ```powershell
   cd C:\Users\<user>\Documents\SeaweedFS
   $env:AWS_ACCESS_KEY_ID="eimadmin"
   $env:AWS_SECRET_ACCESS_KEY="CHANGE_ME_S3_SECRET"
   $env:S3_BUCKET="eim-uploads"
   .\weed.exe mini -dir="C:\Users\<user>\Documents\SeaweedFS\data"
   ```

   S3 端点为 `http://127.0.0.1:8333`，Admin UI 为 `http://127.0.0.1:12535`。然后在 Nacos 的 `im` 配置中设置：

   ```yaml
   storage:
     type: s3
     s3:
       endpoint: http://127.0.0.1:8333
       access-key: eimadmin
       secret-key: CHANGE_ME_S3_SECRET
       bucket: eim-uploads
   ```

   > 若 `im-business` 在 Docker 中、SeaweedFS 在宿主机，`endpoint` 改为 `http://host.docker.internal:8333`。

### 11.3 启动后端

```bash
# ===== 1. 启动 SFU 流媒体服务 (TypeScript + Node.js + mediasoup) =====
cd sfu-server
npm install
npm run start          # 自动执行 tsc 编译 src/ -> dist/，再运行 dist/server.js（默认 :3350）
# 仅编译不启动：npm run build；类型检查：npm run typecheck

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

**对象存储配置（二选一）**：

- 直接改 Nacos 的 `im` 配置（`storage.type=s3`、endpoint、access-key、secret-key、bucket），重启 `im-business`；
- 或在启动 `im-business` 前设置环境变量（`Docker/deploy/nacos-config/im.yml` 中的 `${...}` 占位符会读取）：

  ```powershell
  $env:STORAGE_TYPE="s3"
  $env:S3_ENDPOINT="http://127.0.0.1:8333"
  $env:S3_ACCESS_KEY="eimadmin"
  $env:S3_SECRET_KEY="CHANGE_ME_S3_SECRET"
  $env:S3_BUCKET="eim-uploads"
  $env:S3_REGION="us-east-1"
  mvn spring-boot:run -pl im-business
  ```

**IDEA 启动提示**：

如果运行 `ImApplication` 报 `Command line is too long`，这是 Windows 命令行 32KB 限制导致的 classpath 过长（当前依赖约 349 个 jar）。在 `Run` → `Edit Configurations` → `Modify options` → `Shorten command line` 选择 `@argfile` 即可。

验证：

- SFU 服务：`http://localhost:3350/healthz` 返回 JSON 健康快照（`status=ok` 即 worker 与端口容量正常；
- Nginx 入口：`https://localhost:8443/nginx-health` 返回 `ok`
- 服务注册：Nacos 控制台服务列表出现 `im-auth`、`im`、`im-gateway`

### 11.4 启动前端（Web）

```bash
cd im-vue
npm install
npm run dev
```

浏览器访问 `https://localhost:5173`（开发环境已启用 HTTPS 与代理）。

### 11.5 启动桌面端（Electron）

```bash
cd desktop
npm install
npm run dev            # 编译到 dist-electron/ 并启动
npm run build          # 仅编译
npm run typecheck      # 类型检查（不产出，strict 零错误）
npm run dist           # 编译并打包 Windows 安装包（输出到 dist/）
```

源码为 TypeScript，`electron-builder` 的入口指向 `dist-electron/main.js`。页面与图标等静态资源（`dialog.html`、`splash.html`、`resources/`）保持在包根目录，统一由 `paths.ts` 通过 `app.getAppPath()` 解析，因此开发态与 asar 内的行为一致。

### 11.6 启动移动端（Flutter）

```bash
cd app
flutter pub get
flutter run            # debug 构建，自动探测局域网网关
```

- debug 与 profile 构建启动时扫描同一网段的 `8443` 网关并缓存探测结果，探测失败时回落到 Android 模拟器宿主地址 `10.0.2.2`；也可通过 `--dart-define=EIM_DEBUG_API_BASE_URL=https://<主机>:8443/` 指定地址。
- release 构建使用 `EIM_PROD_API_BASE_URL`，未指定时为占位地址。构建时可传入实际服务地址：

  ```bash
  flutter build apk --release --dart-define=EIM_PROD_API_BASE_URL=https://im.example.com
  ```

- debug 与 profile 构建放行自签名证书，release 构建校验证书链。
- 生成的 APK 通过控制台「安装包管理」上传到 APP 渠道，官网首页与客户端的版本比对接口从 `client_package` 表读取。

---

## 十二、配置说明

所有服务配置托管在 Nacos 配置中心。

| 配置项 | 说明 |
| --- | --- |
| Nginx `conf/blacklist.conf` | 长期 IP 黑名单（`deny <IP/网段>;`），`nginx -s reload` 生效 |
| Nginx `limit_conn` / `limit_req` | WS 每 IP 并发连接上限（默认 100）与握手速率（默认 50r/s + burst 100） |
| Nginx `api_all` 限流 | `/api/**` 每 IP 总速率默认 `100r/s`（burst 200），兜底防单 IP 打满网关 |
| Nginx `api_refresh` / `api_refresh_all` 限流 | 刷新令牌专项：每 IP `5r/s`（burst 20）+ 全局 `100r/s`（burst 200），无 Cookie 也能打的 `/api/auth/refreshToken` 在入口就地 429；超限统一返回 `{"code":429,...}` 的 R 结构，`nginx -s reload` 生效 |
| `jwt.secret-key` | JWT 签名与本地验签密钥（HS512，建议 64 字节 Base64 随机串）；`im-auth`、`im-gateway`、`im-business` 三处必须一致 |
| `server.port`（网关） | 裸机部署固定 `8444` 并绑 `127.0.0.1`，对外 TLS 由 Nginx `:8443` 承担 |
| `jwt.access-token-expiration` | accessToken 有效期，默认 1800000ms（30min） |
| `jwt.refresh-token-expiration` | refreshToken 有效期，默认 604800000ms（7d） |
| `auth.internal-secret` | 服务间内部密钥，`im-business` 调用 `im-auth` 时携带 |
| `ai.api-key` | 火山方舟 API Key（AI 对话与助手） |
| `ai.timeout-seconds` | 流式响应的 chunk 间隔超时，默认 `60` |
| `baidu.ak` | 百度地图 AK（位置共享） |
| `verify-code.*` | 邮箱验证码：5min 过期、60s 重发间隔、单日上限 10 次 |
| `spring.mail.*` | 163 SMTP 邮件服务 |
| `rocketmq.name-server` | RocketMQ 地址，默认 `127.0.0.1:9876` |
| `spring.data.redis.*` | Redis 地址与连接池 |
| `spring.datasource.*` | MySQL 连接（HikariCP）；URL 建议常开 `rewriteBatchedStatements=true` |
| `storage.type` | `local`（写本地 `uploads/`）或 `s3`（写 SeaweedFS 等 S3 协议存储）；Docker 模板默认 `s3` |
| `storage.s3.endpoint` | S3 端点，容器内 `http://seaweedfs:8333`，本机 `http://127.0.0.1:8333` |
| `storage.s3.access-key` / `secret-key` | S3 凭据，需与 SeaweedFS 启动时的 `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` 一致 |
| `storage.s3.bucket` | 桶名，默认 `eim-uploads`；`auto-create-bucket=true` 时不存在会自动创建 |
| `storage.s3.region` / `path-style` | 自建 S3 协议存储使用 `us-east-1` + `path-style: true` |
| `file.upload-dir` | 本地存储与回退目录，默认 `uploads/` |
| `spring.servlet.multipart.max-file-size` | 单文件上限，默认 `500MB`；业务层另有更小的限制：图片 8MB、语音 4MB、视频 100MB，ZIP 沿用该值 |
| `im.log.level` / `im.log.file-enabled` / `im.log.root`（Nacos） | 日志级别（默认 `INFO`）、文件日志开关（默认 `false`）与日志根目录（默认 `los`），8 小时窗口滚动；三个模块各读自己的 dataId，改后重启模块生效。文件日志只写本地 `los/`（`im.log.root` 可改到统一目录） |
| `ws.world.*` | 扇出参数：`outbound-queue-capacity=64`、`max-drops-before-close=500`、`fanout-workers=128`、`fanout-shards=16` |
| `ws.live.outbound-queue-capacity` | 直播两条频道共用的每连接出站队列容量，默认 `8` |
| `live.danmaku.*` | 弹幕通道：`flush-interval-ms=50`、`max-msg-per-sec=300`、`max-per-frame=20`、`max-buffered-per-window=256` |
| `live.chat.*` | 直播间消息通道：`flush-interval-ms=50`、`max-msg-per-sec=600`、`max-per-frame=40`、`max-buffered-per-window=512` |
| `im.mq.backpressure.*` | MQ 反压总开关与三通道配额；`enabled=false` 退化为直通，指标照常采集 |
| `im.mq.backpressure.lag.*` | 消费 lag 背压：采样间隔、SOFT / HARD 阈值、SOFT 档限速 |
| `contact.cache.*` | 私聊好友关系 Caffeine 缓存：`max-size=200000`、`ttl-seconds=60` |
| `ip-blacklist.*` / `gateway.ip-blacklist.*` | IP 黑名单本地缓存，业务层与网关各一份（键前缀不同，需分别配置）：`cache-ttl-seconds=30`、`cache-max-size=50000`、`loader-threads=8`；改后需重启对应服务 |
| `gateway.refresh-token-gate.*` | 刷新令牌入口闸门：`enabled=true` 时，无 Cookie 或签名不符的 `/api/auth/refreshToken` 请求在网关就地 401（不转发、不写日志）；`per-minute=600` 是同一 IP 每分钟的刷新尝试上限，超限 429。改后需重启网关 |
| `ai.timeout-seconds` / `ai.role.cache.*` / `ai.model.cache.ttl-seconds` | AI 流式调用超时 `60s`；角色信息缓存 `max-size=200`、`ttl-seconds=60`；模型清单缓存 `60s` |
| `sensitive-word.reload-interval-ms` | 敏感词词表周期对账间隔，默认 `300000`（5 分钟）。管理端改词走 Redis 通知即时生效，此项只兜底丢消息/节点重启 |
| `user-ban.expire-cron` | 封禁到期自动解封的 cron，默认 `0 0 0 * * ?`（每天零点） |
| `im.rtc.mode` | 媒体面模式：`native`（内网自建 WebRTC，默认）或 `trtc`（公网腾讯云 TRTC 基础音视频通道）；启动时读取，运行期不切换。远程控屏、直播、语音共用 |
| `im.rtc.sdk-app-id` / `secret-key` | TRTC 应用凭证，仅服务端使用，`secret-key` 不下发前端；缺失自动降级为 native |
| `im.rtc.sig-expire-seconds` | `userSig` 有效期，默认 7200s |
| `im.rtc.room-id-base.*` | 各场景数字房间号基址（`live` / `call` / `voiceroom` / `remote`），四者不可重叠 |
| `im.sfu.url` / `im.sfu.token` | 自建 SFU 内部通道地址与共享密钥；`mode=trtc` 时不建立连接 |
| `im.captcha.*` | 登录图形验证码：`enabled`（关掉即不强制校验）、`image-ttl-seconds=120`（答案有效期）、`code-length=4`、`max-images-per-minute=20`（单 IP 出图限流）。接口 `GET /api/captcha/image` 返回 `captchaId + base64 图片`，登录请求带 `captchaId + captchaCode` 一次性校验 |
| `ws.max-text-buffer-size` / `ws.max-binary-buffer-size` | WS 单连接缓冲区，同时也是单条消息上限。必填，代码不提供默认值，缺失直接启动失败；模板 8192 / 8192（每连接约 119KB）。超限消息以关闭码 1009 断开 |
| `auth.service.url` | `im-auth` 地址，默认 `http://localhost:8081` |
| `cookie.secure` | refreshToken Cookie 的 Secure 属性：`auto`（默认，跟随请求协议 / 反代读 `X-Forwarded-Proto`）、`true`、`false`。前端走 http 时必须为 `auto` 或 `false`，否则 Set-Cookie 被浏览器静默丢弃，表现为「登录成功但刷新后掉登录态」 |
| Sentinel 安装包下载限流 | 网关路由 `client_package_download_route` 限流 `3` 次/秒，规则见 `Docker/deploy/nacos-config/im-gateway-flow-rules.json` |

---

## 十三、安全设计

1. **传输加密与身份认证**：全站经 Nginx `:8443` 以 TLS 1.2/1.3 终结，页面、REST 与 WSS 共用同一入口，报文机密性与完整性由传输层承担；应用层不再对请求体与响应体重复加密，避免同一份数据被加密两次的 CPU 开销。accessToken 30min、refreshToken 7d，前端在剩余不足 10min 时主动预刷新；密码以 BCrypt 散列存储。
2. **分层验签与内部密钥**：HTTP 由网关 `AuthGlobalFilter` 本地验签并注入 `X-Username`，WS 握手由业务 `AuthHandshakeInterceptor` 验签，文件与 AI 接口再经业务拦截器自验并核对身份头；任一步失败即 401 或拒绝握手，校验不产生网络调用。网关同时剥离外部请求伪造的 `X-Internal-Secret`。
3. **上传内容校验**：图片、语音、视频、ZIP 均校验扩展名与文件头是否一致，可执行文件特征（PE / ELF / Mach-O / Java class / 脚本 / OLE 文档）命中即拒，判定在写入对象存储之前完成；管理端安装包上传按渠道只接受 `.exe` 与 `.apk`。
4. **交付侧加固**：`/uploads/**` 统一带 `X-Content-Type-Options: nosniff`，非媒体扩展名强制 `Content-Disposition: attachment`；ZIP 下载固定 `application/octet-stream`，文件名经白名单净化后才进入 `Content-Disposition`。
5. **敏感词过滤（后端全链路）**：基于 Aho-Corasick 在私聊、群聊、世界大厅、扩列、临时聊天室统一打码，前端被绕过时仍有兜底；公开内容与聊天消息的 IP 属地展示仅到省级，异地登录提醒邮件展示省与市且不含 IP，详见[第二章 IP 属地合规](#二ip-属地合规)。
6. **控制台权限**：`/api/admin/**` 由 `AdminAuthInterceptor` 统一校验 token 与启用中的管理员身份，菜单由服务端下发，超管不受授权表约束，停用与移除在下一请求生效。权限范围为页面级，接口不按菜单逐项鉴权，部署时建议配合来源 IP 白名单。
7. **两层 IP 黑名单**：边缘层由 Nginx `deny` 承担长期与批量封禁（reload 生效）；应用层由管理端维护，MySQL 持久化 + Redis 缓存，网关在认证之前解析真实 IP，命中即 403。Redis 异常时 fail-open 放行，保证可用性。
8. **连接标识**：握手阶段记录 `username`、`deviceId` 与客户端真实 IP，业务侧按 `sessionId` 登记每条真实连接，支持多连接识别与顶号治理。
9. **存储与日志边界**：SeaweedFS 桶默认私有，`/uploads/**` 由 `im-business` 回源，ZIP 走独立鉴权下载接口；Filer UI 未鉴权、Admin UI 有密码，两者默认只映射到 `127.0.0.1`，生产环境必须替换 `S3_SECRET_KEY` / `S3_ADMIN_PASSWORD`。文件日志默认关闭，开启后只写本地 `los/`，不进入 SeaweedFS。
10. **密聊的隐私边界**：密聊消息只写 Redis 且 TTL 30 秒，不落 MySQL、不进 RocketMQ（MQ 的 CommitLog 保留 72 小时且没有单条删除接口，与「定时真删」互斥）；勿扰与接收模式在服务端发起阶段校验，直连端点无法绕过；Electron 端开启内容保护使窗口不可被系统截取。该链路的机密性由 TLS 承担，服务端在消息存活的 30 秒内可读明文，Web 端无法阻止系统截图与拍照。

---

## 十四、常见问题

| 问题 | 排查建议 |
| --- | --- |
| WebSocket 连不上（502) | Nginx 在运行但上游不可达：确认两个 `im-business` 实例（8090/8092）已启动，再看 Nginx `logs/error.log` |
| 消息无法跨端送达 | 确认 RocketMQ NameServer 可达，且 `PRIVATE_CHAT_PERSIST` / `GROUP_CHAT` / `GROUP_FANOUT` 的消费者组正常 |
| 上传文件失败 | 先看控制台 `[存储] 当前存储类型`;S3 模式检查 endpoint / S3 凭据 / 桶，local 模式检查 `file.upload-dir` 权限与 `spring.servlet.multipart.max-file-size` |
| 私聊时间整体偏移 8 小时 | 检查 JDBC URL 的 `serverTimezone`;`sent_time` 已按字符串绑定，若仍偏移，确认写入使用的是字符串绑定而非 `Timestamp` |
| 高连接数下 OOM | WS 缓冲区是**按连接预分配**的（与是否收发消息无关):512KB / 1MB 时每连接约占 2.37MB,2,000 连接就是 4.7GB。把 `ws.max-text-buffer-size` / `ws.max-binary-buffer-size` 设为 `8192` / `8192`,每连接约 119KB |
| 启动报缺少 `ws.max-text-buffer-size` | 该配置项必须在 Nacos 的 `im` 配置里显式填写；`Docker/deploy/nacos-config/im.yml` 与 `各配置示例/nacos配置.md` 提供了模板 |
| 建连风暴后服务假死（HTTP 也超时) | `java -jar` 启动时，Spring Boot 嵌套 JAR 的类加载锁会与虚拟线程下的类加载交叉死锁，触发点是 JWT 的 `ServiceLoader` 查找。改用解压目录 `-cp "BOOT-INF/classes;BOOT-INF/lib/*"` 启动，或启动后先手动连一条 WS 预热 |
| 移动端调试无法连接服务 | debug 构建扫描同一网段并连接 `8443`；手机与开发机需处于同一网段且入口可达，也可通过 `--dart-define=EIM_DEBUG_API_BASE_URL` 指定地址 |

------------------------------------------------------------------

<h4 align="center">本项目以 MIT License 发布，可自由使用、修改、分发与商用，只需保留版权声明与许可声明。<h4>

<h4 align="center">仓库欢迎社区参与：使用中遇到的问题、可复现的缺陷、部署与配置上的疑问，都可以通过 Issue 提出。<h4>
