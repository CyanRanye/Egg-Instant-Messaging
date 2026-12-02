import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:get_storage/get_storage.dart';

import 'api_client.dart';
import 'app_lifecycle_service.dart';
import 'chat_hub.dart';
import 'session_service.dart';
import 'system_notification_service.dart';

/// 密聊接收模式：不接收 / 只接收好友 / 接收所有。
const String kSecretReceiveNone = 'none';
const String kSecretReceiveFriends = 'friends';
const String kSecretReceiveAll = 'all';

/// 密聊消息提示：弹窗 / 完全静默。
const String kSecretPopupOn = 'popup';
const String kSecretPopupSilent = 'silent';

/// 一条密聊会话。
///
/// 会话只存在于内存：服务端不落库，消息 30 秒 TTL，页面关闭即消失。
class SecretChatSession {
  const SecretChatSession({
    required this.sessionId,
    required this.peer,
    required this.peerNickname,
    required this.peerAvatar,
    required this.time,
  });

  final String sessionId;
  final String peer;
  final String peerNickname;
  final String peerAvatar;
  final DateTime time;

  String get displayName => peerNickname.isNotEmpty ? peerNickname : peer;

  SecretChatSession copyWith({DateTime? time}) {
    return SecretChatSession(
      sessionId: sessionId,
      peer: peer,
      peerNickname: peerNickname,
      peerAvatar: peerAvatar,
      time: time ?? this.time,
    );
  }
}

/// 一条密聊消息（阅后即焚）。
class SecretChatMessage {
  const SecretChatMessage({
    required this.id,
    required this.sessionId,
    required this.sender,
    required this.content,
    required this.time,
    required this.expiresAt,
  });

  final String id;
  final String sessionId;
  final String sender;
  final String content;
  final DateTime time;
  final DateTime expiresAt;

  bool get mine => sender == (SessionService.instance.currentUsername ?? '');

  /// 剩余销毁秒数，用于气泡下方的倒计时。
  int get remainingSeconds {
    final ms = expiresAt.difference(DateTime.now()).inMilliseconds;
    if (ms <= 0) return 0;
    return (ms + 999) ~/ 1000;
  }
}

/// 密聊状态中心（对标 Web `stores/secretChat.js`）。
///
/// - 常驻一条 `/wss/secret-chat`：接收模式为 none 时永不建立；
/// - 会话由服务端 `session_started / session_ended` 驱动；
/// - 消息只留内存，30 秒后自动销毁，不落库、不补发、不写本地历史；
/// - 提示门控：消息页 / 聊天窗口内不弹；后台走系统通知；密聊页内直接上屏。
class SecretChatService extends ChangeNotifier {
  SecretChatService._();

  static final SecretChatService instance = SecretChatService._();

  static const _receiveKey = 'eim.secret-chat.receive-mode';
  static const _popupKey = 'eim.secret-chat.popup-mode';
  static const _maxReconnectAttempts = 5;
  static const _baseReconnectDelay = Duration(seconds: 3);

  final GetStorage _box = GetStorage();
  final ApiClient _api = ApiClient();

  String _receiveMode = kSecretReceiveNone;
  String _popupMode = kSecretPopupOn;

  final List<SecretChatSession> _sessions = <SecretChatSession>[];
  final Map<String, List<SecretChatMessage>> _messages =
      <String, List<SecretChatMessage>>{};
  final Map<String, Timer> _burnTimers = <String, Timer>{};

  /// 全局「有新的密聊消息」提示（固定文案，不含发送者与正文）。
  final ValueNotifier<bool> popupVisible = ValueNotifier<bool>(false);
  final ValueNotifier<bool> connected = ValueNotifier<bool>(false);

  WebSocket? _socket;
  Timer? _reconnectTimer;
  Timer? _popupTimer;
  int _attempts = 0;
  bool _connecting = false;
  bool _stopped = false;
  bool _inSecretChat = false;
  Map<String, dynamic>? _pendingStart;

  String _lastError = '';
  String? _endedSessionId;
  String _endedReason = '';

  String get receiveMode => _receiveMode;
  String get popupMode => _popupMode;
  bool get isEnabled => _receiveMode != kSecretReceiveNone;
  bool get inSecretChat => _inSecretChat;

  List<SecretChatSession> get sessions =>
      List<SecretChatSession>.unmodifiable(_sessions);

  SecretChatSession? sessionById(String sessionId) {
    for (final session in _sessions) {
      if (session.sessionId == sessionId) return session;
    }
    return null;
  }

  SecretChatSession? sessionWithPeer(String peer) {
    for (final session in _sessions) {
      if (session.peer == peer) return session;
    }
    return null;
  }

  /// 当前会话中尚未过期的消息。
  List<SecretChatMessage> messagesOf(String sessionId) {
    final now = DateTime.now();
    return (_messages[sessionId] ?? const <SecretChatMessage>[])
        .where((message) => message.expiresAt.isAfter(now))
        .toList();
  }

  /// 读取本地偏好（冷启动先按本地渲染，服务端值随后覆盖）。
  void loadLocal() {
    final receive = _box.read<String>(_receiveKey);
    final popup = _box.read<String>(_popupKey);
    _receiveMode =
        const [
          kSecretReceiveNone,
          kSecretReceiveFriends,
          kSecretReceiveAll,
        ].contains(receive)
        ? receive!
        : kSecretReceiveNone;
    _popupMode = popup == kSecretPopupSilent
        ? kSecretPopupSilent
        : kSecretPopupOn;
    notifyListeners();
  }

  /// 登录后调用：同步服务端偏好，并按接收模式决定是否接入密聊 WSS。
  Future<void> start() async {
    _stopped = false;
    loadLocal();
    await refreshPreferences();
    if (_receiveMode == kSecretReceiveNone) {
      _closeSocket();
      return;
    }
    await _connect();
  }

  /// 登出 / 被顶号：断开连接并清空全部内存会话。
  void stop() {
    _stopped = true;
    _closeSocket();
    _pendingStart = null;
    _clearSessions();
    connected.value = false;
    notifyListeners();
  }

  /// 回到前台或发送失败后补连。
  void ensureAlive() {
    if (_stopped || !isEnabled) return;
    if (!SessionService.instance.isLoggedIn) return;
    final socket = _socket;
    if (socket != null && socket.readyState == WebSocket.open) return;
    _attempts = 0;
    unawaited(_connect());
  }

  /// 从服务端拉偏好（登录后调用一次；设置页打开时也可再拉一次）。
  Future<void> refreshPreferences() async {
    if (!SessionService.instance.isLoggedIn) return;
    try {
      final result = await _api.get<dynamic>('/api/v1/secret-chat/preferences');
      final data = result.data;
      if (!result.isOk || data is! Map) return;
      final receive = data['receiveMode']?.toString();
      final popup = data['popupMode']?.toString();
      if (const [
        kSecretReceiveNone,
        kSecretReceiveFriends,
        kSecretReceiveAll,
      ].contains(receive)) {
        _receiveMode = receive!;
        await _box.write(_receiveKey, receive);
      }
      if (popup == kSecretPopupOn || popup == kSecretPopupSilent) {
        _popupMode = popup!;
        await _box.write(_popupKey, popup);
      }
      notifyListeners();
    } catch (_) {
      // 网络异常时继续用本地值，不打断用户。
    }
  }

  /// 切换接收模式：none 时断开 WSS，非 none 时立即接入。
  Future<void> setReceiveMode(String value) async {
    final next =
        const [
          kSecretReceiveNone,
          kSecretReceiveFriends,
          kSecretReceiveAll,
        ].contains(value)
        ? value
        : kSecretReceiveNone;
    _receiveMode = next;
    await _box.write(_receiveKey, next);
    if (next == kSecretReceiveNone) {
      _closeSocket();
      _clearSessions();
    }
    notifyListeners();
    // 必须先让服务端记住接收模式再建连：服务端握手时会按偏好再校验一次，
    // 先连后存会被以「已关闭密聊接收」直接关闭。
    await _pushPreferences();
    if (next != kSecretReceiveNone) unawaited(_connect());
  }

  /// 切换消息提示：silent 时立刻收掉正在显示的提示。
  Future<void> setPopupMode(String value) async {
    final next = value == kSecretPopupSilent
        ? kSecretPopupSilent
        : kSecretPopupOn;
    _popupMode = next;
    if (next == kSecretPopupSilent) dismissPopup();
    await _box.write(_popupKey, next);
    notifyListeners();
    await _pushPreferences();
  }

  Future<void> _pushPreferences() async {
    if (!SessionService.instance.isLoggedIn) return;
    try {
      await _api.post<dynamic>(
        '/api/v1/secret-chat/preferences',
        data: {'receiveMode': _receiveMode, 'popupMode': _popupMode},
      );
    } catch (_) {
      // 保存失败静默：本地状态已生效，下次进入设置页会重新同步。
    }
  }

  // ── 会话操作 ──

  /// 发起密聊。返回 false 表示密聊功能本身被关闭。
  ///
  /// 连接尚未建立时先暂存请求，连上后自动补发（对齐 Web）。
  bool startChat(String target) {
    if (!isEnabled || target.isEmpty) return false;
    final clientId = _newClientId();
    final socket = _socket;
    if (socket == null || socket.readyState != WebSocket.open) {
      _pendingStart = {'target': target, 'clientId': clientId};
      unawaited(_connect());
      return true;
    }
    try {
      socket.add(
        jsonEncode({'type': 'start', 'target': target, 'clientId': clientId}),
      );
      return true;
    } catch (_) {
      return false;
    }
  }

  /// 发送密聊消息。本地不预先插入，等服务端回推 `secret_message` 再上屏，
  /// 保证气泡上的销毁倒计时与服务端 TTL 一致。
  bool sendMessage(String sessionId, String content) {
    if (content.isEmpty) return false;
    final socket = _socket;
    if (socket == null || socket.readyState != WebSocket.open) {
      ensureAlive();
      return false;
    }
    try {
      socket.add(
        jsonEncode({
          'type': 'message',
          'sessionId': sessionId,
          'content': content,
          'clientId': _newClientId(),
        }),
      );
      return true;
    } catch (_) {
      return false;
    }
  }

  bool endChat(String sessionId) {
    final socket = _socket;
    if (socket == null || socket.readyState != WebSocket.open) return false;
    try {
      socket.add(jsonEncode({'type': 'end', 'sessionId': sessionId}));
      return true;
    } catch (_) {
      return false;
    }
  }

  /// 进入 / 离开密聊页：页面内消息直接上屏，不再弹提示。
  void setInSecretChat(bool value) {
    _inSecretChat = value;
    if (value) dismissPopup();
  }

  void dismissPopup() {
    _popupTimer?.cancel();
    popupVisible.value = false;
  }

  /// 取一次错误提示（发起失败、对方密聊不在线等），取完即清。
  String consumeError() {
    final message = _lastError;
    _lastError = '';
    return message;
  }

  /// 取一次「会话被结束」事件，取完即清。
  ({String sessionId, String reason})? consumeEnded() {
    final sessionId = _endedSessionId;
    if (sessionId == null) return null;
    _endedSessionId = null;
    final reason = _endedReason;
    _endedReason = '';
    return (sessionId: sessionId, reason: reason);
  }

  // ── WSS ──

  Future<void> _connect() async {
    if (_stopped || _connecting) return;
    if (!isEnabled || !SessionService.instance.isLoggedIn) return;
    final existing = _socket;
    if (existing != null && existing.readyState == WebSocket.open) return;

    _connecting = true;
    try {
      final token = SessionService.instance.accessToken ?? '';
      if (token.isEmpty || TokenRefresher.needsProactiveRefresh()) {
        await TokenRefresher.run();
      }
      final url = await ChatHub.instance.buildUri('/wss/secret-chat');
      final socket = await WebSocket.connect(url);
      if (_stopped || !isEnabled) {
        await socket.close();
        return;
      }
      // 协议层 ping：服务端按读写空闲判断连接存活，2 分钟一次足够。
      socket.pingInterval = const Duration(minutes: 2);
      _socket = socket;
      _attempts = 0;
      connected.value = true;
      _attach(socket);
      _flushPendingStart(socket);
    } catch (e) {
      connected.value = false;
      _scheduleReconnect();
      if (kDebugMode) {
        // ignore: avoid_print
        print('[SecretChat] 连接失败: $e');
      }
    } finally {
      _connecting = false;
    }
  }

  void _attach(WebSocket socket) {
    socket.listen(
      (dynamic data) {
        final frame = _decode(data);
        if (frame == null) return;
        _onFrame(frame);
      },
      onDone: () {
        connected.value = false;
        _socket = null;
        // 服务端在最后一条密聊连接关闭时会删除该用户的全部会话，
        // 本地列表必须同步清空，否则重连后残留的会话发消息必然失败。
        _clearSessions();
        notifyListeners();
        if (!_stopped && isEnabled) _scheduleReconnect();
      },
      onError: (Object error) {
        connected.value = false;
        _socket = null;
        _clearSessions();
        notifyListeners();
        if (!_stopped && isEnabled) _scheduleReconnect();
      },
      cancelOnError: true,
    );
  }

  void _scheduleReconnect() {
    if (_stopped || !isEnabled) return;
    if (_attempts >= _maxReconnectAttempts) return;
    final delay = _baseReconnectDelay * (1 << _attempts);
    _attempts += 1;
    _reconnectTimer?.cancel();
    _reconnectTimer = Timer(delay, () => unawaited(_connect()));
  }

  void _flushPendingStart(WebSocket socket) {
    final pending = _pendingStart;
    if (pending == null) return;
    _pendingStart = null;
    try {
      socket.add(
        jsonEncode({
          'type': 'start',
          'target': pending['target'],
          'clientId': pending['clientId'],
        }),
      );
    } catch (_) {
      // 连接刚断开：由用户重试。
    }
  }

  void _closeSocket() {
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    final socket = _socket;
    _socket = null;
    connected.value = false;
    if (socket != null) {
      try {
        socket.close();
      } catch (_) {}
    }
  }

  // ── 下行帧 ──

  void _onFrame(Map<String, dynamic> frame) {
    switch (frame['type']) {
      case 'session_started':
        _upsertSession(frame);
        notifyListeners();
      case 'session_ended':
        final sessionId = (frame['sessionId'] ?? '').toString();
        if (sessionId.isEmpty) return;
        _endedSessionId = sessionId;
        _endedReason = (frame['reason'] ?? '').toString();
        _removeSession(sessionId);
        notifyListeners();
      case 'secret_message':
        final message = _cacheMessage(frame);
        if (message == null) return;
        _touchSession(message.sessionId, message.time);
        notifyListeners();
        if (!message.mine) _notifyIncoming();
      case 'error':
        _lastError = (frame['message'] ?? '密聊操作失败').toString();
        notifyListeners();
      default:
        break;
    }
  }

  void _upsertSession(Map<String, dynamic> frame) {
    final sessionId = (frame['sessionId'] ?? '').toString();
    if (sessionId.isEmpty) return;
    final item = SecretChatSession(
      sessionId: sessionId,
      peer: (frame['peer'] ?? '').toString(),
      peerNickname: (frame['peerNickname'] ?? '').toString(),
      peerAvatar: (frame['peerAvatar'] ?? '').toString(),
      time: DateTime.now(),
    );
    final index = _sessions.indexWhere((s) => s.sessionId == sessionId);
    if (index >= 0) {
      _sessions[index] = item;
    } else {
      _sessions.insert(0, item);
    }
  }

  void _touchSession(String sessionId, DateTime time) {
    final index = _sessions.indexWhere((s) => s.sessionId == sessionId);
    if (index < 0) return;
    _sessions[index] = _sessions[index].copyWith(time: time);
  }

  SecretChatMessage? _cacheMessage(Map<String, dynamic> frame) {
    final sessionId = (frame['sessionId'] ?? '').toString();
    final id = (frame['id'] ?? '').toString();
    if (sessionId.isEmpty || id.isEmpty) return null;
    final ttl = frame['ttl'] is num ? (frame['ttl'] as num).toInt() : 30;
    final seconds = ttl <= 0 ? 30 : ttl;
    final now = DateTime.now();
    final message = SecretChatMessage(
      id: id,
      sessionId: sessionId,
      sender: (frame['sender'] ?? '').toString(),
      content: (frame['content'] ?? '').toString(),
      time: now,
      expiresAt: now.add(Duration(seconds: seconds)),
    );
    final list = _messages.putIfAbsent(sessionId, () => <SecretChatMessage>[]);
    if (list.any((item) => item.id == id)) return message;
    list.add(message);
    _burnTimers[id]?.cancel();
    _burnTimers[id] = Timer(Duration(seconds: seconds), () {
      _burnTimers.remove(id);
      final items = _messages[sessionId];
      if (items == null) return;
      items.removeWhere((item) => item.id == id);
      if (items.isEmpty) _messages.remove(sessionId);
      notifyListeners();
    });
    return message;
  }

  void _removeSession(String sessionId) {
    _sessions.removeWhere((session) => session.sessionId == sessionId);
    final items = _messages.remove(sessionId);
    if (items != null) {
      for (final item in items) {
        _burnTimers.remove(item.id)?.cancel();
      }
    }
  }

  void _clearSessions() {
    for (final timer in _burnTimers.values) {
      timer.cancel();
    }
    _burnTimers.clear();
    _messages.clear();
    _sessions.clear();
    dismissPopup();
  }

  /// 新密聊消息的提示策略：
  ///  - 后台：系统通知栏，固定文案，不暴露身份与内容；
  ///  - 前台但正在密聊页 / 消息页 / 聊天窗口：不弹，避免打扰；
  ///  - 其余情况：顶部横幅「有新的密聊消息」，2 秒自动收起。
  void _notifyIncoming() {
    if (_popupMode != kSecretPopupOn) return;
    if (!AppLifecycleService.instance.inForeground) {
      unawaited(
        SystemNotificationService.instance.showMessage(
          id: SystemNotificationService.secretNotificationId,
          title: '密聊',
          body: '有新的密聊消息',
        ),
      );
      return;
    }
    if (_inSecretChat) return;
    if (ChatHub.instance.bannerSuppressed) return;
    popupVisible.value = true;
    _popupTimer?.cancel();
    _popupTimer = Timer(const Duration(seconds: 2), () {
      popupVisible.value = false;
    });
  }

  Map<String, dynamic>? _decode(dynamic data) {
    if (data is! String || data.isEmpty || data == '__ping__') return null;
    try {
      final decoded = jsonDecode(data);
      if (decoded is Map) {
        return decoded.map((key, value) => MapEntry(key.toString(), value));
      }
    } catch (_) {}
    return null;
  }

  String _newClientId() =>
      '${DateTime.now().millisecondsSinceEpoch}-${DateTime.now().microsecondsSinceEpoch % 1000}';
}
