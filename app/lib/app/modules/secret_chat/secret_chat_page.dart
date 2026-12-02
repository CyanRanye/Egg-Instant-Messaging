import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../data/services/avatar_store.dart';
import '../../data/services/secret_chat_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import '../mine/settings_page.dart';

/// 密聊页：会话列表 + 聊天窗口放在同一个页面内切换（不新开路由）。
///
/// 对标 Web `SecretChat.vue`：
///  - 消息只存内存，30 秒后销毁，不落库、不补发；
///  - 会话由服务端 `session_started / session_ended` 驱动；
///  - 进入页面后消息直接上屏，不再弹提示。
class SecretChatPage extends StatefulWidget {
  const SecretChatPage({
    super.key,
    this.targetUsername = '',
    this.targetNickname = '',
    this.targetAvatar = '',
  });

  /// 从私聊 / 群成员发起时带上的目标；为空表示只看会话列表。
  final String targetUsername;
  final String targetNickname;
  final String targetAvatar;

  @override
  State<SecretChatPage> createState() => _SecretChatPageState();
}

class _SecretChatPageState extends State<SecretChatPage> {
  final SecretChatService _service = SecretChatService.instance;
  final TextEditingController _input = TextEditingController();
  final ScrollController _scroll = ScrollController();

  String? _sessionId;
  bool _starting = false;
  bool _showInfo = false;
  String? _selfEndingSessionId;
  Timer? _ticker;
  Timer? _startTimeout;

  @override
  void initState() {
    super.initState();
    _service.addListener(_onChanged);
    _service.setInSecretChat(true);
    _service.ensureAlive();
    _ticker = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted) setState(() {});
    });
    if (widget.targetUsername.isNotEmpty) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _startWithTarget());
    }
  }

  @override
  void dispose() {
    _startTimeout?.cancel();
    _ticker?.cancel();
    _service.removeListener(_onChanged);
    _service.setInSecretChat(false);
    _input.dispose();
    _scroll.dispose();
    super.dispose();
  }

  void _onChanged() {
    if (!mounted) return;
    final error = _service.consumeError();
    if (error.isNotEmpty) {
      _startTimeout?.cancel();
      _starting = false;
      _toast(error);
    }
    final ended = _service.consumeEnded();
    if (ended != null) {
      if (ended.sessionId == _selfEndingSessionId) {
        _selfEndingSessionId = null;
      } else if (ended.reason.isNotEmpty) {
        _toast(ended.reason);
      }
      if (_sessionId == ended.sessionId) _sessionId = null;
    }
    if (_starting) {
      final session = _service.sessionWithPeer(widget.targetUsername);
      if (session != null) {
        _startTimeout?.cancel();
        _sessionId = session.sessionId;
        _starting = false;
      }
    }
    if (_sessionId != null && _service.sessionById(_sessionId!) == null) {
      _sessionId = null;
    }
    setState(() {});
    if (_sessionId != null) _scrollToBottom();
  }

  void _startWithTarget() {
    final existing = _service.sessionWithPeer(widget.targetUsername);
    if (existing != null) {
      setState(() => _sessionId = existing.sessionId);
      return;
    }
    if (!_service.isEnabled) {
      _toast('你当前未开启密聊接收，请先在设置中开启');
      return;
    }
    final ok = _service.startChat(widget.targetUsername);
    if (!ok) {
      _toast('密聊功能已关闭，请先在设置中开启接收密聊');
      return;
    }
    setState(() => _starting = true);
    _startTimeout?.cancel();
    _startTimeout = Timer(const Duration(seconds: 10), () {
      if (!mounted || !_starting) return;
      setState(() => _starting = false);
      _toast('发起密聊超时，请稍后重试');
    });
  }

  void _scrollToBottom() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!_scroll.hasClients) return;
      _scroll.jumpTo(_scroll.position.maxScrollExtent);
    });
  }

  void _toast(String message) {
    if (!mounted || message.isEmpty) return;
    ScaffoldMessenger.maybeOf(context)?.showSnackBar(
      SnackBar(
        behavior: SnackBarBehavior.floating,
        backgroundColor: const Color(0xFF16324F),
        content: Text(message),
        duration: const Duration(seconds: 2),
      ),
    );
  }

  void _send() {
    final sessionId = _sessionId;
    if (sessionId == null) return;
    final content = _input.text.trim();
    if (content.isEmpty) return;
    final ok = _service.sendMessage(sessionId, content);
    if (!ok) {
      _toast('密聊连接已断开，请稍后重试');
      return;
    }
    _input.clear();
  }

  void _endSession(SecretChatSession session) {
    _selfEndingSessionId = session.sessionId;
    final ok = _service.endChat(session.sessionId);
    if (!ok) {
      _selfEndingSessionId = null;
      _toast('密聊连接已断开，请稍后重试');
    }
  }

  SecretChatSession? get _currentSession {
    final sessionId = _sessionId;
    if (sessionId == null) return null;
    return _service.sessionById(sessionId);
  }

  @override
  Widget build(BuildContext context) {
    final session = _currentSession;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        if (session != null) {
          setState(() => _sessionId = null);
          return;
        }
        Navigator.of(context).pop();
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        appBar: session == null ? _listAppBar() : _chatAppBar(session),
        body: session == null ? _listBody() : _chatBody(session),
      ),
    );
  }

  AppBar _listAppBar() {
    return AppBar(
      title: const Text('密聊'),
      actions: [
        IconButton(
          tooltip: '密聊说明',
          onPressed: () => setState(() => _showInfo = !_showInfo),
          icon: Icon(
            Icons.info_outline,
            size: 20,
            color: _showInfo ? AppTheme.primary : AppTheme.textSecondary,
          ),
        ),
        const SizedBox(width: 4),
      ],
    );
  }

  AppBar _chatAppBar(SecretChatSession session) {
    return AppBar(
      leading: IconButton(
        tooltip: '返回',
        onPressed: () => setState(() => _sessionId = null),
        icon: const Icon(Icons.arrow_back),
      ),
      titleSpacing: 0,
      title: Row(
        children: [
          EimAvatar(
            name: session.displayName,
            avatar: session.peerAvatar,
            size: 32,
          ),
          const SizedBox(width: 9),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Text(
                  session.displayName,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                    color: AppTheme.textPrimary,
                  ),
                ),
                const Text(
                  '密聊中 · 阅后即焚',
                  style: TextStyle(fontSize: 10.5, color: Color(0xFF34C38F)),
                ),
              ],
            ),
          ),
        ],
      ),
      actions: [
        TextButton(
          onPressed: () => _endSession(session),
          style: TextButton.styleFrom(foregroundColor: const Color(0xFFE5484D)),
          child: const Text('结束会话', style: TextStyle(fontSize: 12.5)),
        ),
        const SizedBox(width: 4),
      ],
    );
  }

  Widget _listBody() {
    if (!_service.isEnabled) return _disabledView();
    if (_starting) return _startingView();

    final sessions = _service.sessions;
    return Column(
      children: [
        if (_showInfo) _infoTip(),
        Expanded(
          child: sessions.isEmpty
              ? _emptySessionsView()
              : ListView.builder(
                  padding: const EdgeInsets.fromLTRB(12, 10, 12, 20),
                  itemCount: sessions.length,
                  itemBuilder: (context, index) =>
                      _sessionTile(sessions[index]),
                ),
        ),
      ],
    );
  }

  Widget _infoTip() {
    return Container(
      width: double.infinity,
      margin: const EdgeInsets.fromLTRB(12, 10, 12, 0),
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
      decoration: BoxDecoration(
        color: const Color(0xFFF1F5FD),
        borderRadius: BorderRadius.circular(10),
      ),
      child: const Text(
        '密聊消息不保存历史，发送 30 秒后自动销毁；'
        '从好友私聊或群成员列表点击锁形按钮发起。',
        style: TextStyle(fontSize: 11.5, height: 1.7, color: Color(0xFF5A6270)),
      ),
    );
  }

  Widget _sessionTile(SecretChatSession session) {
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: const Color(0xFFEDF1F7)),
      ),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: () {
          setState(() => _sessionId = session.sessionId);
          _scrollToBottom();
        },
        child: Padding(
          padding: const EdgeInsets.fromLTRB(12, 11, 6, 11),
          child: Row(
            children: [
              EimAvatar(
                name: session.displayName,
                avatar: session.peerAvatar,
                size: 44,
              ),
              const SizedBox(width: 11),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            session.displayName,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 14.5,
                              fontWeight: FontWeight.w600,
                              color: AppTheme.textPrimary,
                            ),
                          ),
                        ),
                        Text(
                          _formatTime(session.time),
                          style: const TextStyle(
                            fontSize: 10.5,
                            color: Color(0xFFB0B9CA),
                          ),
                        ),
                        const SizedBox(width: 8),
                      ],
                    ),
                    const SizedBox(height: 3),
                    const Row(
                      children: [
                        Icon(
                          Icons.lock_outline,
                          size: 11,
                          color: Color(0xFF9AA8BF),
                        ),
                        SizedBox(width: 3),
                        Text(
                          '密聊中 · 阅后即焚',
                          style: TextStyle(
                            fontSize: 11.5,
                            color: Color(0xFF9AA8BF),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              IconButton(
                tooltip: '断开会话',
                onPressed: () => _endSession(session),
                icon: const Icon(Icons.close, size: 17),
                color: const Color(0xFFC2CCDE),
                visualDensity: VisualDensity.compact,
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _disabledView() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 40),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              width: 64,
              height: 64,
              decoration: const BoxDecoration(
                color: Color(0xFFEFF4FF),
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.lock_outline,
                size: 26,
                color: AppTheme.primary,
              ),
            ),
            const SizedBox(height: 16),
            const Text(
              '密聊未开启',
              style: TextStyle(
                fontSize: 15,
                fontWeight: FontWeight.w600,
                color: AppTheme.textPrimary,
              ),
            ),
            const SizedBox(height: 8),
            const Text(
              '开启密聊接收后，才能发起或接收阅后即焚的密聊消息。',
              textAlign: TextAlign.center,
              style: TextStyle(
                fontSize: 12.5,
                height: 1.6,
                color: AppTheme.textSecondary,
              ),
            ),
            const SizedBox(height: 18),
            SizedBox(
              height: 40,
              child: ElevatedButton(
                onPressed: () => showSettingsSheet(context),
                style: ElevatedButton.styleFrom(
                  backgroundColor: AppTheme.primary,
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(10),
                  ),
                ),
                child: const Text(
                  '去设置开启',
                  style: TextStyle(
                    fontSize: 13.5,
                    fontWeight: FontWeight.w600,
                    color: Colors.white,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _startingView() {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          const SizedBox(
            width: 22,
            height: 22,
            child: CircularProgressIndicator(strokeWidth: 2.2),
          ),
          const SizedBox(height: 14),
          Text(
            '正在向 ${widget.targetNickname.isNotEmpty ? widget.targetNickname : widget.targetUsername} 发起密聊…',
            style: const TextStyle(
              fontSize: 12.5,
              color: AppTheme.textSecondary,
            ),
          ),
        ],
      ),
    );
  }

  Widget _emptySessionsView() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 40),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              width: 58,
              height: 58,
              decoration: const BoxDecoration(
                color: Color(0xFFF2F5FA),
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.lock_outline,
                size: 24,
                color: Color(0xFFB6C1D3),
              ),
            ),
            const SizedBox(height: 14),
            const Text(
              '暂无密聊会话',
              style: TextStyle(
                fontSize: 14.5,
                fontWeight: FontWeight.w500,
                color: AppTheme.textPrimary,
              ),
            ),
            const SizedBox(height: 6),
            const Text(
              '在好友私聊或群成员列表中点击锁形按钮发起密聊',
              textAlign: TextAlign.center,
              style: TextStyle(
                fontSize: 12,
                height: 1.6,
                color: AppTheme.textSecondary,
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _chatBody(SecretChatSession session) {
    final messages = _service.messagesOf(session.sessionId);
    return Column(
      children: [
        Expanded(
          child: messages.isEmpty
              ? const Center(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        Icons.hourglass_bottom,
                        size: 26,
                        color: Color(0xFFC2CCDE),
                      ),
                      SizedBox(height: 10),
                      Text(
                        '发送的消息 30 秒后自动消失',
                        style: TextStyle(
                          fontSize: 12,
                          color: Color(0xFFA6B0C3),
                        ),
                      ),
                    ],
                  ),
                )
              : ListView.builder(
                  controller: _scroll,
                  padding: const EdgeInsets.fromLTRB(14, 14, 14, 8),
                  itemCount: messages.length,
                  itemBuilder: (context, index) =>
                      _messageRow(session, messages[index]),
                ),
        ),
        _composer(),
      ],
    );
  }

  Widget _messageRow(SecretChatSession session, SecretChatMessage message) {
    final mine = message.mine;
    final remaining = message.remainingSeconds;
    final avatarName = mine
        ? (AvatarStore.instance.displayName.isNotEmpty
              ? AvatarStore.instance.displayName
              : '我')
        : session.displayName;
    final avatar = mine ? AvatarStore.instance.avatar : session.peerAvatar;

    return Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: mine
            ? MainAxisAlignment.end
            : MainAxisAlignment.start,
        children: [
          if (!mine) ...[
            EimAvatar(name: avatarName, avatar: avatar, size: 28),
            const SizedBox(width: 8),
          ],
          Flexible(
            child: Column(
              crossAxisAlignment: mine
                  ? CrossAxisAlignment.end
                  : CrossAxisAlignment.start,
              children: [
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 13,
                    vertical: 9,
                  ),
                  decoration: BoxDecoration(
                    color: mine ? AppTheme.primary : Colors.white,
                    borderRadius: BorderRadius.only(
                      topLeft: const Radius.circular(12),
                      topRight: const Radius.circular(12),
                      bottomLeft: Radius.circular(mine ? 12 : 4),
                      bottomRight: Radius.circular(mine ? 4 : 12),
                    ),
                    border: mine
                        ? null
                        : Border.all(color: const Color(0xFFEDF1F7)),
                  ),
                  child: Text(
                    message.content,
                    style: TextStyle(
                      fontSize: 14,
                      height: 1.55,
                      color: mine ? Colors.white : AppTheme.textPrimary,
                    ),
                  ),
                ),
                const SizedBox(height: 5),
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(
                      Icons.local_fire_department_outlined,
                      size: 11,
                      color: remaining <= 5
                          ? const Color(0xFFE5484D)
                          : const Color(0xFFB0B9CA),
                    ),
                    const SizedBox(width: 3),
                    Text(
                      '$remaining 秒后销毁',
                      style: TextStyle(
                        fontSize: 10.5,
                        color: remaining <= 5
                            ? const Color(0xFFE5484D)
                            : const Color(0xFFB0B9CA),
                      ),
                    ),
                  ],
                ),
              ],
            ),
          ),
          if (mine) ...[
            const SizedBox(width: 8),
            EimAvatar(name: avatarName, avatar: avatar, size: 28),
          ],
        ],
      ),
    );
  }

  Widget _composer() {
    return Container(
      padding: EdgeInsets.fromLTRB(
        12,
        9,
        12,
        9 + MediaQuery.paddingOf(context).bottom,
      ),
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFE9EDF3), width: 0.5)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          Expanded(
            child: Container(
              constraints: const BoxConstraints(maxHeight: 110),
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 2),
              decoration: BoxDecoration(
                color: const Color(0xFFF5F7FA),
                borderRadius: BorderRadius.circular(12),
              ),
              child: TextField(
                controller: _input,
                minLines: 1,
                maxLines: 4,
                textInputAction: TextInputAction.send,
                onSubmitted: (_) => _send(),
                style: const TextStyle(fontSize: 14, height: 1.5),
                decoration: const InputDecoration(
                  isDense: true,
                  border: InputBorder.none,
                  hintText: '输入密聊内容，消息不保存历史…',
                  hintStyle: TextStyle(fontSize: 13, color: Color(0xFFAFB9CB)),
                  contentPadding: EdgeInsets.symmetric(vertical: 10),
                ),
              ),
            ),
          ),
          const SizedBox(width: 8),
          GestureDetector(
            onTap: _send,
            child: Container(
              width: 40,
              height: 40,
              decoration: BoxDecoration(
                color: AppTheme.primary,
                borderRadius: BorderRadius.circular(12),
              ),
              child: const Icon(
                Icons.send_rounded,
                size: 18,
                color: Colors.white,
              ),
            ),
          ),
        ],
      ),
    );
  }

  String _formatTime(DateTime time) {
    final now = DateTime.now();
    if (now.year == time.year &&
        now.month == time.month &&
        now.day == time.day) {
      return '${time.hour.toString().padLeft(2, '0')}:'
          '${time.minute.toString().padLeft(2, '0')}';
    }
    return '${time.month}/${time.day}';
  }
}
