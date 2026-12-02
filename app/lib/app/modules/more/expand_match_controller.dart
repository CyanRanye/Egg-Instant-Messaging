import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../../config/api_config.dart';
import '../../data/models/api_result.dart';
import '../../data/models/expand_models.dart';
import '../../data/services/api_client.dart';
import '../../data/services/contacts_service.dart';
import '../../data/services/public_ip_service.dart';
import '../../data/services/session_service.dart';

/// 扩列页面的生命周期状态。
enum ExpandPhase { idle, searching, chatting, ended }

/// 扩列业务控制器。
///
/// 性能约定：
/// - 只有结构变化（阶段、对方资料、消息列表、历史、好友状态）才 [notifyListeners]；
/// - 秒级倒计时与排队时长使用独立 [ValueNotifier]，避免整页每秒重建；
/// - 所有定时器、WebSocket、ValueNotifier 在 [dispose] 中统一释放。
class ExpandMatchController extends ChangeNotifier {
  ExpandMatchController({this.onToast});

  static const int _historyLimit = 12;
  static const Duration _heartbeatInterval = Duration(minutes: 8);
  static const Duration _queuePollInterval = Duration(seconds: 6);

  final ContactsService _contacts = ContactsService();
  final void Function(String message)? onToast;

  WebSocket? _socket;
  Timer? _heartbeatTimer;
  Timer? _queueTimer;
  Timer? _waitTimer;
  Timer? _countdownTimer;

  ExpandPhase _phase = ExpandPhase.idle;
  ExpandPartner? _partner;
  String _endReason = 'self';
  bool _disposed = false;

  final List<ExpandChatMessage> _messages = <ExpandChatMessage>[];
  final List<ExpandHistoryEntry> _history = <ExpandHistoryEntry>[];
  final Set<String> _friendSending = <String>{};
  final Set<String> _friendSent = <String>{};

  /// 剩余聊天秒数（3 分钟）。
  final ValueNotifier<int> timeLeft = ValueNotifier<int>(180);

  /// 已等待秒数。
  final ValueNotifier<int> waitSeconds = ValueNotifier<int>(0);

  /// 排队时前方人数；-1 表示已在匹配池中。
  final ValueNotifier<int> queueAhead = ValueNotifier<int>(-1);

  ExpandPhase get phase => _phase;
  ExpandPartner? get partner => _partner;
  List<ExpandChatMessage> get messages => _messages;
  List<ExpandHistoryEntry> get history => _history;
  String get endReason => _endReason;

  bool isFriendSending(String username) => _friendSending.contains(username);
  bool isFriendSent(String username) => _friendSent.contains(username);

  /// 开始匹配。
  Future<void> start({String? expectRegion}) async {
    if (_phase != ExpandPhase.idle || _disposed) return;

    _phase = ExpandPhase.searching;
    _partner = null;
    _endReason = 'self';
    _messages.clear();
    timeLeft.value = 180;
    waitSeconds.value = 0;
    queueAhead.value = -1;
    _notify();

    try {
      final url = await _buildUri(expectRegion: expectRegion);
      if (_disposed || _phase != ExpandPhase.searching) return;

      final socket = await WebSocket.connect(url)
          .timeout(const Duration(seconds: 10));
      if (_disposed || _phase != ExpandPhase.searching) {
        await socket.close();
        return;
      }

      _socket = socket;
      socket.listen(
        _handleFrame,
        onDone: _handleSocketDone,
        onError: (_) => _handleSocketDone(),
        cancelOnError: true,
      );

      _heartbeatTimer = Timer.periodic(_heartbeatInterval, (_) {
        _sendRaw('__ping__');
      });
      _waitTimer = Timer.periodic(const Duration(seconds: 1), (_) {
        if (_phase == ExpandPhase.searching) {
          waitSeconds.value = waitSeconds.value + 1;
        }
      });
      _queueTimer = Timer.periodic(_queuePollInterval, (_) {
        _sendRaw('__QUEUE_STATUS__');
      });
    } catch (_) {
      if (_disposed) return;
      _resetInternal();
      onToast?.call('连接失败，请稍后重试');
      _notify();
    }
  }

  /// 发送一条文本消息。
  bool sendMessage(String text) {
    final value = text.trim();
    if (value.isEmpty || _phase != ExpandPhase.chatting) return false;

    final socket = _socket;
    if (socket == null || socket.readyState != WebSocket.open) {
      onToast?.call('连接已断开，无法发送');
      return false;
    }
    try {
      socket.add(value);
    } catch (_) {
      onToast?.call('消息发送失败');
      return false;
    }

    _messages.add(ExpandChatMessage(text: value, mine: true));
    _notify();
    return true;
  }

  /// 主动结束聊天。
  void endChat() => _finishChat('self');

  /// 取消匹配 / 退出搜索。
  void cancel() {
    if (_phase != ExpandPhase.searching) return;
    _resetInternal();
    _notify();
  }

  /// 回到空闲状态（保留历史记录）。
  void reset() {
    _resetInternal();
    _notify();
  }

  /// 清空历史记录。
  void clearHistory() {
    if (_history.isEmpty) return;
    _history.clear();
    _notify();
  }

  /// 发送好友申请。同一目标重复点击直接忽略。
  Future<void> addFriend(String username) async {
    if (username.isEmpty ||
        _friendSending.contains(username) ||
        _friendSent.contains(username)) {
      return;
    }

    _friendSending.add(username);
    _notify();

    final ApiResult<String> result = await _contacts.sendFriendRequest(
      username,
    );
    if (_disposed) return;

    _friendSending.remove(username);
    if (result.isOk) {
      _friendSent.add(username);
      final message = result.data;
      onToast?.call(
        message != null && message.isNotEmpty ? message : '好友申请已发送',
      );
    } else {
      onToast?.call(result.message);
    }
    _notify();
  }

  Future<String> _buildUri({String? expectRegion}) async {
    // accessToken 只有 30 分钟，握手前先按需续期，避免被鉴权拦截器拒绝。
    final token = SessionService.instance.accessToken ?? '';
    if (token.isEmpty || TokenRefresher.needsProactiveRefresh()) {
      await TokenRefresher.run();
    }

    final base = Uri.parse(ApiConfig.baseUrl);
    final scheme = base.scheme == 'http' ? 'ws' : 'wss';
    final host = base.host;
    final port = base.hasPort && base.port != 0 ? base.port : 8443;

    final cip = PublicIpService.instance.cached ?? '';
    if (cip.isEmpty) {
      // 与 HTTP 层一致：缓存缺失时后台补一次，不阻塞本次匹配。
      unawaited(PublicIpService.instance.refresh());
    }
    final did = SessionService.instance.deviceId ?? '';
    final params = <String, String>{
      'token': SessionService.instance.accessToken ?? '',
      if (cip.isNotEmpty) 'cip': cip,
      if (did.isNotEmpty) 'did': did,
      if (expectRegion != null && expectRegion.isNotEmpty)
        'expectRegion': Uri.encodeQueryComponent(expectRegion),
    };
    final query = params.entries
        .map((entry) => '${entry.key}=${entry.value}')
        .join('&');
    return '$scheme://$host:$port/wss/expand-chat?$query';
  }

  void _handleFrame(dynamic raw) {
    if (_disposed || raw is! String) return;

    if (raw.startsWith('PARTNER_INFO:')) {
      _applyPartnerInfo(raw.substring('PARTNER_INFO:'.length));
    } else if (raw == 'MATCHED') {
      _handleMatched();
    } else if (raw == 'PARTNER_DISCONNECTED') {
      if (_phase == ExpandPhase.chatting) {
        _finishChat('partner');
        onToast?.call('对方已结束聊天');
      }
    } else if (raw.startsWith('MESSAGE:')) {
      if (_phase != ExpandPhase.chatting) return;
      _messages.add(
        ExpandChatMessage(text: raw.substring('MESSAGE:'.length), mine: false),
      );
      _notify();
    } else if (raw.startsWith('QUEUE_POSITION:')) {
      final ahead = int.tryParse(raw.substring('QUEUE_POSITION:'.length));
      if (ahead != null) queueAhead.value = ahead < 0 ? 0 : ahead;
    } else if (raw == 'POOL_ENTERED') {
      queueAhead.value = -1;
    } else if (raw == 'QUEUE_FULL') {
      onToast?.call('当前扩列过于火爆，请稍后再试');
      _resetInternal();
      _notify();
    } else if (raw == 'MATCH_TIMEOUT') {
      onToast?.call('匹配超时，请重新匹配');
      _resetInternal();
      _notify();
    }
  }

  void _applyPartnerInfo(String rawJson) {
    try {
      final map = jsonDecode(rawJson);
      if (map is! Map) return;
      _partner = ExpandPartner.fromJson(Map<String, dynamic>.from(map));
      _notify();
    } catch (_) {
      // 帧异常时保持已有资料，不影响聊天流程。
    }
  }

  void _handleMatched() {
    if (_phase != ExpandPhase.searching) return;

    _phase = ExpandPhase.chatting;
    timeLeft.value = 180;
    _waitTimer?.cancel();
    _waitTimer = null;
    _queueTimer?.cancel();
    _queueTimer = null;

    final name = _partner?.displayName ?? '对方';
    _messages.add(
      ExpandChatMessage(
        text: '已与 $name 开始聊天，3 分钟后可查看资料并加好友',
        mine: false,
        system: true,
      ),
    );
    _recordHistory(_partner);
    _startCountdown();
    _notify();
  }

  void _startCountdown() {
    _countdownTimer?.cancel();
    _countdownTimer = Timer.periodic(const Duration(seconds: 1), (_) {
      final next = timeLeft.value - 1;
      if (next <= 0) {
        timeLeft.value = 0;
        _finishChat('timeout');
      } else {
        timeLeft.value = next;
      }
    });
  }

  void _finishChat(String reason) {
    if (_phase != ExpandPhase.chatting) return;
    _countdownTimer?.cancel();
    _countdownTimer = null;
    _endReason = reason;
    _closeSocket();
    _phase = ExpandPhase.ended;
    _notify();
  }

  void _handleSocketDone() {
    if (_disposed) return;
    _socket = null;
    _heartbeatTimer?.cancel();
    _heartbeatTimer = null;
    _queueTimer?.cancel();
    _queueTimer = null;
    _waitTimer?.cancel();
    _waitTimer = null;

    if (_phase == ExpandPhase.chatting) {
      _finishChat('closed');
    } else if (_phase == ExpandPhase.searching) {
      _resetInternal();
      onToast?.call('连接已断开，请重新匹配');
      _notify();
    }
  }

  void _resetInternal() {
    _closeSocket();
    _countdownTimer?.cancel();
    _countdownTimer = null;
    _phase = ExpandPhase.idle;
    _partner = null;
    _endReason = 'self';
    _messages.clear();
    timeLeft.value = 180;
    waitSeconds.value = 0;
    queueAhead.value = -1;
  }

  void _closeSocket() {
    _heartbeatTimer?.cancel();
    _heartbeatTimer = null;
    _queueTimer?.cancel();
    _queueTimer = null;
    _waitTimer?.cancel();
    _waitTimer = null;

    final socket = _socket;
    _socket = null;
    if (socket == null) return;
    try {
      socket.close();
    } catch (_) {
      // 连接可能已在关闭中。
    }
  }

  void _sendRaw(String frame) {
    final socket = _socket;
    if (socket == null || socket.readyState != WebSocket.open) return;
    try {
      socket.add(frame);
    } catch (_) {
      // 发送失败由 onDone / onError 统一处理。
    }
  }

  void _recordHistory(ExpandPartner? partner) {
    if (partner == null || partner.username.isEmpty) return;
    _history.removeWhere((entry) => entry.partner.username == partner.username);
    _history.insert(
      0,
      ExpandHistoryEntry(partner: partner, matchedAt: DateTime.now()),
    );
    if (_history.length > _historyLimit) {
      _history.removeRange(_historyLimit, _history.length);
    }
  }

  void _notify() {
    if (_disposed) return;
    notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _closeSocket();
    _countdownTimer?.cancel();
    _countdownTimer = null;
    _history.clear();
    timeLeft.dispose();
    waitSeconds.dispose();
    queueAhead.dispose();
    super.dispose();
  }
}
