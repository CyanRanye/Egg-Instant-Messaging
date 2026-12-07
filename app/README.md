# EIM App（Flutter 端）打包说明

## ⚠️ 发布前必读：IP 属地合规开关

本项目的 IP 属地功能有一个**硬编码开关**，位置在：

```
lib/app/data/services/public_ip_service.dart
```

文件中的这一行（约第 30 行）：

```dart
static const bool _reportEnabled = true;
```

### 两种模式

| 取值 | 模式 | 行为 | 适用场景 |
| --- | --- | --- | --- |
| `true` | 局域网调试模式（**当前默认**） | 前端向第三方公网 IP 服务查询本机出口 IP，随请求上报给服务器，服务器据此解析 IP 属地 | 仅限内网 / 局域网开发调试 |
| `false` | 生产模式 | 前端**不请求任何第三方 IP 服务、不上报出口 IP**；IP 属地完全由服务器从原生连接 IP（网关 `RemoteAddress` / `X-Forwarded-For`）解析 | **所有对外发布的正式包** |

### 发布前必须做的事

> **默认值是 `true`（局域网调试模式），这是为了方便开发调试 IP 属地功能。**
>
> **打正式包发布给真实用户之前，务必把这一行改为 `false`：**
>
> ```dart
> static const bool _reportEnabled = false;
> ```

## 目录结构

```
app/
├── lib/                        # Dart 源码
│   └── app/data/services/public_ip_service.dart   # IP 上报开关所在文件
├── test/                       # 单元测试
├── assets/                     # 静态资源
├── pubspec.yaml                # Flutter 依赖配置
└── README.md                   # 本文件
```
