import 'dart:async';
import 'dart:io';

import 'package:audioplayers/audioplayers.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/services.dart' show HapticFeedback;
import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';
import 'package:record/record.dart';
import 'package:video_player/video_player.dart';

import '../../data/models/chat_models.dart';
import '../../data/models/contact_models.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/chat_api.dart';
import '../../data/services/chat_hub.dart';
import '../../data/services/chat_session.dart';
import '../../data/services/contacts_service.dart';
import '../../data/services/conversation_store.dart';
import '../../data/services/secret_chat_service.dart';
import '../../data/services/session_service.dart';
import '../../data/services/voice_call_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import '../contacts/group_members_page.dart';
import '../contacts/group_settings_page.dart';
import '../contacts/user_profile_page.dart';
import '../secret_chat/secret_chat_page.dart';
import 'widgets/ai_assist_panel.dart';
import 'widgets/chat_message_bubble.dart';

/// 打开聊天窗口需要的全部上下文。
class ChatTarget {
  const ChatTarget({
    required this.kind,
    this.username = '',
    this.groupId,
    this.title = '',
    this.avatar = '',
    this.contactId,
    this.memberCount = 0,
    this.description = '',
  });

  final ChatKind kind;

  /// 私聊：对方账户号。
  final String username;

  /// 群聊：群 id。
  final int? groupId;

  final String title;
  final String avatar;

  /// 私聊：对方数字 id，用于拉历史；为空时会自动补查。
  final int? contactId;

  final int memberCount;
  final String description;

  bool get isGroup => kind == ChatKind.group;

  String get key => isGroup ? 'g:$groupId' : 'p:$username';

  factory ChatTarget.fromConversation(ConversationItem item) {
    return ChatTarget(
      kind: item.kind,
      username: item.username,
      groupId: item.groupId,
      title: item.title,
      avatar: item.avatar,
      contactId: item.contactId,
      memberCount: item.memberCount,
    );
  }
}

/// 聊天窗口：私聊与群聊共用一套骨架。
///
/// 布局刻意保持简单：顶部一行（返回 + 头像 + 名字 + 状态），中间消息流，
/// 底部输入区。所有「次级操作」都在这一层内完成 —— 语音是一条常驻按钮，
/// AI 助手是输入区上方展开的面板，大图是同 Scaffold 内的黑色覆盖层，
/// 全程不新增路由、不弹 dialog/bottomSheet。
class ChatPage extends StatefulWidget {
  const ChatPage({
    super.key,
    required this.target,
    this.embedded = false,
    this.onClose,
  });

  final ChatTarget target;

  /// 内嵌在消息页里（会话列表 → 聊天，横向滑入）。
  final bool embedded;

  /// 内嵌模式下的返回动作，由外层收起当前会话。
  final VoidCallback? onClose;

  @override
  State<ChatPage> createState() => _ChatPageState();
}

class _ChatPageState extends State<ChatPage> {
  static const int _pageSize = 20;
  static const int _maxImageWidth = 1440;

  /// 内存里保留的消息窗口上限。聊天页会一直挂在前台收消息，
  /// 不设上限时长会话的 _messages / _rows 会无限增长，重建成本随之线性上升。
  static const int _maxMessages = 500;

  final ChatApi _api = ChatApi();
  final ChatHub _hub = ChatHub.instance;
  final ConversationStore _store = ConversationStore.instance;
  final ContactsService _contacts = ContactsService();
  final ImagePicker _picker = ImagePicker();

  final List<ChatMessage> _messages = <ChatMessage>[];
  final List<_Row> _rows = <_Row>[];
  final TextEditingController _input = TextEditingController();
  final ScrollController _scroll = ScrollController();
  final FocusNode _inputFocus = FocusNode();

  StreamSubscription<Map<String, dynamic>>? _sub;
  Timer? _toastTimer;
  String _toast = '';

  bool _loading = true;
  bool _hasMore = false;
  bool _loadingMore = false;
  String _error = '';

  late String _self = '';
  int? _selfId;
  int? _contactId;
  late String _title;
  late String _avatar;
  late int _memberCount;
  bool _online = false;

  // 录音：用 MediaCodec 的 AAC（m4a）编码器。设备实测 record 插件的
  // AudioRecord 通路（PCM 流与 WAV 文件两条路）都采不到数据，而走
  // MediaCodec/MediaMuxer 的 aacLc 一直正常，所以固定用 aacLc 直录 m4a。
  // 后端 upload-chat-voice 已放行 .m4a（按 MP4 容器嗅探，与扩展名一致）。
  final AudioRecorder _recorder = AudioRecorder();
  bool _recording = false;
  bool _recordBusy = false;
  bool _willCancelRecord = false;
  int _recordSeconds = 0;
  Timer? _recordTimer;
  Offset? _recordPointerOrigin;
  String? _recordPath;
  DateTime? _recordStartedAt;

  /// 手指是否仍按在录音按钮上（授权是异步的，可能松手比授权更快）。
  bool _recordPressActive = false;

  /// 防止「60 秒自动结束」与「手指松开」重复触发停止。
  bool _recordFinishing = false;

  /// 停止录音后正在上传/发送，此时仍显示录音浮层但改为「正在发送」。
  bool _encodingVoice = false;

  /// 是否处于微信式语音输入模式（输入框替换为「按住 说话」）。
  bool _voiceMode = false;
  final ValueNotifier<double> _recordLevel = ValueNotifier<double>(0);
  final ValueNotifier<int> _recordSecondsTick = ValueNotifier<int>(0);
  StreamSubscription<Amplitude>? _amplitudeSub;

  // 播放
  final AudioPlayer _audio = AudioPlayer(playerId: 'eim-voice');
  String _playingId = '';

  // 图片大图
  String _lightbox = '';

  // 视频播放：下载到本地后用 File 源播（内联全屏覆盖层，不新增路由层级）
  VideoPlayerController? _videoController;
  bool _videoLoading = false;
  String _videoError = '';

  // AI 助手
  bool _aiOpen = false;

  // 撤回二次确认（行内，不弹窗）
  ChatMessage? _pendingRecall;

  // 发送中的媒体上传
  bool _uploading = false;

  /// 头像缓存：账户号 → 相对路径。
  final Map<String, String> _avatars = <String, String>{};

  bool get _isGroup => widget.target.isGroup;

  @override
  void initState() {
    super.initState();
    _self = SessionService.instance.currentUsername ?? '';
    _title = widget.target.title;
    _avatar = widget.target.avatar;
    _memberCount = widget.target.memberCount;
    _contactId = widget.target.contactId;
    _avatars[_self] = AvatarStore.instance.avatar;
    if (widget.target.username.isNotEmpty && widget.target.avatar.isNotEmpty) {
      _avatars[widget.target.username] = widget.target.avatar;
    }

    ChatSession.instance.openConversation(widget.target.key);
    _listenFrames();
    _bootstrap();
    _audio.onPlayerComplete.listen((_) {
      if (mounted) setState(() => _playingId = '');
    });
  }

  @override
  void dispose() {
    ChatSession.instance.leaveConversation(widget.target.key);
    _sendTypingSignal(false, force: true);
    _typingSendTimer?.cancel();
    _recordTimer?.cancel();
    _amplitudeSub?.cancel();
    _recordLevel.dispose();
    _recordSecondsTick.dispose();
    _videoController?.dispose();
    // 群聊连接保持在后台（不 leave）：订阅的全部群在会话列表里继续收推送预览。
    _sub?.cancel();
    _toastTimer?.cancel();
    _recorder.dispose();
    _audio.dispose();
    _input.dispose();
    _scroll.dispose();
    _inputFocus.dispose();
    super.dispose();
  }

  // ── 初始化 ──

  Future<void> _bootstrap() async {
    if (_isGroup) {
      final groupId = widget.target.groupId;
      if (groupId == null) {
        setState(() {
          _loading = false;
          _error = '群聊信息不完整';
        });
        return;
      }
      await _hub.joinGroup(groupId);
      // 群名注册到会话仓库：被删群会话靠新消息复活时兜底标题。
      _store.rememberGroupTitle(groupId, _title);
      await Future.wait<void>([_loadSelfId(), _loadHistory()]);
      return;
    }

    await _loadSelfId();
    final id = await _store.ensureContactId(widget.target.username, _contactId);
    _contactId = id;
    // 服务器端把未读清掉（contactId 刚解析出来，此刻才能发起），
    // 否则关闭聊天页触发 refresh 时红点会被服务端旧未读数顶回来。
    unawaited(_store.markRead(widget.target.key));
    unawaited(_loadPeerOnline());
    // 横幅跳转 / 新会话进来的场景没有头像与昵称，按账户号补一次。
    if (_avatar.isEmpty || _title.isEmpty || _title == widget.target.username) {
      unawaited(_loadPeerProfile());
    }
    await _loadHistory();
  }

  Future<void> _loadPeerProfile() async {
    final username = widget.target.username;
    if (username.isEmpty) return;
    final profile = await _api.profileOf(username);
    if (!mounted || profile == null) return;
    setState(() {
      if (profile.nickname.isNotEmpty) _title = profile.nickname;
      if (profile.avatar.isNotEmpty) {
        _avatar = profile.avatar;
        _avatars[username] = profile.avatar;
      }
    });
  }

  /// 对端的在线状态只在 status_update 帧到来时才更新，
  /// 刚进聊天页永远是 false —— 主动查一次，先用会话列表缓存兜底。
  Future<void> _loadPeerOnline() async {
    final username = widget.target.username;
    if (username.isEmpty) return;
    final cached = _store.byKey('p:$username');
    if (cached != null && cached.online && mounted) {
      setState(() => _online = true);
    }
    final online = await _api.isOnline(username);
    if (!mounted) return;
    setState(() => _online = online);
  }

  Future<void> _loadSelfId() async {
    if (_selfId != null) return;
    _selfId = await _api.myUserId();
  }

  Future<void> _loadHistory() async {
    setState(() {
      _loading = true;
      _error = '';
    });
    try {
      final result = _isGroup
          ? await _api.groupHistory(
              selfUsername: _self,
              groupId: widget.target.groupId!,
              size: _pageSize,
            )
          : await _loadPrivateHistory();
      if (!mounted) return;
      final ordered = result.messages.reversed.toList();
      setState(() {
        _messages
          ..clear()
          ..addAll(ordered);
        _hasMore = result.hasMore;
        _loading = false;
      });
      _rebuildRows();
      _scrollToBottom(animated: false);
      _ensureSenderAvatars();
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = '加载聊天记录失败：$e';
      });
    }
  }

  Future<({List<ChatMessage> messages, bool hasMore})>
  _loadPrivateHistory() async {
    final id = _contactId;
    if (id == null || id <= 0) {
      return (messages: <ChatMessage>[], hasMore: false);
    }
    return _api.history(selfUsername: _self, contactId: id, size: _pageSize);
  }

  Future<void> _loadOlder() async {
    if (_loadingMore || !_hasMore || _messages.isEmpty) return;
    final oldest = _messages.first;
    if (_contactId == null && !_isGroup) return;
    setState(() => _loadingMore = true);
    final before = _scroll.hasClients ? _scroll.position.maxScrollExtent : 0.0;
    final offset = _scroll.hasClients ? _scroll.offset : 0.0;

    try {
      final result = _isGroup
          ? await _api.olderGroupHistory(
              selfUsername: _self,
              groupId: widget.target.groupId!,
              beforeTime: oldest.sentTime,
              lastDisplayedId: oldest.id,
              size: _pageSize,
            )
          : await _api.olderHistory(
              selfUsername: _self,
              contactId: _contactId!,
              beforeTime: oldest.sentTime,
              lastDisplayedId: oldest.id,
              size: _pageSize,
            );
      if (!mounted) return;
      final ordered = result.messages.reversed.toList();
      setState(() {
        _messages.insertAll(0, ordered);
        _hasMore = result.hasMore;
        _loadingMore = false;
      });
      _rebuildRows();
      // 头部插入了内容：把滚动位置补回去，否则画面会突然跳到更早的消息。
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!_scroll.hasClients) return;
        final after = _scroll.position.maxScrollExtent;
        final target = (after - before + offset).clamp(
          0.0,
          _scroll.position.maxScrollExtent,
        );
        _scroll.jumpTo(target);
      });
      _ensureSenderAvatars();
    } catch (_) {
      if (mounted) setState(() => _loadingMore = false);
    }
  }

  // ── 实时帧 ──

  void _listenFrames() {
    final stream = _isGroup ? _hub.groupFrames : _hub.privateFrames;
    _sub = stream.listen(_onFrame);
    if (_isGroup) {
      // 群聊连接可能比本页晚建立，重新 join 一次确保订阅的是当前群。
      final groupId = widget.target.groupId;
      if (groupId != null && _hub.groupReady) {
        try {
          _hub.sendGroup({'type': 'join', 'groupId': groupId});
        } catch (_) {
          // 连接还没好，_bootstrap 里的 joinGroup 会补
        }
      }
    }
  }

  void _onFrame(Map<String, dynamic> frame) {
    switch (frame['type']) {
      case 'message':
        _onIncoming(frame);
      case 'message_ack':
        _applyAck(frame);
      case 'message_ack_batch':
        for (final ack in (frame['acks'] as List? ?? const [])) {
          if (ack is Map) {
            _applyAck(ack.map((k, v) => MapEntry(k.toString(), v)));
          }
        }
      case 'error':
        _onServerError(frame);
      case 'recall':
        _applyRecall(frame);
      case 'typing':
        _onTyping(frame);
      case 'typing_end':
        if (mounted) setState(() => _typing = false);
      case 'system':
        _onSystem(frame);
      case 'status_update':
        if (frame['username'] == widget.target.username && mounted) {
          setState(() => _online = frame['online'] == true);
        }
      case 'bot_state':
        _onBotState(frame);
      case 'joined':
        break;
      default:
        break;
    }
  }

  bool _typing = false;
  Timer? _typingTimer;
  String _botPlaceholderId = '';

  void _onIncoming(Map<String, dynamic> frame) {
    if (_isGroup) {
      _onGroupIncoming(frame);
      return;
    }
    final sender = (frame['sender'] ?? '').toString();
    final receiver = (frame['receiver'] ?? '').toString();
    final peer = widget.target.username;
    final mine = sender == _self;
    if (!mine && sender != peer) return;
    if (mine && receiver != peer) return;

    // 自己发的消息：广播回来只用来回填 id 与 IP 属地。
    if (mine) {
      final clientId = (frame['clientId'] ?? frame['tempId'] ?? '').toString();
      if (clientId.isEmpty) return;
      final index = _messages.indexWhere((m) => m.clientId == clientId);
      if (index < 0) return;
      final updated = _messages[index];
      final serverId = (frame['id'] ?? '').toString();
      setState(() {
        if (serverId.isNotEmpty) updated.id = serverId;
        final region = (frame['ipRegion'] ?? '').toString();
        if (region.isNotEmpty) updated.ipRegion = region;
        updated.sendState = ChatSendState.sent;
      });
      return;
    }

    final message = ChatMessage.fromJson(frame, selfUsername: _self);
    setState(() {
      _appendMessage(message);
      if (frame['senderNickname'] != null) {
        _title = _title.isEmpty ? message.displaySender : _title;
      }
    });
    _rebuildRows();
    _scrollToBottom();
    // 正在看这个会话：直接告诉服务端已读，别让红点一直挂着。
    if (_contactId != null && _contactId! > 0) {
      unawaited(_api.markRead(_contactId!));
    }
    unawaited(_ensureAvatar(message.sender));
  }

  void _onGroupIncoming(Map<String, dynamic> frame) {
    final groupId = widget.target.groupId;
    final incomingGroup = frame['groupId'];
    if (incomingGroup is num &&
        groupId != null &&
        incomingGroup.toInt() != groupId) {
      return;
    }
    final sender = (frame['sender'] ?? '').toString();
    if (sender == _self) {
      // 自己的群消息：广播帧带 clientId，用它回填数据库 id 与属地。
      final clientId = (frame['clientId'] ?? '').toString();
      if (clientId.isEmpty) return;
      final index = _messages.indexWhere((m) => m.clientId == clientId);
      if (index < 0) return;
      final updated = _messages[index];
      final serverId = (frame['id'] ?? '').toString();
      setState(() {
        if (serverId.isNotEmpty) updated.id = serverId;
        final region = (frame['ipRegion'] ?? '').toString();
        if (region.isNotEmpty) updated.ipRegion = region;
        updated.sendState = ChatSendState.sent;
      });
      return;
    }
    final message = ChatMessage.fromJson(
      frame,
      selfUsername: _self,
      fallbackGroupId: groupId,
    );
    _clearBotPlaceholder();
    setState(() => _appendMessage(message));
    _rebuildRows();
    _scrollToBottom();
    unawaited(_ensureAvatar(message.sender));
    // 会话列表刷新由 ChatSession 的全局群帧监听统一完成；这里只在帧里
    // 没有 groupId（全局监听无法识别归属）时兜底，避免同一条群消息写两次缓存。
    if (groupId != null) {
      _store.rememberGroupTitle(groupId, _title);
      if (incomingGroup is! num) {
        _store.applyGroupIncoming(
          groupId: groupId,
          groupName: _title,
          preview: _previewOfMessage(message.content, message.msgType),
          time: message.sentTime,
        );
      }
    }
  }

  /// 会话列表预览文案，与 ChatSession._groupPreview 的规则保持一致。
  String _previewOfMessage(String content, int msgType) {
    switch (msgType) {
      case kMsgVoice:
        return '[语音]';
      case kMsgImage:
        return '[图片]';
      case kMsgVideo:
        return '[视频]';
      default:
        final text = content.trim();
        if (text.isEmpty) return '[消息]';
        return text.length > 60 ? '${text.substring(0, 60)}…' : text;
    }
  }

  void _applyAck(Map<String, dynamic> ack) {
    final clientId = (ack['clientId'] ?? '').toString();
    if (clientId.isEmpty) return;
    final index = _messages.indexWhere(
      (m) => m.clientId == clientId || m.id == clientId,
    );
    if (index < 0) return;
    final updated = _messages[index];
    final serverId = (ack['id'] ?? '').toString();
    setState(() {
      if (serverId.isNotEmpty) updated.id = serverId;
      final region = (ack['ipRegion'] ?? '').toString();
      if (region.isNotEmpty) updated.ipRegion = region;
      updated.sendState = ChatSendState.sent;
    });
  }

  void _onServerError(Map<String, dynamic> frame) {
    final clientId = (frame['clientId'] ?? '').toString();
    final message = (frame['message'] ?? '发送失败').toString();
    if (clientId.isNotEmpty) {
      final index = _messages.indexWhere((m) => m.clientId == clientId);
      if (index >= 0) {
        setState(() {
          _messages[index]
            ..sendState = ChatSendState.failed
            ..failReason = message;
        });
      }
    }
    _showToast(message);
  }

  void _applyRecall(Map<String, dynamic> frame) {
    final id = (frame['messageId'] ?? '').toString();
    if (id.isEmpty) return;
    final index = _messages.indexWhere((m) => m.id == id);
    if (index < 0) return;
    setState(() => _messages[index].recalled = true);
    _rebuildRows();
  }

  void _onTyping(Map<String, dynamic> frame) {
    final contact = (frame['contact'] ?? frame['sender'] ?? '').toString();
    if (!_isGroup && contact != widget.target.username) return;
    if (frame['type'] == 'typing_end') {
      if (mounted) setState(() => _typing = false);
      return;
    }
    setState(() => _typing = true);
    _typingTimer?.cancel();
    _typingTimer = Timer(const Duration(seconds: 3), () {
      if (mounted) setState(() => _typing = false);
    });
  }

  void _onSystem(Map<String, dynamic> frame) {
    final groupId = widget.target.groupId;
    final incoming = frame['groupId'];
    if (incoming is num && groupId != null && incoming.toInt() != groupId) {
      return;
    }
    final content = (frame['content'] ?? '').toString();
    if (content.isEmpty) return;
    _showToast(content);
  }

  void _onBotState(Map<String, dynamic> frame) {
    final state = (frame['state'] ?? '').toString();
    if (state == 'thinking') {
      _showBotPlaceholder();
      return;
    }
    _clearBotPlaceholder();
    if (state == 'rejected' || state == 'failed') {
      _showToast((frame['message'] ?? '暂时无法召唤小悠').toString());
    }
  }

  // ── 发送 ──

  void _sendText() {
    final text = _input.text.trim();
    if (text.isEmpty) return;
    _sendMessage(content: text, msgType: kMsgText);
    _input.clear();
    _sendTypingSignal(false, force: true);
  }

  // ── 「正在输入」信号（与 Web 端 onTyping 对齐）──
  //
  // Web 端每次按键都发 {type:'typing', contact}，停止输入 2 秒后发 typing_end。
  // 这里按同样的节奏节流：持续输入时每 2 秒发一条 typing，停手 2 秒发 typing_end。
  Timer? _typingSendTimer;
  bool _typingActive = false;

  void _onInputChanged(String text) {
    // 发送按钮的可用态由 ValueListenableBuilder 局部刷新，这里不再整页
    // setState —— 否则每敲一个字都会重建整个消息列表（所有可见气泡）。
    _sendTypingSignal(text.trim().isNotEmpty);
  }

  void _sendTypingSignal(bool typing, {bool force = false}) {
    if (_isGroup) return;
    final username = widget.target.username;
    if (username.isEmpty) return;
    if (!typing) {
      _typingSendTimer?.cancel();
      _typingSendTimer = null;
      if (_typingActive || force) {
        _typingActive = false;
        if (_hub.privateReady) {
          try {
            _hub.sendPrivate({'type': 'typing_end', 'contact': username});
          } catch (_) {
            // 提示帧发不出去无所谓
          }
        }
      }
      return;
    }
    if (_typingSendTimer != null) return; // 2 秒窗口内不重复发
    if (!_hub.privateReady) return;
    try {
      _hub.sendPrivate({'type': 'typing', 'contact': username});
      _typingActive = true;
      _typingSendTimer = Timer(const Duration(seconds: 2), () {
        _typingSendTimer = null;
        _sendTypingSignal(false);
      });
    } catch (_) {
      // 连接未就绪就静默跳过，下一轮输入再发
    }
  }

  /// 统一的发送入口：文本、图片、语音、视频都走这里。
  void _sendMessage({
    String content = '',
    String mediaPath = '',
    int msgType = kMsgText,
    int voiceDuration = 0,
  }) {
    // 私聊必须有对方数字 id（后端按 id 落库），还没查到就先补一次再发，
    // 否则会以「缺少必要参数」被服务端拒掉。
    if (!_isGroup && (_contactId == null || _contactId! <= 0)) {
      unawaited(() async {
        final id = await _store.ensureContactId(widget.target.username, null);
        if (!mounted) return;
        if (id == null) {
          _showToast('还没拿到对方信息，请稍后重试');
          return;
        }
        setState(() => _contactId = id);
        _sendMessage(
          content: content,
          mediaPath: mediaPath,
          msgType: msgType,
          voiceDuration: voiceDuration,
        );
      }());
      return;
    }

    final clientId = DateTime.now().microsecondsSinceEpoch.toString();
    final now = DateTime.now();
    final optimistic = ChatMessage(
      id: clientId,
      clientId: clientId,
      sender: _self,
      senderNickname: AvatarStore.instance.displayName,
      receiver: _isGroup ? '' : widget.target.username,
      content: content,
      mediaPath: mediaPath,
      msgType: msgType,
      voiceDuration: voiceDuration,
      sentTime: now,
      groupId: _isGroup ? widget.target.groupId : null,
      mine: true,
      sendState: ChatSendState.sending,
    );

    setState(() => _appendMessage(optimistic));
    _rebuildRows();
    _scrollToBottom();

    // 群消息要同步到会话列表（含预览/复活被删会话）——ChatSession 的全局
    // 群帧监听会跳过自己发的消息，所以自发消息只能在这里补。
    if (_isGroup && widget.target.groupId != null) {
      _store.rememberGroupTitle(widget.target.groupId!, _title);
      _store.applyGroupIncoming(
        groupId: widget.target.groupId!,
        groupName: _title,
        preview: _previewOfMessage(content, msgType),
        time: now,
        mine: true,
      );
    }

    final payload = <String, dynamic>{
      'type': 'message',
      'content': content,
      'msgType': msgType,
      if (voiceDuration > 0) 'voiceDuration': voiceDuration,
      'time': _isoNow(now),
      if (_isGroup) 'groupId': widget.target.groupId,
      if (_isGroup) 'clientId': clientId,
      if (_isGroup) 'imagePath': mediaPath,
      if (_isGroup && _selfId != null) 'senderId': _selfId,
      if (!_isGroup) 'receiver': widget.target.username,
      if (!_isGroup) 'id': clientId,
      if (!_isGroup) 'tp': mediaPath,
      if (!_isGroup && _selfId != null) 'senderId': _selfId,
      if (!_isGroup && _contactId != null) 'receiverId': _contactId,
    };

    try {
      if (_isGroup) {
        _hub.sendGroup(payload);
      } else {
        _hub.sendPrivate(payload);
      }
    } on SocketUnavailable catch (e) {
      _markFailed(clientId, e.message);
    } catch (e) {
      _markFailed(clientId, '发送失败：$e');
    }
  }

  void _markFailed(String clientId, String reason) {
    final index = _messages.indexWhere((m) => m.clientId == clientId);
    if (index < 0) return;
    setState(() {
      _messages[index]
        ..sendState = ChatSendState.failed
        ..failReason = reason;
    });
    _showToast(reason);
  }

  void _retry(ChatMessage message) {
    final clientId = message.clientId;
    if (clientId == null) return;
    setState(() {
      message
        ..sendState = ChatSendState.sending
        ..failReason = '';
    });
    final payload = <String, dynamic>{
      'type': 'message',
      'content': message.content,
      'msgType': message.msgType,
      if (message.voiceDuration > 0) 'voiceDuration': message.voiceDuration,
      'time': _isoNow(message.sentTime),
      if (_isGroup) 'groupId': widget.target.groupId,
      if (_isGroup) 'clientId': clientId,
      if (_isGroup) 'imagePath': message.mediaPath,
      if (_isGroup && _selfId != null) 'senderId': _selfId,
      if (!_isGroup) 'receiver': widget.target.username,
      if (!_isGroup) 'id': clientId,
      if (!_isGroup) 'tp': message.mediaPath,
      if (!_isGroup && _selfId != null) 'senderId': _selfId,
      if (!_isGroup && _contactId != null) 'receiverId': _contactId,
    };
    try {
      if (_isGroup) {
        _hub.sendGroup(payload);
      } else {
        _hub.sendPrivate(payload);
      }
    } catch (e) {
      _markFailed(clientId, '重试失败：$e');
    }
  }

  void _recall(ChatMessage message) {
    setState(() => _pendingRecall = message);
  }

  void _doRecall() {
    final message = _pendingRecall;
    setState(() => _pendingRecall = null);
    if (message == null) return;
    setState(() => message.recalled = true);
    _rebuildRows();
    try {
      _hub.sendPrivate({
        'type': 'recall',
        'messageId': message.id,
        'receiver': widget.target.username,
        'senderId': _selfId,
      });
    } catch (_) {
      _showToast('撤回失败，请检查网络');
    }
  }

  // ── 媒体 ──

  Future<void> _pickImage() async {
    if (_uploading) return;
    final file = await _picker.pickImage(
      source: ImageSource.gallery,
      maxWidth: _maxImageWidth.toDouble(),
      imageQuality: 82,
    );
    if (file == null) return;
    await _uploadAndSend(file.path, kind: kMsgImage);
  }

  Future<void> _pickVideo() async {
    if (_uploading) return;
    final picked = await FilePicker.pickFiles(
      type: FileType.custom,
      allowedExtensions: const ['mp4'],
    );
    final path = picked?.files.single.path;
    if (path == null) return;
    await _uploadAndSend(path, kind: kMsgVideo);
  }

  Future<void> _uploadAndSend(String path, {required int kind}) async {
    setState(() => _uploading = true);
    try {
      final result = kind == kMsgImage
          ? await _api.uploadImage(path)
          : await _api.uploadVideo(path);
      if (!result.isOk) {
        _showToast(result.error);
        return;
      }
      _sendMessage(mediaPath: result.path, msgType: kind);
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  /// 开始录音。手指按下立即触发（微信式手感，不等待长按阈值）。
  Future<void> _startRecord() async {
    if (_recording || _recordBusy || _encodingVoice) return;
    _recordBusy = true;
    try {
      if (!await _recorder.hasPermission()) {
        _recordPressActive = false;
        _showToast('需要麦克风权限才能发语音');
        return;
      }
      // 授权弹窗还没点完就松手了：直接丢弃，避免“录音永不停止”。
      if (!_recordPressActive) return;
      final dir = Directory.systemTemp.createTempSync('eim_voice');
      final path =
          '${dir.path}/voice_${DateTime.now().millisecondsSinceEpoch}.m4a';
      await _recorder.start(
        const RecordConfig(
          encoder: AudioEncoder.aacLc,
          bitRate: 64000,
          sampleRate: 44100,
          numChannels: 1,
        ),
        path: path,
      );
      if (!mounted) {
        try {
          await _recorder.stop();
        } catch (_) {
          // 已停止
        }
        _deleteQuietly(path);
        return;
      }
      // 松手早于录音真正开始：立即停止并删除。
      if (!_recordPressActive) {
        try {
          await _recorder.stop();
        } catch (_) {
          // 已停止
        }
        _deleteQuietly(path);
        return;
      }

      _recordPath = path;
      _recordStartedAt = DateTime.now();
      _recordSeconds = 0;
      _recordSecondsTick.value = 0;
      _recordLevel.value = 0;
      HapticFeedback.mediumImpact();
      setState(() {
        _recording = true;
        _willCancelRecord = false;
      });

      _recordTimer?.cancel();
      _recordTimer = Timer.periodic(const Duration(milliseconds: 100), (_) {
        if (!_recording || _recordStartedAt == null) return;
        final elapsed =
            DateTime.now().difference(_recordStartedAt!).inMilliseconds / 1000;
        final seconds = elapsed.floor();
        if (seconds != _recordSeconds) {
          _recordSeconds = seconds;
          _recordSecondsTick.value = seconds;
        }
        if (elapsed >= kMaxVoiceSeconds) {
          unawaited(_finishRecord());
        }
      });

      // 实时音量驱动波形，比固定动画更接近微信。
      _amplitudeSub?.cancel();
      _amplitudeSub = _recorder
          .onAmplitudeChanged(const Duration(milliseconds: 100))
          .listen((amplitude) {
            if (!mounted || !_recording) return;
            final level = ((amplitude.current + 60) / 60).clamp(0.0, 1.0);
            _recordLevel.value = level;
          });
    } catch (e) {
      _recordPressActive = false;
      _showToast('无法开始录音：$e');
    } finally {
      _recordBusy = false;
    }
  }

  Future<void> _finishRecord() async {
    if (!_recording || _recordFinishing) return;
    _recordFinishing = true;
    _recordTimer?.cancel();
    _recordTimer = null;
    unawaited(_amplitudeSub?.cancel());
    _amplitudeSub = null;

    final cancelled = _willCancelRecord;
    final path = _recordPath;
    final measuredSeconds = _recordStartedAt == null
        ? _recordSeconds.toDouble()
        : DateTime.now().difference(_recordStartedAt!).inMilliseconds / 1000;
    // 上报时长四舍五入，最短 1 秒（与 Web 端一致）。
    final seconds = measuredSeconds.round().clamp(1, kMaxVoiceSeconds);
    _recordPath = null;
    _recordStartedAt = null;
    _recordPressActive = false;

    String? saved;
    try {
      saved = await _recorder.stop();
    } catch (_) {
      saved = null;
    }
    if (!mounted) {
      _deleteQuietly(saved ?? path);
      _recordFinishing = false;
      return;
    }
    setState(() {
      _recording = false;
      _willCancelRecord = false;
      _recordSeconds = 0;
    });
    _recordSecondsTick.value = 0;
    _recordLevel.value = 0;

    if (cancelled) {
      _deleteQuietly(saved ?? path);
      _recordFinishing = false;
      return;
    }
    if (saved == null) {
      _deleteQuietly(path);
      _showToast('录音失败，请重试');
      _recordFinishing = false;
      return;
    }
    // 64kbps 下 0.5 秒约 4KB，挡一下误触的极短录音（文件头也有 1~2KB 开销）。
    final length = File(saved).lengthSync();
    if (seconds < 1 || length < 4096) {
      _deleteQuietly(saved);
      _showToast('说话时间太短');
      _recordFinishing = false;
      return;
    }

    setState(() => _encodingVoice = true);
    try {
      await _uploadVoice(saved, seconds);
    } finally {
      if (mounted) setState(() => _encodingVoice = false);
      _recordFinishing = false;
    }
  }

  /// m4a 直接上传：后端按 MP4 容器嗅探放行（与 Web 端的 MP3 并列）。
  Future<void> _uploadVoice(String path, int seconds) async {
    setState(() => _uploading = true);
    try {
      final result = await _api.uploadVoice(path);
      if (!result.isOk) {
        _showToast(result.error);
        return;
      }
      _sendMessage(
        mediaPath: result.path,
        msgType: kMsgVoice,
        voiceDuration: seconds,
      );
    } catch (e) {
      _showToast('语音处理失败：$e');
    } finally {
      _deleteQuietly(path);
      if (mounted) setState(() => _uploading = false);
    }
  }

  void _cancelRecord() {
    _recordPressActive = false;
    if (!_recording) return;
    _recordTimer?.cancel();
    _recordTimer = null;
    unawaited(_amplitudeSub?.cancel());
    _amplitudeSub = null;
    _recordStartedAt = null;
    setState(() {
      _recording = false;
      _willCancelRecord = false;
      _recordSeconds = 0;
    });
    _recordSecondsTick.value = 0;
    _recordLevel.value = 0;
    final path = _recordPath;
    _recordPath = null;
    unawaited(
      _recorder
          .stop()
          .then<String?>((saved) {
            _deleteQuietly(saved ?? path);
            return saved;
          })
          .catchError((Object _) => null),
    );
  }

  void _deleteQuietly(String? path) {
    if (path == null) return;
    try {
      final file = File(path);
      if (file.existsSync()) file.deleteSync();
    } catch (_) {
      // 临时文件删不掉不影响功能
    }
  }

  Future<void> _toggleVoice(ChatMessage message) async {
    if (_playingId == message.id) {
      await _audio.stop();
      if (mounted) setState(() => _playingId = '');
      return;
    }
    try {
      // 系统播放器直连 HTTPS 会因自签证书握手失败（Trust anchor not found），
      // 先用 Dio 下载到本地缓存再用文件源播放（内部有磁盘缓存）。
      final file = await _api.downloadVoice(message.mediaPath);
      if (file == null) {
        _showToast('语音下载失败');
        return;
      }
      await _audio.stop();
      await _audio.play(DeviceFileSource(file.path));
      if (mounted) setState(() => _playingId = message.id);
    } catch (e) {
      _showToast('语音播放失败：$e');
    }
  }

  /// 打开视频：下载到本地 → 用 File 源初始化播放器（内联全屏覆盖层）。
  Future<void> _openVideo(ChatMessage message) async {
    if (_videoController != null || _videoLoading) return;
    setState(() {
      _videoLoading = true;
      _videoError = '';
    });
    try {
      final file = await _api.downloadMedia(message.mediaPath);
      if (file == null) {
        if (mounted) setState(() => _videoError = '视频下载失败');
        return;
      }
      final controller = VideoPlayerController.file(file);
      await controller.initialize();
      if (!mounted) {
        await controller.dispose();
        return;
      }
      setState(() {
        _videoController = controller;
        _videoLoading = false;
      });
      await controller.play();
    } catch (e) {
      if (mounted) {
        setState(() {
          _videoLoading = false;
          _videoError = '视频无法播放：$e';
        });
      }
    }
  }

  void _closeVideo() {
    _videoController?.dispose();
    if (mounted) {
      setState(() {
        _videoController = null;
        _videoLoading = false;
        _videoError = '';
      });
    }
  }

  // ── 视图辅助 ──

  /// 追加一条消息并维持窗口上限。
  ///
  /// 只在「新消息到达 / 自己发送」时裁剪最旧的消息；向上翻历史
  /// （_loadOlder 从头部插入）不裁剪，否则刚加载的旧消息会被立刻丢掉。
  void _appendMessage(ChatMessage message) {
    _messages.add(message);
    if (_messages.length > _maxMessages) {
      _messages.removeRange(0, _messages.length - _maxMessages);
    }
  }

  /// 依据 [_messages] 重建扁平化行（日期分隔 + 气泡）。
  ///
  /// 不再内部 setState：所有调用点都在一次 setState 之后同步调用本方法，
  /// 之前「调用方 setState + 本方法再 setState」会让每条消息多付一帧构建。
  void _rebuildRows() {
    _rows.clear();
    ChatMessage? previous;
    for (final message in _messages) {
      final needsDivider =
          previous == null || !isSameDay(previous.sentTime, message.sentTime);
      if (needsDivider) {
        _rows.add(_DividerRow(formatDateDivider(message.sentTime)));
      }
      final showTime =
          previous == null ||
          message.sentTime.difference(previous.sentTime).inMinutes >= 5 ||
          needsDivider;
      _rows.add(_MessageRow(message, showTime: showTime));
      previous = message;
    }
  }

  void _scrollToBottom({bool animated = true}) {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!_scroll.hasClients) return;
      final target = _scroll.position.maxScrollExtent;
      if (animated) {
        _scroll.animateTo(
          target,
          duration: const Duration(milliseconds: 200),
          curve: Curves.easeOut,
        );
      } else {
        _scroll.jumpTo(target);
      }
    });
  }

  /// 从私聊头部发起密聊：未开启接收时先提示去设置里打开。
  void _startSecretChat() {
    if (!SecretChatService.instance.isEnabled) {
      _showToast('你当前未开启密聊接收，请先在 我的 > 设置 > 密聊 中开启');
      return;
    }
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => SecretChatPage(
          targetUsername: widget.target.username,
          targetNickname: _title,
          targetAvatar: _avatar,
        ),
      ),
    );
  }

  void _showToast(String message) {
    if (message.isEmpty) return;
    _toastTimer?.cancel();
    setState(() => _toast = message);
    _toastTimer = Timer(const Duration(milliseconds: 2400), () {
      if (mounted) setState(() => _toast = '');
    });
  }

  Future<void> _ensureAvatar(String username) async {
    if (username.isEmpty || _avatars.containsKey(username)) return;
    // 先占位，避免同一个人并发进入时重复发请求。
    _avatars[username] = '';
    try {
      final path = await _contacts.avatarOf(username);
      if (!mounted || path.isEmpty) return;
      setState(() => _avatars[username] = path);
    } catch (_) {
      // 补头像失败不影响消息展示
    }
  }

  /// 历史消息里的发言者头像批量补齐。实时消息是逐条进来的（_ensureAvatar
  /// 逐个补），但历史一次进来几十条，逐人请求太多 —— 先用好友头像映射
  /// 一次命中（最多 4 页请求换整份映射，5 分钟缓存），剩下的非好友再逐人补。
  void _ensureSenderAvatars() {
    if (!_isGroup) return;
    final senders = _messages.map((m) => m.sender).toSet()
      ..removeWhere((u) => u.isEmpty || u == _self);
    if (senders.isEmpty) return;
    unawaited(() async {
      Map<String, String> map = const {};
      try {
        map = await _contacts.friendAvatarMap();
      } catch (_) {
        // 映射拿不到就全部走逐人补
      }
      if (!mounted) return;
      final missing = <String>[];
      final updates = <String, String>{};
      for (final username in senders) {
        final hit = map[username];
        if (hit != null && hit.isNotEmpty) {
          updates[username] = hit;
        } else if (!_avatars.containsKey(username)) {
          missing.add(username);
        }
      }
      if (updates.isNotEmpty) {
        setState(() => _avatars.addAll(updates));
      }
      // 非好友逐个补头像，但按批限并发：一页历史可能有几十个发送者，
      // 无节制地并发会瞬间打出一堆 profile 请求。
      const batchSize = 4;
      for (var i = 0; i < missing.length; i += batchSize) {
        final end = (i + batchSize < missing.length)
            ? i + batchSize
            : missing.length;
        await Future.wait<void>([
          for (var j = i; j < end; j++) _ensureAvatar(missing[j]),
        ]);
      }
    }());
  }

  String _avatarOf(String username) {
    if (username == _self) {
      return _avatars[_self] ?? AvatarStore.instance.avatar;
    }
    return _avatars[username] ?? '';
  }

  void _openProfile(String username) {
    if (username.isEmpty || username == _self) return;
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => UserProfilePage(
          username: username,
          nickname: _isGroup ? '' : _title,
          avatar: _isGroup ? '' : _avatar,
          online: _isGroup ? null : _online,
          relation: UserRelation.friend,
        ),
      ),
    );
  }

  void _openGroupInfo() async {
    final groupId = widget.target.groupId;
    if (groupId == null) return;
    final summary = await _resolveGroupSummary(groupId);
    if (!mounted) return;
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => GroupSettingsPage(group: summary),
      ),
    );
  }

  void _openGroupMembers() {
    final groupId = widget.target.groupId;
    if (groupId == null) return;
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => GroupMembersPage(
          groupId: groupId,
          groupName: _title,
          memberCount: _memberCount > 0 ? _memberCount : null,
        ),
      ),
    );
  }

  /// 群设置页需要完整 GroupSummary（含 isOwner / description），
  /// 聊天页只有摘要信息，所以按 id 去「我的群」里捞一次。
  Future<GroupSummary> _resolveGroupSummary(int groupId) async {
    for (var page = 1; page <= 3; page++) {
      final result = await _contacts.myGroups(page: page, size: 50);
      if (!result.isOk || result.data == null) break;
      for (final group in result.data!.items) {
        if (group.id == groupId) return group;
      }
      if (result.data!.items.length < 50) break;
    }
    return GroupSummary(
      id: groupId,
      name: _title,
      avatar: _avatar,
      totalMembers: _memberCount,
      description: widget.target.description,
    );
  }

  void _openAi() {
    setState(() => _aiOpen = true);
    _inputFocus.unfocus();
  }

  /// 给 AI 的消息快照：只取有文本/媒体的最近 N 条，过滤撤回与失败。
  List<Map<String, String>> _assistSnapshot(int limit) {
    final picked = <Map<String, String>>[];
    for (var i = _messages.length - 1; i >= 0 && picked.length < limit; i--) {
      final message = _messages[i];
      if (message.recalled) continue;
      if (message.sendState == ChatSendState.failed) continue;
      var content = message.content;
      if (content.isEmpty) {
        switch (message.msgType) {
          case kMsgImage:
            content = '[图片]';
          case kMsgVideo:
            content = '[视频]';
          case kMsgVoice:
            content =
                '[语音${message.voiceDuration > 0 ? ' ${message.voiceDuration}秒' : ''}]';
          default:
            continue;
        }
      }
      picked.add({
        'from': message.mine
            ? 'me'
            : (_isGroup ? message.displaySender : 'peer'),
        'content': content,
        'time': formatBubbleTime(message.sentTime),
      });
    }
    return picked.reversed.toList();
  }

  void _insertAiText(String text) {
    _input.text = text;
    setState(() => _aiOpen = false);
    _inputFocus.requestFocus();
  }

  void _showBotPlaceholder() {
    if (_botPlaceholderId.isNotEmpty) return;
    final id = 'bot-pending-${DateTime.now().microsecondsSinceEpoch}';
    _botPlaceholderId = id;
    setState(() {
      _appendMessage(
        ChatMessage(
          id: id,
          sender: 'xiaoyou',
          senderNickname: '小悠',
          content: '小悠正在思考…',
          sentTime: DateTime.now(),
          senderType: kSenderBot,
          groupId: widget.target.groupId,
        ),
      );
    });
    _rebuildRows();
    _scrollToBottom();
  }

  void _clearBotPlaceholder() {
    if (_botPlaceholderId.isEmpty) return;
    final id = _botPlaceholderId;
    _botPlaceholderId = '';
    setState(() => _messages.removeWhere((m) => m.id == id));
    _rebuildRows();
  }

  void _summonBot() {
    _showBotPlaceholder();
    try {
      _hub.sendGroup({
        'type': 'summon_bot',
        'clientId': 'bot-${DateTime.now().millisecondsSinceEpoch}',
      });
    } catch (e) {
      _clearBotPlaceholder();
      _showToast('召唤失败：$e');
    }
  }

  String _isoNow(DateTime time) {
    String two(int value) => value.toString().padLeft(2, '0');
    return '${time.year}-${two(time.month)}-${two(time.day)}'
        'T${two(time.hour)}:${two(time.minute)}:${two(time.second)}';
  }

  // ── 构建 ──

  @override
  Widget build(BuildContext context) {
    final body = Column(
      children: [
        Expanded(child: _messageArea()),
        if (_pendingRecall != null) _recallBar(),
        if (_uploading) _uploadBanner(),
        if (_aiOpen)
          SizedBox(
            height: (MediaQuery.sizeOf(context).height * 0.46).clamp(
              260.0,
              420.0,
            ),
            child: AiAssistPanel(
              groupMode: _isGroup,
              contextName: _title,
              memberCount: _memberCount,
              snapshot: _assistSnapshot,
              onInsert: _insertAiText,
              onClose: () => setState(() => _aiOpen = false),
            ),
          )
        else
          _inputArea(),
      ],
    );

    return PopScope(
      canPop: widget.embedded ? false : true,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        if (_aiOpen) {
          setState(() => _aiOpen = false);
          return;
        }
        if (widget.embedded) widget.onClose?.call();
      },
      child: Scaffold(
        backgroundColor: const Color(0xFFF4F6FA),
        body: SafeArea(
          bottom: !widget.embedded,
          child: Stack(
            children: [
              Column(
                children: [
                  _header(),
                  Expanded(child: body),
                ],
              ),
              if (_recording || _encodingVoice) _recordOverlay(),
              if (_lightbox.isNotEmpty) _lightboxView(),
              if (_videoController != null ||
                  _videoLoading ||
                  _videoError.isNotEmpty)
                _videoView(),
              if (_toast.isNotEmpty) _toastView(),
            ],
          ),
        ),
      ),
    );
  }

  Widget _header() {
    final statusText = _isGroup
        ? (_memberCount > 0 ? '$_memberCount 人' : '群聊')
        : (_typing ? '正在输入…' : (_online ? '在线' : '离线'));
    return Container(
      height: 52,
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(bottom: BorderSide(color: Color(0xFFEDF1F7))),
      ),
      child: Row(
        children: [
          IconButton(
            onPressed: () {
              if (_aiOpen) {
                setState(() => _aiOpen = false);
                return;
              }
              if (widget.embedded) {
                widget.onClose?.call();
              } else {
                Navigator.of(context).maybePop();
              }
            },
            icon: Icon(
              widget.embedded
                  ? Icons.arrow_back_ios_new
                  : Icons.arrow_back_ios_new,
              size: 18,
            ),
            color: AppTheme.textPrimary,
          ),
          Expanded(
            child: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: _isGroup
                  ? _openGroupInfo
                  : () => _openProfile(widget.target.username),
              child: Row(
                children: [
                  EimAvatar(
                    name: _title,
                    avatar: _avatar,
                    size: 34,
                    isGroup: _isGroup,
                    borderRadius: _isGroup ? BorderRadius.circular(10) : null,
                  ),
                  const SizedBox(width: 9),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Text(
                          _title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontSize: 15,
                            fontWeight: FontWeight.w600,
                            color: AppTheme.textPrimary,
                          ),
                        ),
                        Text(
                          statusText,
                          style: TextStyle(
                            fontSize: 10.5,
                            color: _typing || _online
                                ? const Color(0xFF34C38F)
                                : AppTheme.textSecondary,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
          if (!_isGroup)
            IconButton(
              tooltip: '密聊',
              onPressed: _startSecretChat,
              icon: const Icon(Icons.lock_outline, size: 19),
              color: AppTheme.textSecondary,
            ),
          if (!_isGroup)
            IconButton(
              tooltip: '语音通话',
              onPressed: () => unawaited(
                VoiceCallService.instance.makeCall(
                  widget.target.username,
                  nickname: _title,
                ),
              ),
              icon: const Icon(Icons.call_outlined, size: 20),
              color: AppTheme.primary,
            ),
          if (_isGroup)
            IconButton(
              tooltip: '群成员',
              onPressed: _openGroupMembers,
              icon: const Icon(Icons.people_outline, size: 20),
              color: AppTheme.textSecondary,
            ),
          IconButton(
            tooltip: _isGroup ? '群信息' : '详细资料',
            onPressed: _isGroup
                ? _openGroupInfo
                : () => _openProfile(widget.target.username),
            icon: const Icon(Icons.more_horiz, size: 21),
            color: AppTheme.textSecondary,
          ),
        ],
      ),
    );
  }

  Widget _messageArea() {
    if (_loading) {
      return const Center(
        child: SizedBox(
          width: 22,
          height: 22,
          child: CircularProgressIndicator(strokeWidth: 2.2),
        ),
      );
    }
    if (_error.isNotEmpty && _messages.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 30),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(
                Icons.cloud_off_outlined,
                size: 40,
                color: Color(0xFFB0BACD),
              ),
              const SizedBox(height: 10),
              Text(
                _error,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 13,
                  color: AppTheme.textSecondary,
                ),
              ),
              const SizedBox(height: 12),
              GestureDetector(
                onTap: _loadHistory,
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 16,
                    vertical: 8,
                  ),
                  decoration: BoxDecoration(
                    color: AppTheme.primary,
                    borderRadius: BorderRadius.circular(9),
                  ),
                  child: const Text(
                    '重新加载',
                    style: TextStyle(fontSize: 12.5, color: Colors.white),
                  ),
                ),
              ),
            ],
          ),
        ),
      );
    }
    if (_messages.isEmpty) {
      return const Center(
        child: Text(
          '还没有消息，说点什么吧',
          style: TextStyle(fontSize: 12.5, color: Color(0xFFA6B0C3)),
        ),
      );
    }

    return NotificationListener<ScrollNotification>(
      onNotification: (notification) {
        if (notification.metrics.pixels < 90) unawaited(_loadOlder());
        return false;
      },
      child: ListView.builder(
        controller: _scroll,
        padding: const EdgeInsets.only(top: 8, bottom: 12),
        itemCount: _rows.length + (_loadingMore ? 1 : 0),
        itemBuilder: (context, index) {
          if (index == 0 && _loadingMore) {
            return const Padding(
              padding: EdgeInsets.symmetric(vertical: 12),
              child: Center(
                child: SizedBox(
                  width: 16,
                  height: 16,
                  child: CircularProgressIndicator(strokeWidth: 2),
                ),
              ),
            );
          }
          final rowIndex = _loadingMore ? index - 1 : index;
          final row = _rows[rowIndex];
          if (row is _DividerRow) {
            return Padding(
              padding: const EdgeInsets.symmetric(vertical: 10),
              child: Center(
                child: Text(
                  row.text,
                  style: const TextStyle(
                    fontSize: 11,
                    color: Color(0xFFA6B0C3),
                  ),
                ),
              ),
            );
          }
          final message = (row as _MessageRow).message;
          return ChatMessageBubble(
            message: message,
            showTime: row.showTime,
            avatarOf: _avatarOf,
            showSender: _isGroup && !message.mine,
            playingVoice: _playingId == message.id,
            onTapAvatar: (msg) => _openProfile(msg.sender),
            onRetry: _retry,
            onRecall: _recall,
            onTapImage: (msg) =>
                setState(() => _lightbox = resolveUploadUrl(msg.mediaPath)),
            onTapVoice: _toggleVoice,
            onTapVideo: _openVideo,
          );
        },
      ),
    );
  }

  Widget _recallBar() {
    return Container(
      color: const Color(0xFFFFF6E5),
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 9),
      child: Row(
        children: [
          const Expanded(
            child: Text(
              '撤回这条消息？',
              style: TextStyle(fontSize: 12.5, color: Color(0xFF8A5A00)),
            ),
          ),
          GestureDetector(
            onTap: () => setState(() => _pendingRecall = null),
            child: const Padding(
              padding: EdgeInsets.symmetric(horizontal: 10, vertical: 4),
              child: Text(
                '取消',
                style: TextStyle(fontSize: 12.5, color: AppTheme.textSecondary),
              ),
            ),
          ),
          GestureDetector(
            onTap: _doRecall,
            child: const Padding(
              padding: EdgeInsets.symmetric(horizontal: 6, vertical: 4),
              child: Text(
                '撤回',
                style: TextStyle(
                  fontSize: 12.5,
                  fontWeight: FontWeight.w600,
                  color: Color(0xFFD93025),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _uploadBanner() {
    return Container(
      color: const Color(0xFFEFF5FF),
      padding: const EdgeInsets.symmetric(vertical: 7),
      child: const Row(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          SizedBox(
            width: 12,
            height: 12,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
          SizedBox(width: 8),
          Text(
            '正在上传…',
            style: TextStyle(fontSize: 12, color: AppTheme.primary),
          ),
        ],
      ),
    );
  }

  Widget _inputArea() {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFEDF1F7))),
      ),
      padding: const EdgeInsets.fromLTRB(10, 8, 10, 8),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              _toolButton(
                icon: Icons.image_outlined,
                tooltip: '发送图片',
                onTap: _uploading ? null : _pickImage,
              ),
              _toolButton(
                icon: Icons.videocam_outlined,
                tooltip: '发送视频',
                onTap: _uploading ? null : _pickVideo,
              ),
              _toolButton(
                icon: Icons.auto_awesome,
                tooltip: _isGroup ? '群聊助手' : '对话小助手',
                onTap: _openAi,
                highlight: true,
              ),
              if (_isGroup)
                _toolButton(
                  icon: Icons.smart_toy_outlined,
                  tooltip: '召唤小悠',
                  onTap: _summonBot,
                ),
              const SizedBox(width: 4),
            ],
          ),
          const SizedBox(height: 6),
          Row(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              Expanded(
                child: _voiceMode
                    ? _holdToTalkButton()
                    : Container(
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
                          focusNode: _inputFocus,
                          maxLength: kMaxChatTextLength,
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
                            contentPadding: EdgeInsets.symmetric(vertical: 9),
                            hintText: '输入消息…',
                            hintStyle: TextStyle(
                              fontSize: 13.5,
                              color: Color(0xFFAFB9CB),
                            ),
                          ),
                          onChanged: _onInputChanged,
                        ),
                      ),
              ),
              const SizedBox(width: 6),
              _voiceToggleButton(),
              if (!_voiceMode) ...[
                const SizedBox(width: 6),
                ValueListenableBuilder<TextEditingValue>(
                  valueListenable: _input,
                  builder: (context, value, _) => _sendButton(value.text),
                ),
              ],
            ],
          ),
        ],
      ),
    );
  }

  Widget _toolButton({
    required IconData icon,
    required String tooltip,
    VoidCallback? onTap,
    bool highlight = false,
  }) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        width: 34,
        height: 34,
        margin: const EdgeInsets.only(right: 2),
        decoration: BoxDecoration(
          color: highlight ? const Color(0xFFEFF4FF) : Colors.transparent,
          borderRadius: BorderRadius.circular(9),
        ),
        child: Icon(
          icon,
          size: 19,
          color: highlight ? AppTheme.primary : const Color(0xFF7C8BA6),
        ),
      ),
    );
  }

  Widget _voiceToggleButton() {
    return GestureDetector(
      onTap: () {
        if (_recording) _cancelRecord();
        setState(() => _voiceMode = !_voiceMode);
        if (_voiceMode) FocusScope.of(context).unfocus();
      },
      child: Container(
        width: 38,
        height: 38,
        decoration: BoxDecoration(
          color: _voiceMode ? const Color(0xFFEFF4FF) : const Color(0xFFF4F6FA),
          borderRadius: BorderRadius.circular(10),
        ),
        child: Icon(
          _voiceMode ? Icons.keyboard_alt_outlined : Icons.mic_none_rounded,
          size: 20,
          color: _voiceMode ? AppTheme.primary : const Color(0xFF7C8BA6),
        ),
      ),
    );
  }

  /// 微信式「按住 说话」：按下即录，上滑 60px 取消，松手发送。
  Widget _holdToTalkButton() {
    final cancel = _willCancelRecord;
    final Color background;
    final Color foreground;
    final Color border;
    if (_recording) {
      background = cancel ? const Color(0xFFFCE8E6) : const Color(0xFFEFF4FF);
      foreground = cancel ? const Color(0xFFD93025) : AppTheme.primary;
      border = cancel ? const Color(0xFFF6C7C3) : const Color(0xFFC9DAFF);
    } else {
      background = const Color(0xFFF4F6FA);
      foreground = const Color(0xFF5B6478);
      border = const Color(0xFFE9EDF3);
    }
    final label = _recording ? (cancel ? '松开手指，取消发送' : '松手发送') : '按住 说话';

    return Listener(
      behavior: HitTestBehavior.opaque,
      onPointerDown: (event) {
        if (_recording || _encodingVoice) return;
        _recordPointerOrigin = event.localPosition;
        _recordPressActive = true;
        setState(() => _willCancelRecord = false);
        unawaited(_startRecord());
      },
      onPointerMove: (event) {
        if (!_recording || _recordPointerOrigin == null) return;
        final dy = event.localPosition.dy - _recordPointerOrigin!.dy;
        final nextCancel = dy < -60;
        if (nextCancel != _willCancelRecord) {
          setState(() => _willCancelRecord = nextCancel);
          if (nextCancel) HapticFeedback.mediumImpact();
        }
      },
      onPointerUp: (_) {
        _recordPressActive = false;
        if (_recording) unawaited(_finishRecord());
      },
      onPointerCancel: (_) {
        _recordPressActive = false;
        _cancelRecord();
      },
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 120),
        height: 38,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(10),
          border: Border.all(color: border),
        ),
        child: Text(
          label,
          style: TextStyle(
            fontSize: 14,
            fontWeight: FontWeight.w500,
            color: foreground,
          ),
        ),
      ),
    );
  }

  Widget _sendButton(String text) {
    final enabled = text.trim().isNotEmpty;
    return GestureDetector(
      onTap: enabled ? _sendText : null,
      child: Container(
        width: 44,
        height: 38,
        decoration: BoxDecoration(
          color: enabled ? AppTheme.primary : const Color(0xFFDDE5F2),
          borderRadius: BorderRadius.circular(10),
        ),
        child: const Icon(Icons.send_rounded, size: 18, color: Colors.white),
      ),
    );
  }

  /// 录音浮层：不遮挡全屏，只悬在输入框上方，和微信的按压面板一致。
  Widget _recordOverlay() {
    final cancel = _willCancelRecord;
    return Positioned(
      left: 0,
      right: 0,
      bottom: 104,
      child: IgnorePointer(
        child: Center(
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 120),
            width: 228,
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 12),
            decoration: BoxDecoration(
              color: cancel ? const Color(0xF2D93025) : const Color(0xF2202A3D),
              borderRadius: BorderRadius.circular(16),
              boxShadow: const [
                BoxShadow(
                  color: Color(0x33000000),
                  blurRadius: 18,
                  offset: Offset(0, 8),
                ),
              ],
            ),
            child: _encodingVoice
                ? const Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: Colors.white,
                        ),
                      ),
                      SizedBox(width: 10),
                      Text(
                        '正在发送语音…',
                        style: TextStyle(fontSize: 13, color: Colors.white),
                      ),
                    ],
                  )
                : _recordingPanel(cancel),
          ),
        ),
      ),
    );
  }

  Widget _recordingPanel(bool cancel) {
    const variations = [0.45, 0.75, 1.0, 0.6, 0.9, 0.5, 0.85, 0.65];
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        ValueListenableBuilder<double>(
          valueListenable: _recordLevel,
          builder: (context, level, _) => Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              for (var i = 0; i < 20; i++)
                Container(
                  width: 3,
                  height:
                      6 +
                      26 * level * variations[i % variations.length] +
                      3 * variations[i % variations.length],
                  margin: const EdgeInsets.symmetric(horizontal: 1.5),
                  decoration: BoxDecoration(
                    color: Colors.white.withValues(alpha: 0.5 + level * 0.5),
                    borderRadius: BorderRadius.circular(2),
                  ),
                ),
            ],
          ),
        ),
        const SizedBox(height: 10),
        ValueListenableBuilder<int>(
          valueListenable: _recordSecondsTick,
          builder: (context, seconds, _) {
            final safe = seconds.clamp(0, kMaxVoiceSeconds);
            return Text(
              '0:${safe.toString().padLeft(2, '0')} / 1:00',
              style: const TextStyle(
                fontSize: 13,
                color: Colors.white,
                fontWeight: FontWeight.w500,
              ),
            );
          },
        ),
        const SizedBox(height: 8),
        ValueListenableBuilder<int>(
          valueListenable: _recordSecondsTick,
          builder: (context, seconds, _) {
            final percent = (seconds / kMaxVoiceSeconds).clamp(0.0, 1.0);
            return SizedBox(
              width: 180,
              child: ClipRRect(
                borderRadius: BorderRadius.circular(3),
                child: Container(
                  height: 3,
                  color: Colors.white24,
                  child: Align(
                    alignment: Alignment.centerLeft,
                    child: FractionallySizedBox(
                      widthFactor: percent,
                      child: Container(
                        color: percent > 0.83
                            ? const Color(0xFFFFB4AB)
                            : Colors.white70,
                      ),
                    ),
                  ),
                ),
              ),
            );
          },
        ),
        const SizedBox(height: 8),
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 3),
          decoration: BoxDecoration(
            color: cancel ? Colors.white24 : Colors.transparent,
            borderRadius: BorderRadius.circular(6),
          ),
          child: Text(
            cancel ? '松开手指，取消发送' : '上滑取消 · 松手发送',
            style: TextStyle(
              fontSize: 11.5,
              color: Colors.white.withValues(alpha: 0.85),
            ),
          ),
        ),
      ],
    );
  }

  Widget _lightboxView() {
    return Positioned.fill(
      child: GestureDetector(
        onTap: () => setState(() => _lightbox = ''),
        child: Container(
          color: Colors.black,
          child: Stack(
            children: [
              Positioned.fill(
                child: InteractiveViewer(
                  minScale: 1,
                  maxScale: 4,
                  child: Center(
                    child: Image.network(
                      _lightbox,
                      fit: BoxFit.contain,
                      errorBuilder: (context, error, stack) => const Icon(
                        Icons.broken_image_outlined,
                        color: Colors.white24,
                        size: 42,
                      ),
                    ),
                  ),
                ),
              ),
              Positioned(
                right: 12,
                top: MediaQuery.paddingOf(context).top + 8,
                child: GestureDetector(
                  onTap: () => setState(() => _lightbox = ''),
                  child: Container(
                    width: 34,
                    height: 34,
                    decoration: const BoxDecoration(
                      color: Color(0x66000000),
                      shape: BoxShape.circle,
                    ),
                    child: const Icon(
                      Icons.close,
                      size: 18,
                      color: Colors.white,
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  /// 视频全屏覆盖层：复用 lightbox 的内联覆盖模式，不新增路由层级。
  Widget _videoView() {
    final controller = _videoController;
    return Positioned.fill(
      child: Container(
        color: Colors.black,
        child: Stack(
          alignment: Alignment.center,
          children: [
            if (controller != null && controller.value.isInitialized)
              GestureDetector(
                onTap: () {
                  if (controller.value.isPlaying) {
                    controller.pause();
                  } else {
                    controller.play();
                  }
                  setState(() {});
                },
                child: Center(
                  child: AspectRatio(
                    aspectRatio: controller.value.aspectRatio,
                    child: VideoPlayer(controller),
                  ),
                ),
              )
            else if (_videoError.isEmpty)
              const CircularProgressIndicator(color: Colors.white70)
            else
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 32),
                child: Text(
                  _videoError,
                  textAlign: TextAlign.center,
                  style: const TextStyle(color: Colors.white70, fontSize: 14),
                ),
              ),
            Positioned(
              right: 12,
              top: MediaQuery.paddingOf(context).top + 8,
              child: GestureDetector(
                onTap: _closeVideo,
                child: Container(
                  width: 34,
                  height: 34,
                  decoration: const BoxDecoration(
                    color: Color(0x66000000),
                    shape: BoxShape.circle,
                  ),
                  child: const Icon(Icons.close, size: 18, color: Colors.white),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _toastView() {
    return Positioned(
      left: 24,
      right: 24,
      bottom: _aiOpen ? 24 : 120,
      child: IgnorePointer(
        child: Center(
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 9),
            decoration: BoxDecoration(
              color: const Color(0xE6202A3D),
              borderRadius: BorderRadius.circular(10),
            ),
            child: Text(
              _toast,
              textAlign: TextAlign.center,
              style: const TextStyle(fontSize: 12.5, color: Colors.white),
            ),
          ),
        ),
      ),
    );
  }
}

/// 消息流里的一行：日期分割线或一条消息。
sealed class _Row {
  const _Row();
}

class _DividerRow extends _Row {
  const _DividerRow(this.text);

  final String text;
}

class _MessageRow extends _Row {
  const _MessageRow(this.message, {required this.showTime});

  final ChatMessage message;
  final bool showTime;
}
