import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/foundation.dart' show kDebugMode;
import 'package:material_ui/material_ui.dart';

import '../../config/api_config.dart';
import '../../data/services/api_client.dart';
import '../../data/services/public_ip_service.dart';
import '../../data/services/session_service.dart';
import '../../theme/app_theme.dart';

/// 世界大厅单条消息。
class _WorldMessage {
  const _WorldMessage({
    required this.id,
    required this.type,
    required this.sender,
    required this.content,
    required this.ipRegion,
    required this.time,
  });

  /// 稳定自增 id，仅用于 ListView 的 key。
  final int id;

  /// sent / received / system
  final String type;

  /// 他人消息的展示名（昵称优先，缺失回退账户号）；自己和系统消息为空。
  final String sender;

  final String content;
  final String ipRegion;
  final String time;
}

/// 世界大厅：全服公开实时聊天。
///
/// 完全对标 Web 端 `views/user/chat/WorldChat.vue`：
///  - 独立的 `/wss/chat` 长连接，握手参数 `token / cip / did / batch=1`；
///  - 服务端合批帧（`frame_batch`）解包后逐条渲染；
///  - 8 分钟应用层心跳 `__ping__`（服务端 10 分钟无读写即断）；
///  - 断线按 1s/2s/4s…60s 指数退避，最多 10 次；
///  - JSON 消息（message/system）与纯文本消息双解析，含 IP 属地；
///  - 消息上限 200 条，超出裁掉最旧的，避免长时间停留内存膨胀。
///
/// 生命周期是本页的关键约束：页面销毁（返回上一页）时立即取消全部定时器、
/// 取消订阅并 `close(1000)` 断开 WSS，同时清空消息列表释放内存；
/// 建连过程中页面被销毁时，迟到返回的 socket 也会被立刻关闭。
class WorldChatPage extends StatefulWidget {
  const WorldChatPage({super.key});

  @override
  State<WorldChatPage> createState() => _WorldChatPageState();
}

class _WorldChatPageState extends State<WorldChatPage> {
  /// 消息保留上限，与 Web 端一致。
  static const int _maxMessages = 200;

  /// 服务端 10 分钟空闲断连，客户端留 2 分钟余量。
  static const Duration _heartbeatInterval = Duration(minutes: 8);

  static const int _maxReconnectAttempts = 10;
  static const int _initialReconnectDelayMs = 1000;
  static const int _maxReconnectDelayMs = 60000;

  /// 危险片段：与 Web 端发送前/渲染前的校验保持一致。
  static final RegExp _dangerous = RegExp(
    r'<script.*?>|</script>|javascript:|onerror=|onload=',
    caseSensitive: false,
  );

  final List<_WorldMessage> _messages = [];
  final ScrollController _scroll = ScrollController();
  final TextEditingController _input = TextEditingController();

  WebSocket? _socket;
  StreamSubscription<dynamic>? _socketSub;
  Timer? _heartbeat;
  Timer? _reconnectTimer;

  /// 同一时刻只允许一次建连，避免「发送失败触发重连」与「定时重连」撞车。
  bool _connecting = false;

  /// 页面已销毁：所有异步回调与定时器据此短路，杜绝内存泄漏。
  bool _disposed = false;

  int _attempts = 0;
  int _seq = 0;
  bool _connected = false;
  String _statusText = '连接服务器中...';
  String _currentUser = '匿名用户';

  @override
  void initState() {
    super.initState();
    _currentUser =
        _usernameFromToken() ??
        SessionService.instance.currentUsername ??
        SessionService.instance.rememberedUsername ??
        '匿名用户';
    unawaited(_connect());
  }

  @override
  void dispose() {
    _disposed = true;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _heartbeat?.cancel();
    _heartbeat = null;
    final sub = _socketSub;
    _socketSub = null;
    unawaited(sub?.cancel());
    final socket = _socket;
    _socket = null;
    _closeQuietly(socket);
    _messages.clear();
    _scroll.dispose();
    _input.dispose();
    super.dispose();
  }

  // ── 连接管理 ────────────────────────────────────────────────────────

  Future<void> _connect() async {
    if (_disposed || _connecting) return;
    _connecting = true;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _setStatus(connected: false, text: '正在连接...');

    WebSocket? socket;
    try {
      // accessToken 只有 30 分钟，重连时很可能已经过期，先静默续期再握手。
      final token = SessionService.instance.accessToken ?? '';
      if (token.isEmpty || TokenRefresher.needsProactiveRefresh()) {
        await TokenRefresher.run();
      }
      if (_disposed) return;
      // 冷启动/登出态下没有可用凭证，直接给出提示，不再做注定失败的重连。
      if ((SessionService.instance.accessToken ?? '').isEmpty) {
        _setStatus(connected: false, text: '登录状态已失效');
        return;
      }

      // 同一时刻只保留一条世界频道连接。
      final previous = _socket;
      if (previous != null) {
        _socket = null;
        unawaited(_socketSub?.cancel());
        _socketSub = null;
        _heartbeat?.cancel();
        _heartbeat = null;
        try {
          await previous.close(1000);
        } catch (_) {
          // 已在关闭中，忽略
        }
      }
      if (_disposed) return;

      socket = await WebSocket.connect(_buildWsUrl());
      // 建连期间用户已离开本页：立即断开，不能留下一条无人回收的连接。
      if (_disposed) {
        _closeQuietly(socket);
        return;
      }

      _socket = socket;
      _attempts = 0;
      _setStatus(connected: true, text: '已连接至服务器');
      _startHeartbeat(socket);
      _socketSub = socket.listen(
        _onRawFrame,
        onDone: () => _onSocketClosed(socket!),
        onError: (Object _) => _onSocketFailed(socket!),
        cancelOnError: true,
      );
    } catch (e) {
      if (_disposed) return;
      // 建连/挂载失败时把可能已产生的半成品连接与定时器一并回收。
      unawaited(_socketSub?.cancel());
      _socketSub = null;
      _heartbeat?.cancel();
      _heartbeat = null;
      _closeQuietly(socket);
      _socket = null;
      _setStatus(connected: false, text: '连接错误');
      if (kDebugMode) {
        // ignore: avoid_print
        print('[WorldChat] 连接失败: $e');
      }
      _scheduleReconnect();
    } finally {
      _connecting = false;
    }
  }

  /// 握手地址：与 Web 端 `buildWsUrl` 保持同一拼装方式。
  ///
  /// 不做 URL 编码 —— 后端 `AuthHandshakeInterceptor` 手工 split('&') 解析，
  /// JWT 只含 URL 安全字符，原样拼接与 Web 端一致。
  String _buildWsUrl() {
    final parsed = Uri.parse(ApiConfig.baseUrl);
    final scheme = parsed.scheme == 'http' ? 'ws' : 'wss';
    final host = parsed.host;
    final port = parsed.hasPort && parsed.port != 0 ? parsed.port : 8443;
    final params = <String, String>{
      'token': SessionService.instance.accessToken ?? '',
      if ((PublicIpService.instance.cached ?? '').isNotEmpty)
        'cip': PublicIpService.instance.cached!,
      if ((SessionService.instance.deviceId ?? '').isNotEmpty)
        'did': SessionService.instance.deviceId!,
      'batch': '1',
    };
    final query = params.entries
        .map((entry) => '${entry.key}=${entry.value}')
        .join('&');
    return '$scheme://$host:$port/wss/chat?$query';
  }

  void _startHeartbeat(WebSocket socket) {
    _heartbeat?.cancel();
    _heartbeat = Timer.periodic(_heartbeatInterval, (_) {
      if (_disposed || !identical(socket, _socket)) return;
      if (socket.readyState != WebSocket.open) return;
      try {
        socket.add('__ping__');
      } catch (_) {
        // 发送失败由 onDone / onError 统一走重连
      }
    });
  }

  /// 连接关闭：仅处理「当前这条连接」，旧连接/销毁后的回调直接忽略。
  void _onSocketClosed(WebSocket socket) {
    if (!identical(socket, _socket)) return;
    _socket = null;
    _socketSub = null;
    _heartbeat?.cancel();
    _heartbeat = null;
    if (_disposed) return;

    // 1000 = 正常关闭（页面主动断开等），不做重连。
    if (socket.closeCode == 1000) {
      _setStatus(connected: false, text: '连接已关闭');
      return;
    }
    _setStatus(connected: false, text: '连接断开');
    _scheduleReconnect();
  }

  void _onSocketFailed(WebSocket socket) {
    if (!identical(socket, _socket)) return;
    _socket = null;
    _socketSub = null;
    _heartbeat?.cancel();
    _heartbeat = null;
    if (_disposed) return;
    _setStatus(connected: false, text: '连接错误');
    _scheduleReconnect();
  }

  void _scheduleReconnect() {
    if (_disposed) return;
    if (_attempts >= _maxReconnectAttempts) {
      _setStatus(connected: false, text: '无法连接服务器，请稍后重试');
      return;
    }
    final delayMs = min(
      _initialReconnectDelayMs * pow(2, _attempts).toInt(),
      _maxReconnectDelayMs,
    ).toInt();
    _attempts++;
    _setStatus(
      connected: false,
      text:
          '连接断开，将在 ${(delayMs / 1000).round()} 秒后尝试重连 '
          '($_attempts/$_maxReconnectAttempts)...',
    );
    _reconnectTimer?.cancel();
    _reconnectTimer = Timer(Duration(milliseconds: delayMs), () {
      if (_disposed) return;
      unawaited(_connect());
    });
  }

  // ── 消息解析 ────────────────────────────────────────────────────────

  void _onRawFrame(dynamic data) {
    if (_disposed || data is! String) return;
    if (data == '__pong__' || data == 'pong') return;

    // 合批帧：一帧里装了多条消息，解包后逐条交给原有处理。
    if (data.contains('"type":"frame_batch"')) {
      try {
        final decoded = jsonDecode(data);
        if (decoded is Map && decoded['items'] is List) {
          for (final item in decoded['items'] as List) {
            if (item is Map) {
              _addJsonMessage(
                item.map((key, value) => MapEntry(key.toString(), value)),
              );
            }
          }
          return;
        }
      } catch (_) {
        // 解析失败时按单帧处理，与 Web 端一致
      }
    }

    final parsed = _tryParseJson(data);
    if (parsed != null) {
      _addJsonMessage(parsed);
      return;
    }
    _addPlainMessage(data);
  }

  Map<String, dynamic>? _tryParseJson(String raw) {
    try {
      final decoded = jsonDecode(raw);
      if (decoded is Map && decoded['type'] != null) {
        return decoded.map((key, value) => MapEntry(key.toString(), value));
      }
    } catch (_) {
      // 纯文本消息
    }
    return null;
  }

  void _addJsonMessage(Map<String, dynamic> frame) {
    final type = frame['type']?.toString() ?? '';
    // 忽略服务端控制类消息（如 kick），世界频道只渲染用户消息与系统消息。
    if (type != 'message' && type != 'system') return;

    final isSystem = type == 'system';
    final sender = frame['sender']?.toString() ?? '';
    final isMine = !isSystem && sender == _currentUser;

    var content = frame['content']?.toString() ?? '';
    if (_dangerous.hasMatch(content)) {
      content = '请不要XSS攻击，当前脚本已失效';
    }
    content = _decodeHtmlEntities(content);

    final nickname = frame['senderNickname']?.toString() ?? '';
    final label = nickname.isNotEmpty ? nickname : sender;
    final time = frame['time']?.toString() ?? '';

    _append(
      type: isSystem ? 'system' : (isMine ? 'sent' : 'received'),
      sender: isSystem || isMine ? '' : label,
      content: content,
      ipRegion: frame['ipRegion']?.toString() ?? '',
      time: time.isEmpty ? _nowTime() : time,
    );
  }

  /// 纯文本协议兜底（与 Web 端保持一致，服务端正常不会下发）。
  void _addPlainMessage(String raw) {
    var malicious = false;
    var display = raw;
    if (_dangerous.hasMatch(raw)) {
      malicious = true;
      display = '请不要XSS攻击，当前脚本已失效';
    }
    display = _decodeHtmlEntities(display);

    final isSystem = raw.startsWith('[系统]');
    final isMine = !isSystem && raw.startsWith('$_currentUser:');

    if (isSystem) {
      final tail = malicious ? ' （$_currentUser，请不要XSS攻击，当前脚本已失效）' : '';
      _append(
        type: 'system',
        sender: '',
        content: '$display$tail',
        ipRegion: '',
        time: _nowTime(),
      );
      return;
    }

    if (isMine) {
      final body = display.replaceFirst(
        RegExp('^${RegExp.escape(_currentUser)}:\\s*'),
        '',
      );
      _append(
        type: 'sent',
        sender: '',
        content: body,
        ipRegion: '',
        time: _nowTime(),
      );
      return;
    }

    final colon = raw.indexOf(':');
    final sender = colon > -1 ? raw.substring(0, colon) : raw;
    final body = display.replaceFirst(RegExp(r'^[^:]+:\s*'), '');
    _append(
      type: 'received',
      sender: _decodeHtmlEntities(sender),
      content: body,
      ipRegion: '',
      time: _nowTime(),
    );
  }

  void _append({
    required String type,
    required String sender,
    required String content,
    required String ipRegion,
    required String time,
  }) {
    if (_disposed) return;
    // 只保留最近 200 条，避免长时间停留内存与渲染节点无限增长。
    if (_messages.length >= _maxMessages) {
      _messages.removeRange(0, _messages.length - _maxMessages + 1);
    }
    _messages.add(
      _WorldMessage(
        id: ++_seq,
        type: type,
        sender: sender,
        content: content,
        ipRegion: ipRegion,
        time: time,
      ),
    );
    if (!mounted) return;
    setState(() {});
    _scrollToBottom();
  }

  void _scrollToBottom() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_disposed || !mounted || !_scroll.hasClients) return;
      _scroll.jumpTo(_scroll.position.maxScrollExtent);
    });
  }

  // ── 发送 ────────────────────────────────────────────────────────────

  void _send() {
    final raw = _input.text.trim();
    if (raw.isEmpty) return;

    if (_dangerous.hasMatch(raw)) {
      _showToast('请不要XSS攻击，当前脚本已失效');
      _input.clear();
      return;
    }

    final socket = _socket;
    if (socket != null && socket.readyState == WebSocket.open) {
      try {
        socket.add(raw);
        _input.clear();
      } catch (_) {
        _showToast('发送失败，请稍后重试');
      }
      return;
    }

    _showToast('连接已断开，正在尝试重新连接...');
    _scheduleReconnect();
  }

  void _showToast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  void _setStatus({required bool connected, required String text}) {
    if (_disposed) return;
    if (_connected == connected && _statusText == text) return;
    if (!mounted) {
      _connected = connected;
      _statusText = text;
      return;
    }
    setState(() {
      _connected = connected;
      _statusText = text;
    });
  }

  // ── 工具 ────────────────────────────────────────────────────────────

  String? _usernameFromToken() {
    try {
      final token = SessionService.instance.accessToken;
      if (token == null || token.isEmpty) return null;
      final parts = token.split('.');
      if (parts.length != 3) return null;
      final payload = jsonDecode(
        utf8.decode(base64Url.decode(base64Url.normalize(parts[1]))),
      );
      if (payload is Map) {
        final sub = payload['sub']?.toString();
        if (sub != null && sub.isNotEmpty) return sub;
      }
    } catch (_) {
      // token 结构异常时回退本地记录的账户号
    }
    return null;
  }

  /// 后端 `StringEscapeUtils.escapeHtml4` 之后的展示还原。
  /// 与 Web 端 `v-html` 的最终视觉效果一致。
  static String _decodeHtmlEntities(String input) {
    return input
        .replaceAll('&lt;', '<')
        .replaceAll('&gt;', '>')
        .replaceAll('&quot;', '"')
        .replaceAll('&#39;', "'")
        .replaceAll('&#x27;', "'")
        .replaceAll('&amp;', '&');
  }

  static String _nowTime() {
    final now = DateTime.now();
    final hour = now.hour.toString().padLeft(2, '0');
    final minute = now.minute.toString().padLeft(2, '0');
    return '$hour:$minute';
  }

  void _closeQuietly(WebSocket? socket) {
    if (socket == null) return;
    try {
      socket.close(1000);
    } catch (_) {
      // 已在关闭中，忽略
    }
  }

  // ── 构建 ────────────────────────────────────────────────────────────

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFFF4F6FA),
      body: SafeArea(
        bottom: false,
        child: Column(
          children: [
            _header(),
            Expanded(child: _messageList()),
            _inputBar(),
          ],
        ),
      ),
    );
  }

  Widget _header() {
    return Container(
      height: 52,
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(bottom: BorderSide(color: Color(0xFFEDF1F7))),
      ),
      child: Row(
        children: [
          IconButton(
            onPressed: () => Navigator.of(context).maybePop(),
            icon: const Icon(
              Icons.arrow_back_ios_new,
              size: 18,
              color: AppTheme.textPrimary,
            ),
            tooltip: '返回',
          ),
          const Text(
            '世界大厅',
            style: TextStyle(
              fontSize: 17,
              fontWeight: FontWeight.w600,
              color: AppTheme.textPrimary,
            ),
          ),
          Expanded(
            child: Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: [
                Container(
                  width: 8,
                  height: 8,
                  decoration: BoxDecoration(
                    color: _connected
                        ? const Color(0xFF34A853)
                        : const Color(0xFFD93025),
                    shape: BoxShape.circle,
                  ),
                ),
                const SizedBox(width: 6),
                Flexible(
                  child: Text(
                    _statusText,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.right,
                    style: const TextStyle(
                      fontSize: 11.5,
                      color: Color(0xFF7B879C),
                    ),
                  ),
                ),
                const SizedBox(width: 14),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _messageList() {
    if (_messages.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 32),
          child: Text(
            _connected ? '还没有消息，来说第一句吧' : '正在连接世界大厅...',
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 12.5, color: Color(0xFF9AA6BC)),
          ),
        ),
      );
    }
    return ListView.builder(
      controller: _scroll,
      padding: const EdgeInsets.fromLTRB(12, 12, 12, 16),
      itemCount: _messages.length,
      itemBuilder: (context, index) => _messageTile(_messages[index]),
    );
  }

  Widget _messageTile(_WorldMessage message) {
    if (message.type == 'system') {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 8, horizontal: 12),
        child: Center(
          child: Container(
            constraints: BoxConstraints(
              maxWidth: MediaQuery.sizeOf(context).width * 0.7,
            ),
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 5),
            decoration: BoxDecoration(
              color: const Color(0x99FFFFFF),
              borderRadius: BorderRadius.circular(10),
            ),
            child: Text(
              message.content,
              textAlign: TextAlign.center,
              style: const TextStyle(fontSize: 11.5, color: Color(0xFF8B98B0)),
            ),
          ),
        ),
      );
    }

    final mine = message.type == 'sent';
    final maxWidth = MediaQuery.sizeOf(context).width * 0.68;
    // 与私聊/群聊气泡保持一致：自己蓝色、对方白底投影，圆角方向对称。
    final radius = BorderRadius.only(
      topLeft: Radius.circular(mine ? 14 : 4),
      topRight: Radius.circular(mine ? 4 : 14),
      bottomLeft: const Radius.circular(14),
      bottomRight: const Radius.circular(14),
    );

    return Padding(
      padding: const EdgeInsets.only(left: 12, right: 12, top: 5, bottom: 5),
      child: Column(
        crossAxisAlignment: mine
            ? CrossAxisAlignment.end
            : CrossAxisAlignment.start,
        children: [
          if (!mine && message.sender.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(left: 4, bottom: 3),
              child: Text(
                message.sender,
                style: const TextStyle(fontSize: 11, color: Color(0xFF8B98B0)),
              ),
            ),
          if (message.ipRegion.isNotEmpty)
            Padding(
              padding: EdgeInsets.only(
                left: mine ? 0 : 4,
                right: mine ? 4 : 0,
                bottom: 3,
              ),
              child: Text(
                'IP属地：${message.ipRegion}',
                style: const TextStyle(fontSize: 10, color: Color(0xFFB0BACD)),
              ),
            ),
          Container(
            constraints: BoxConstraints(maxWidth: maxWidth),
            padding: const EdgeInsets.fromLTRB(12, 8, 12, 7),
            decoration: BoxDecoration(
              color: mine ? const Color(0xFF3D7BFF) : Colors.white,
              borderRadius: radius,
              boxShadow: mine
                  ? null
                  : const [
                      BoxShadow(
                        color: Color(0x0A1E3A5F),
                        blurRadius: 6,
                        offset: Offset(0, 1),
                      ),
                    ],
            ),
            // IntrinsicWidth + stretch：气泡宽度贴合内容，时间右对齐，
            // 不再被 Align 撑满到最大宽度。
            child: IntrinsicWidth(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                    message.content,
                    style: TextStyle(
                      fontSize: 14.5,
                      height: 1.4,
                      color: mine ? Colors.white : AppTheme.textPrimary,
                    ),
                  ),
                  const SizedBox(height: 3),
                  Text(
                    message.time,
                    textAlign: TextAlign.right,
                    style: TextStyle(
                      fontSize: 10,
                      color: mine ? Colors.white70 : const Color(0xFF9AA6BC),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _inputBar() {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFEDF1F7))),
      ),
      child: SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(10, 8, 10, 8),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Row(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Expanded(
                    child: Container(
                      constraints: const BoxConstraints(
                        minHeight: 38,
                        maxHeight: 120,
                      ),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 12,
                        vertical: 2,
                      ),
                      decoration: BoxDecoration(
                        color: const Color(0xFFF4F6FA),
                        borderRadius: BorderRadius.circular(10),
                      ),
                      child: TextField(
                        controller: _input,
                        maxLength: 2000,
                        maxLines: null,
                        minLines: 1,
                        textInputAction: TextInputAction.newline,
                        style: const TextStyle(
                          fontSize: 14,
                          color: AppTheme.textPrimary,
                        ),
                        decoration: const InputDecoration(
                          isDense: true,
                          counterText: '',
                          border: InputBorder.none,
                          enabledBorder: InputBorder.none,
                          focusedBorder: InputBorder.none,
                          contentPadding: EdgeInsets.symmetric(vertical: 9),
                          hintText: '欢迎畅所欲言',
                          hintStyle: TextStyle(
                            fontSize: 13.5,
                            color: Color(0xFFAFB9CB),
                          ),
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 6),
                  _sendButton(),
                ],
              ),
              const SizedBox(height: 3),
              Row(
                mainAxisAlignment: MainAxisAlignment.end,
                children: [
                  ValueListenableBuilder<TextEditingValue>(
                    valueListenable: _input,
                    builder: (context, value, _) => Text(
                      '${value.text.length}/2000',
                      style: const TextStyle(
                        fontSize: 10.5,
                        color: Color(0xFFAFB9CB),
                        fontFeatures: [FontFeature.tabularFigures()],
                      ),
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _sendButton() {
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: _input,
      builder: (context, value, _) {
        final enabled = value.text.trim().isNotEmpty;
        return GestureDetector(
          onTap: enabled ? _send : null,
          child: Container(
            width: 44,
            height: 38,
            decoration: BoxDecoration(
              color: enabled ? AppTheme.primary : const Color(0xFFDDE5F2),
              borderRadius: BorderRadius.circular(10),
            ),
            child: const Icon(
              Icons.send_rounded,
              size: 18,
              color: Colors.white,
            ),
          ),
        );
      },
    );
  }
}
