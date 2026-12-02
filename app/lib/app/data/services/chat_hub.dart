import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../../config/api_config.dart';
import 'api_client.dart';
import 'public_ip_service.dart';
import 'session_service.dart';

/// 一条在线消息横幅要展示的全部内容。
class ChatBanner {
  const ChatBanner({
    required this.username,
    required this.title,
    required this.content,
    required this.time,
    this.avatar = '',
  });

  /// 对方账户号，点击横幅据此打开会话。
  final String username;
  final String title;
  final String content;
  final DateTime time;
  final String avatar;
}

/// 聊天长连接中枢：私聊一条、群聊一条，全局共享。
///
/// 设计要点（与 Web 端 `PrivateChat.vue` / `GroupChat.vue` 对齐）：
///  - 私聊连接**按账户号投递**，一条连接就能收下所有好友的消息，
///    所以会话列表不需要为每个会话单独建连；
///  - 群聊连接一次只能 `join` 一个群（后端 `handleJoinGroup` 会先离开上一个），
///    因此只在真正打开某个群时建立，离开即 `leave`；
///  - 心跳 8 分钟一次 `__ping__`（服务端 10 分钟无读写即断），
///    连接建立时顺手把在线状态续上；
///  - 断线按 3s / 6s / 12s / 24s / 48s 退避重连，最多 5 次，
///    之后等「回到前台」或「下一次发送失败」再触发，避免后台无限重试。
class ChatHub {
  ChatHub._();

  static final ChatHub instance = ChatHub._();

  /// 私聊下行帧（已解码成 Map）。
  final StreamController<Map<String, dynamic>> _privateFrames =
      StreamController<Map<String, dynamic>>.broadcast();

  /// 群聊下行帧。
  final StreamController<Map<String, dynamic>> _groupFrames =
      StreamController<Map<String, dynamic>>.broadcast();

  /// 连接状态变化，供界面显示「连接中 / 已断开」。
  final ValueNotifier<bool> privateConnected = ValueNotifier<bool>(false);
  final ValueNotifier<bool> groupConnected = ValueNotifier<bool>(false);

  /// 全局消息横幅；null 表示不显示。
  final ValueNotifier<ChatBanner?> banner = ValueNotifier<ChatBanner?>(null);

  Stream<Map<String, dynamic>> get privateFrames => _privateFrames.stream;
  Stream<Map<String, dynamic>> get groupFrames => _groupFrames.stream;

  WebSocket? _privateSocket;
  WebSocket? _groupSocket;

  Timer? _privateHeartbeat;
  Timer? _groupHeartbeat;
  Timer? _privateReconnect;
  Timer? _groupReconnect;
  Timer? _bannerTimer;

  int _privateAttempts = 0;
  int _groupAttempts = 0;

  /// 本连接已订阅的全部群；重连后要逐条重新 join。
  /// 后端扇出引擎支持一条 WS 同时订阅多个群频道，
  /// 所以登录后把「我的群」全部 join，就能在会话列表收到全群消息推送。
  final Set<int> _joinedGroups = <int>{};

  /// 当前正在浏览的群（进聊天页时设置），只用于发消息兜底，不影响订阅。
  int? _currentGroupId;

  /// 主动登出 / 被顶号时置位，阻断所有自动重连。
  bool _stopped = false;

  /// 同一时刻只允许一次建连，避免「发送失败触发重连」和「定时重连」撞车。
  bool _privateConnecting = false;
  bool _groupConnecting = false;

  static const Duration _heartbeatInterval = Duration(minutes: 8);
  static const Duration _baseReconnectDelay = Duration(seconds: 3);
  static const int _maxReconnectAttempts = 5;
  String? _deviceId;

  /// 稳定的设备标识：顶号检测用。
  ///
  /// ⚠️ 必须与登录时上报的 `SessionService.instance.deviceId` 同源！
  /// 后端 markOnline 发现 WS 连接的 did 与当前在线设备不一致时，
  /// 会把这条连接当「被顶掉的旧设备」直接踢掉 —— 曾经因为这里
  /// 用了独立生成的 ID，导致「登录 → WS 连上 → 立刻被踢 → 回登录页」
  /// 的自我顶号死循环。
  String get deviceId {
    final fromSession = SessionService.instance.deviceId;
    if (fromSession != null && fromSession.isNotEmpty) return fromSession;
    // 兜底：SessionService 还没初始化完（理论上来不到这，连接都在登录后）。
    final cached = _deviceId;
    if (cached != null) return cached;
    final generated =
        'and-${DateTime.now().microsecondsSinceEpoch.toRadixString(36)}';
    _deviceId = generated;
    return generated;
  }

  // ── 生命周期 ──

  /// 登录成功后调用：建立私聊长连接。
  Future<void> start() async {
    _stopped = false;
    _privateAttempts = 0;
    await _connectPrivate();
  }

  /// 登出 / 被顶号：断开所有连接，不再重连。
  void stop() {
    _stopped = true;
    _bannerTimer?.cancel();
    banner.value = null;
    _privateReconnect?.cancel();
    _groupReconnect?.cancel();
    _privateHeartbeat?.cancel();
    _groupHeartbeat?.cancel();
    _closeQuietly(_privateSocket);
    _closeQuietly(_groupSocket);
    _privateSocket = null;
    _groupSocket = null;
    _joinedGroups.clear();
    _currentGroupId = null;
    privateConnected.value = false;
    groupConnected.value = false;
  }

  /// 回到前台：连接断了就立即补一次（不等退避计时器）。
  void ensureAlive() {
    if (_stopped || !SessionService.instance.isLoggedIn) return;
    if (_privateSocket == null) {
      _privateAttempts = 0;
      unawaited(_connectPrivate());
    }
    if (_joinedGroups.isNotEmpty && _groupSocket == null) {
      _groupAttempts = 0;
      unawaited(_connectGroup(_joinedGroups.first));
    }
  }

  // ── 私聊 ──

  Future<void> _connectPrivate() async {
    if (_stopped || _privateConnecting) return;
    if (!SessionService.instance.isLoggedIn) return;
    final existing = _privateSocket;
    if (existing != null && existing.readyState == WebSocket.open) {
      return;
    }
    _privateConnecting = true;
    try {
      // 建连前先续期：accessToken 只有 30 分钟，重连时很可能已经过期，
      // 直接连会被握手拦截器拒掉（而且拒绝后照样要重连，白费一轮退避）。
      // 冷启动时内存里可能压根没有 token，也要先静默换一次再连。
      final token = SessionService.instance.accessToken ?? '';
      if (token.isEmpty || TokenRefresher.needsProactiveRefresh()) {
        await TokenRefresher.run();
      }
      final url = await _buildUri('/wss/private-chat');
      final socket = await WebSocket.connect(url);
      if (_stopped) {
        await socket.close();
        return;
      }
      _privateSocket = socket;
      _privateAttempts = 0;
      privateConnected.value = true;
      _attachPrivate(socket);
    } catch (e) {
      privateConnected.value = false;
      await _recoverAfterConnectFailure(private: true);
      if (kDebugMode) {
        // ignore: avoid_print
        print('[ChatHub] 私聊连接失败: $e');
      }
    } finally {
      _privateConnecting = false;
    }
  }

  void _attachPrivate(WebSocket socket) {
    socket.listen(
      (dynamic data) {
        final frame = _decode(data);
        if (frame == null) return;
        // 服务端顶号 / 管理员强制下线前会先发这一帧（SessionRegistry.kickUser）。
        // 连接随后被关闭且会话记录已死，无法自救 —— 走全局会话过期流程，
        // 并把服务端给的原因带给登录页做显式提示（与 Web 端弹窗对齐）。
        if (frame['type'] == 'kick') {
          _handleKicked((frame['reason'] ?? '').toString());
          return;
        }
        if (frame['type'] == 'frame_batch') {
          for (final item in (frame['items'] as List? ?? const [])) {
            if (item is Map) {
              _privateFrames.add(item.map((k, v) => MapEntry(k.toString(), v)));
            }
          }
          return;
        }
        _privateFrames.add(frame);
      },
      onDone: () {
        privateConnected.value = false;
        _privateSocket = null;
        _privateHeartbeat?.cancel();
        if (!_stopped) _scheduleReconnect(private: true);
      },
      onError: (Object error) {
        privateConnected.value = false;
        _privateSocket = null;
        _privateHeartbeat?.cancel();
        if (!_stopped) _scheduleReconnect(private: true);
      },
      cancelOnError: true,
    );
    _startHeartbeat(private: true);
  }

  /// 发一条私聊指令；连接不可用时抛异常，由调用方提示用户。
  void sendPrivate(Map<String, dynamic> payload) {
    final socket = _privateSocket;
    if (socket == null || socket.readyState != WebSocket.open) {
      // 掉线时立刻补建连，消息本身由调用方标记失败并提供重试。
      unawaited(_connectPrivate());
      throw const SocketUnavailable('连接已断开，正在重连…');
    }
    socket.add(jsonEncode(payload));
  }

  bool get privateReady =>
      _privateSocket != null && _privateSocket!.readyState == WebSocket.open;

  // ── 群聊 ──

  /// 进入某个群：确保群连接建立，并订阅该群（追加，不退订其它群）。
  Future<void> joinGroup(int groupId) async {
    _stopped = false;
    _currentGroupId = groupId;
    _joinedGroups.add(groupId);
    if (_groupSocket != null) {
      try {
        sendGroup({'type': 'join', 'groupId': groupId});
        return;
      } catch (_) {
        // 连接是假活，往下走重建。
      }
    }
    _groupAttempts = 0;
    await _connectGroup(groupId);
  }

  /// 登录后批量订阅「我的群」：同一条 WS 发多条 join，后端会累积频道。
  /// 这样即使还没点开任何群，会话列表也能收到所有群的实时消息。
  Future<void> joinGroups(Iterable<int> groupIds) async {
    if (groupIds.isEmpty) return;
    final added = groupIds.where(_joinedGroups.add).toList();
    if (added.isEmpty) return;
    _stopped = false;
    if (_groupSocket == null || _groupSocket!.readyState != WebSocket.open) {
      _groupAttempts = 0;
      await _connectGroup(added.first);
      return;
    }
    for (final groupId in added) {
      sendGroup({'type': 'join', 'groupId': groupId});
    }
  }

  /// 离开群聊页：不再发 leave 退订 —— 订阅要留在后台收会话列表推送。
  /// 只在用户主动删除群会话时才退订指定群。
  void leaveGroup() {
    _currentGroupId = null;
    _groupFrames.add(const {'type': '__left'});
  }

  /// 用户本地删掉群会话时退订该群，避免已删会话被帧反复复活。
  void unsubscribeGroup(int groupId) {
    _joinedGroups.remove(groupId);
    if (_currentGroupId == groupId) _currentGroupId = null;
    final socket = _groupSocket;
    if (socket != null && socket.readyState == WebSocket.open) {
      socket.add(jsonEncode({'type': 'leave', 'groupId': groupId}));
    }
  }

  Future<void> _connectGroup(int groupId) async {
    if (_stopped || _groupConnecting) return;
    if (!SessionService.instance.isLoggedIn) return;
    _groupConnecting = true;
    try {
      final token = SessionService.instance.accessToken ?? '';
      if (token.isEmpty || TokenRefresher.needsProactiveRefresh()) {
        await TokenRefresher.run();
      }
      final url = await _buildUri('/wss/group-chat');
      final socket = await WebSocket.connect(url);
      if (_stopped) {
        await socket.close();
        return;
      }
      _groupSocket = socket;
      _groupAttempts = 0;
      groupConnected.value = true;
      _attachGroup(socket);
      // 重连后重放全部订阅，而不只是当前浏览的群。
      if (_joinedGroups.isEmpty) _joinedGroups.add(groupId);
      for (final id in _joinedGroups) {
        socket.add(jsonEncode({'type': 'join', 'groupId': id}));
      }
    } catch (e) {
      groupConnected.value = false;
      await _recoverAfterConnectFailure(private: false);
      if (kDebugMode) {
        // ignore: avoid_print
        print('[ChatHub] 群聊连接失败: $e');
      }
    } finally {
      _groupConnecting = false;
    }
  }

  void _attachGroup(WebSocket socket) {
    socket.listen(
      (dynamic data) {
        final frame = _decode(data);
        if (frame == null) return;
        if (frame['type'] == 'kick') {
          _handleKicked((frame['reason'] ?? '').toString());
          return;
        }
        if (frame['type'] == 'frame_batch') {
          for (final item in (frame['items'] as List? ?? const [])) {
            if (item is Map) {
              _groupFrames.add(item.map((k, v) => MapEntry(k.toString(), v)));
            }
          }
          return;
        }
        _groupFrames.add(frame);
      },
      onDone: () {
        groupConnected.value = false;
        _groupSocket = null;
        _groupHeartbeat?.cancel();
        if (!_stopped && _joinedGroups.isNotEmpty) {
          _scheduleReconnect(private: false);
        }
      },
      onError: (Object error) {
        groupConnected.value = false;
        _groupSocket = null;
        _groupHeartbeat?.cancel();
        if (!_stopped && _joinedGroups.isNotEmpty) {
          _scheduleReconnect(private: false);
        }
      },
      cancelOnError: true,
    );
    _startHeartbeat(private: false);
  }

  void sendGroup(Map<String, dynamic> payload) {
    final socket = _groupSocket;
    if (socket == null || socket.readyState != WebSocket.open) {
      final groupId =
          _currentGroupId ??
          (_joinedGroups.isEmpty ? null : _joinedGroups.first);
      if (groupId != null) unawaited(_connectGroup(groupId));
      throw const SocketUnavailable('群聊连接已断开，正在重连…');
    }
    socket.add(jsonEncode(payload));
  }

  bool get groupReady =>
      _groupSocket != null && _groupSocket!.readyState == WebSocket.open;

  // ── 横幅 ──

  /// 用户在消息页 / 聊天窗口时不应再弹全局横幅（避免自己正在看的页面被打扰）。
  bool _bannerSuppressed = false;

  bool get bannerSuppressed => _bannerSuppressed;

  void setBannerSuppressed(bool value) {
    if (_bannerSuppressed == value) return;
    _bannerSuppressed = value;
    if (value) dismissBanner();
  }

  /// 弹一条在线消息横幅，2 秒后自动收起。
  void showBanner(ChatBanner data) {
    if (_bannerSuppressed) return;
    _bannerTimer?.cancel();
    banner.value = data;
    _bannerTimer = Timer(const Duration(seconds: 2), () {
      banner.value = null;
    });
  }

  void dismissBanner() {
    _bannerTimer?.cancel();
    banner.value = null;
  }

  // ── 内部工具 ──

  /// 服务端踢下线（顶号 / 管理员强制下线）：refreshToken 已被轮换覆盖或删除，
  /// 本地无法自救。停掉全部重连并走全局会话过期流程（清凭证回登录页）。
  void _handleKicked(String reason) {
    if (kDebugMode) {
      // ignore: avoid_print
      print('[ChatHub] 收到 kick 帧：${reason.isEmpty ? "账号在其他设备登录" : reason}');
    }
    stop();
    // 统一走防重入的通知入口：私聊/群聊/语音同时断时只弹一次下线提醒。
    ApiClient.notifySessionExpired(reason.isEmpty ? '账号在其他设备登录' : reason);
  }

  /// 连接失败后的自救。
  ///
  /// 服务端握手除 JWT 验签外，还要求 Redis 里有会话记录（登录/续期时写入）。
  /// 会话记录被清（另一台设备登出同一账号 / 被顶号 / 服务端清理）后，
  /// JWT 本身仍然有效 —— HTTP 照常可用，但 WS 会被无限拒绝
  /// （后端日志表现为「[WS握手拒绝] 会话已失效」刷屏）。
  ///
  /// 此时唯一自救手段是强制续期一次：
  ///  - 成功：`storeTokens` 已重建会话记录，从退避序列头立刻重连；
  ///  - 明确拒绝：refreshToken 也死了（真登出/被顶号），走全局会话过期流程；
  ///  - 网络不通：按普通指数退避重连。
  Future<void> _recoverAfterConnectFailure({required bool private}) async {
    if (_stopped) return;
    final outcome = await TokenRefresher.run();
    if (_stopped) return;
    switch (outcome) {
      case RefreshOutcome.ok:
        if (private) {
          _privateAttempts = 0;
          _scheduleReconnect(private: true);
        } else {
          _groupAttempts = 0;
          _scheduleReconnect(private: false);
        }
        break;
      case RefreshOutcome.noCredential:
        // 会话记录已死且 refreshToken 也无效（被顶号 / 登出）。回登录页。
        _handleKicked('');
        break;
      case RefreshOutcome.unavailable:
        _scheduleReconnect(private: private);
        break;
    }
  }

  /// 供其它 WSS 端点（密聊）复用同一套地址、token、cip、did 参数。
  Future<String> buildUri(String path) => _buildUri(path);

  Future<String> _buildUri(String path) async {
    final base = ApiConfig.baseUrl;
    final uri = Uri.parse(base);
    final scheme = uri.scheme == 'http' ? 'ws' : 'wss';
    final host = uri.host;
    final port = uri.hasPort && uri.port != 0 ? uri.port : 8443;
    final token = SessionService.instance.accessToken ?? '';
    // 内网部署时网关看不到公网出口 IP，属地要靠客户端上报（与 HTTP 头同源）。
    final cip = PublicIpService.instance.cached ?? '';
    final params = <String, String>{
      'token': token,
      if (cip.isNotEmpty) 'cip': cip,
      'did': deviceId,
      // batch=1 声明支持合批帧，服务端会把同一窗的多条消息合成一帧。
      'batch': '1',
    };
    final query = params.entries
        .map((entry) => '${entry.key}=${entry.value}')
        .join('&');
    return '$scheme://$host:$port$path?$query';
  }

  void _startHeartbeat({required bool private}) {
    final timer = private ? _privateHeartbeat : _groupHeartbeat;
    timer?.cancel();
    final next = Timer.periodic(_heartbeatInterval, (_) {
      try {
        if (private) {
          final socket = _privateSocket;
          if (socket != null && socket.readyState == WebSocket.open) {
            socket.add('__ping__');
          }
        } else {
          final socket = _groupSocket;
          if (socket != null && socket.readyState == WebSocket.open) {
            socket.add('__ping__');
          }
        }
      } catch (_) {
        // 心跳失败由 onDone / onError 统一走重连
      }
    });
    if (private) {
      _privateHeartbeat = next;
    } else {
      _groupHeartbeat = next;
    }
  }

  void _scheduleReconnect({required bool private}) {
    if (_stopped) return;
    final attempts = private ? _privateAttempts : _groupAttempts;
    if (attempts >= _maxReconnectAttempts) {
      // 退避次数用完就先停下，等回前台或下次发送失败再试，
      // 否则后台会一直重试，耗电且刷日志。
      return;
    }
    final timer = private ? _privateReconnect : _groupReconnect;
    timer?.cancel();
    final delay = _baseReconnectDelay * (1 << attempts);
    final next = Timer(delay, () {
      if (private) {
        _privateAttempts++;
        unawaited(_connectPrivate());
      } else {
        _groupAttempts++;
        final groupId =
            _currentGroupId ??
            (_joinedGroups.isEmpty ? null : _joinedGroups.first);
        if (groupId != null) unawaited(_connectGroup(groupId));
      }
    });
    if (private) {
      _privateReconnect = next;
    } else {
      _groupReconnect = next;
    }
  }

  Map<String, dynamic>? _decode(dynamic data) {
    if (data is! String) return null;
    if (data == '__pong__' || data == 'pong') return null;
    try {
      final decoded = jsonDecode(data);
      if (decoded is! Map) return null;
      return decoded.map((k, v) => MapEntry(k.toString(), v));
    } catch (_) {
      return null;
    }
  }

  void _closeQuietly(WebSocket? socket) {
    if (socket == null) return;
    try {
      socket.close(1000);
    } catch (_) {
      // 已在关闭中，忽略
    }
  }
}

/// 连接不可用时抛出，调用方据此把消息标成失败并提供重试。
class SocketUnavailable implements Exception {
  const SocketUnavailable(this.message);

  final String message;

  @override
  String toString() => message;
}
