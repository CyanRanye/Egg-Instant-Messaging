import 'dart:async';

import '../models/chat_models.dart';
import 'app_lifecycle_service.dart';
import 'chat_hub.dart';
import 'chat_sound.dart';
import 'contacts_service.dart';
import 'dnd_service.dart';
import 'secret_chat_service.dart';
import 'system_notification_service.dart';
import 'voice_call_service.dart';
import 'conversation_store.dart';
import 'session_service.dart';

/// 全局聊天协调器：把长连接收到的私聊帧翻译成「会话列表变化 + 提示音 + 横幅」。
///
/// 聊天窗口自己也会订阅同一份帧流来渲染气泡；这里只负责**不在**聊天窗口里
/// 也要发生的事情，两处互不依赖，避免"先有鸡还是先有蛋"的初始化顺序问题。
class ChatSession {
  ChatSession._();

  static final ChatSession instance = ChatSession._();

  final ChatHub _hub = ChatHub.instance;
  final ConversationStore _store = ConversationStore.instance;

  StreamSubscription<Map<String, dynamic>>? _sub;
  StreamSubscription<Map<String, dynamic>>? _groupSub;

  /// 当前打开着的会话 key（`p:username` / `g:groupId`）。
  ///
  /// 为 null 表示用户不在任何聊天窗口里 —— 所有私聊消息都要弹横幅。
  String? _activeKey;
  String? get activeKey => _activeKey;

  bool _started = false;
  bool get started => _started;

  /// 登录成功后调用一次（幂等）。
  ///
  /// 可重复调用：被顶号 / 会话过期会走 [stop] 把 [_started] 置回 false，
  /// 但若调用方在 stop 之前又调了 start（重登竞态），这里必须能重新拉起
  /// 全部长连接 —— 之前"started 就短路"的实现让重登后的语音信令 WS
  /// 一直没重建，Web 端看人在线、打电话却提示对方不在线。
  Future<void> start() async {
    _started = true;
    ChatSoundService.instance.load();
    DndService.instance.load();
    // 「默认勿扰」偏好：登录/冷启动时按设置页开关自动进入勿扰。
    // 必须在语音服务启动前执行 —— applyDefault 同步置位勿扰状态，
    // VoiceCallService.start() 读到勿扰开启就不会拉起语音信令连接。
    unawaited(DndService.instance.applyDefault());
    unawaited(DndService.instance.syncToServer());
    unawaited(VoiceCallService.instance.start());
    _store.loadLocal();
    _sub ??= _hub.privateFrames.listen(_onPrivateFrame);
    // 群聊帧全局兜底：群连接在后台保持 join（最近打开的群），
    // 不在聊天页时也能刷新会话列表预览、恢复被删除的群会话。
    // 群聊免打扰是产品要求：无声音、无横幅、无未读计数。
    _groupSub ??= _hub.groupFrames.listen(_onGroupFrame);
    await _hub.start();
    // 密聊常驻连接：接收模式为 none 时不建连，登录后按服务端偏好决定。
    unawaited(SecretChatService.instance.start());
    unawaited(_store.refresh());
    // 登录后把「我的群」全部订阅到同一条群聊 WS：扇出引擎支持单连接多频道，
    // 这样不在任何聊天页时，所有群的新消息也能刷新会话列表预览。
    unawaited(_subscribeAllGroups());
  }

  Future<void> _subscribeAllGroups() async {
    try {
      final ids = <int>[];
      for (var page = 1; page <= 10; page++) {
        final result = await _contacts.myGroups(page: page, size: 50);
        if (!result.isOk || result.data == null) break;
        ids.addAll(result.data!.items.map((g) => g.id));
        if (!result.data!.hasMore) break;
      }
      if (ids.isNotEmpty) await _hub.joinGroups(ids);
    } catch (_) {
      // 订阅失败不影响主流程：进群页时 joinGroup 还会再补一次
    }
  }

  /// 登出 / 被顶号：断开连接并清空会话本地状态。
  Future<void> stop() async {
    _started = false;
    _activeKey = null;
    await _sub?.cancel();
    _sub = null;
    await _groupSub?.cancel();
    _groupSub = null;
    _hub.stop();
    SecretChatService.instance.stop();
    unawaited(VoiceCallService.instance.stop());
    await _store.clear();
  }

  /// 进入聊天窗口时登记，离开时清空。
  void enterConversation(String key) {
    _activeKey = key;
    _store.activeKey = key;
  }

  void leaveConversation(String key) {
    if (_activeKey == key) {
      _activeKey = null;
      _store.activeKey = null;
    }
  }

  /// 从会话列表进聊天时，把未读清零。
  Future<void> openConversation(String key) async {
    enterConversation(key);
    await _store.markRead(key);
  }

  /// 被顶号 / 需要重新拉起连接（回前台、登录态恢复）时调用。
  void ensureAlive() {
    if (!_started) return;
    _hub.ensureAlive();
    // 语音信令 WS 同样要补：后台挂起后它可能早已断开，
    // 不补的话对方拨打会直接提示「对方不在线」。
    VoiceCallService.instance.ensureAlive();
  }

  void _onPrivateFrame(Map<String, dynamic> frame) {
    final type = frame['type'];
    switch (type) {
      case 'message':
        _onMessage(frame);
      case 'status_update':
        final username = (frame['username'] ?? '').toString();
        if (username.isNotEmpty) {
          _store.setOnline(username, frame['online'] == true);
        }
      case 'unread_count':
        // 服务端推的未读总数只用于底部角标，会话级未读以 /unread-counts 为准。
        final count = frame['count'];
        if (count is num) _serverUnread = count.toInt();
      default:
        break;
    }
  }

  int _serverUnread = 0;
  int get serverUnread => _serverUnread;

  /// 群聊消息全局兜底：只刷新会话列表（预览 + 时间 + 恢复被删会话），
  /// 不响铃、不加未读、不弹横幅 —— 群聊免打扰是产品要求。
  /// 登录后已把「我的群」全部订阅到同一条 WS，所以这里收得到所有群的消息。
  void _onGroupFrame(Map<String, dynamic> frame) {
    if (frame['type'] != 'message') return;
    final groupId = frame['groupId'] is num
        ? (frame['groupId'] as num).toInt()
        : null;
    if (groupId == null) return;
    final self = SessionService.instance.currentUsername ?? '';
    final sender = (frame['sender'] ?? '').toString();
    if (sender == self) return; // 自己发的消息由聊天页自行回填
    final message = ChatMessage.fromJson(
      frame,
      selfUsername: self,
      fallbackGroupId: groupId,
    );
    _store.applyGroupIncoming(
      groupId: groupId,
      groupName: _store.byKey('g:$groupId')?.title ?? '',
      preview: _groupPreview(message),
      time: message.sentTime,
    );
  }

  String _groupPreview(ChatMessage message) {
    switch (message.msgType) {
      case kMsgVoice:
        return '[语音]';
      case kMsgImage:
        return '[图片]';
      case kMsgVideo:
        return '[视频]';
      default:
        final content = message.content;
        return content.length > 60 ? '${content.substring(0, 60)}…' : content;
    }
  }

  void _onMessage(Map<String, dynamic> frame) {
    final self = SessionService.instance.currentUsername ?? '';
    final sender = (frame['sender'] ?? '').toString();
    final receiver = (frame['receiver'] ?? '').toString();
    if (sender.isEmpty) return;
    final mine = sender == self;
    // 只关心「发给我的」和「我刚发的」，其余（理论上不会到达）忽略。
    if (!mine && receiver != self) return;

    final peer = mine ? receiver : sender;
    if (peer.isEmpty) return;

    final nickname = _firstNonEmpty([
      mine ? (frame['receiverNickname'] ?? '').toString() : '',
      (frame['senderNickname'] ?? '').toString(),
      peer,
    ]);
    // 头像优先用会话列表里缓存的；没有就异步补查并热更新横幅，
    // 不阻塞消息本身（横幅先出来比等头像更重要）。
    final key = 'p:$peer';
    String avatar = _store.byKey(key)?.avatar ?? '';
    final sentTime =
        parseChatDate(frame['time'] ?? frame['sentTime']) ?? DateTime.now();
    final preview = _previewOf(frame);
    final isActive = _activeKey == key;
    final muted = _store.isMuted(key);

    _store.applyIncoming(
      username: peer,
      nickname: nickname,
      avatar: avatar,
      preview: preview,
      time: sentTime,
      mine: mine,
      isCurrentConversation: isActive,
    );

    if (mine) return;

    final dnd = DndService.instance.enabled;
    // 用户已离开 App（未杀后台）：走系统通知栏，不再弹应用内横幅。
    // 免打扰会话与全局勿扰都不提醒。
    if (!AppLifecycleService.instance.inForeground) {
      if (!muted && !dnd) {
        unawaited(
          SystemNotificationService.instance.showMessage(
            id: peer.hashCode & 0x7fffffff,
            title: nickname,
            body: preview.isEmpty ? '[消息]' : preview,
          ),
        );
      }
      return;
    }

    // 勿扰对标 Web：开勿扰且不在当前会话时，横幅与提示音都屏蔽
    // （Web 的例外是 inPrivateChat，这里等价为 isActive）。
    if (!dnd) {
      unawaited(ChatSoundService.instance.playForIncoming(muted: muted));
    }

    // 已经在看这个会话就不弹横幅，避免重复打扰。
    if (!isActive && !muted && !dnd) {
      _hub.showBanner(
        ChatBanner(
          username: peer,
          title: nickname,
          content: preview,
          time: sentTime,
          avatar: avatar,
        ),
      );
      if (avatar.isEmpty) {
        unawaited(
          _contacts
              .avatarOf(peer)
              .then<void>((path) {
                if (path.isEmpty) return;
                // 列表项同步补齐头像（新会话列表没有头像的问题就在这修）。
                _store.updateAvatar(key, path);
                final current = _hub.banner.value;
                if (current != null &&
                    current.username == peer &&
                    current.avatar.isEmpty) {
                  // 只换头像内容，不重置横幅的自动收起计时。
                  _hub.banner.value = ChatBanner(
                    username: current.username,
                    title: current.title,
                    content: current.content,
                    time: current.time,
                    avatar: path,
                  );
                }
              })
              .catchError((Object _) {}),
        );
      }
    }
  }

  final ContactsService _contacts = ContactsService();

  String _previewOf(Map<String, dynamic> frame) {
    final msgType = frame['msgType'];
    final type = msgType is num ? msgType.toInt() : 0;
    switch (type) {
      case kMsgVoice:
        return '[语音]';
      case kMsgImage:
        return '[图片]';
      case kMsgVideo:
        return '[视频]';
      default:
        final content = (frame['content'] ?? '').toString();
        return content.length > 60 ? '${content.substring(0, 60)}…' : content;
    }
  }

  String _firstNonEmpty(List<String> values) {
    for (final value in values) {
      if (value.isNotEmpty && value != 'null') return value;
    }
    return '';
  }
}
