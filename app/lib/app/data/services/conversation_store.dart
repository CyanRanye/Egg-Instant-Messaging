import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:get_storage/get_storage.dart';

import '../models/chat_models.dart';
import '../models/contact_models.dart';
import 'chat_api.dart';
import 'contacts_service.dart';
import 'session_service.dart';

/// 会话列表的本地状态与聚合。
///
/// 服务端只提供「谁跟你有过消息」和「最后一条是什么」，而置顶、删除、
/// 免打扰是纯本地行为（用户明确要求不走服务端），所以这三件事统一放在这里，
/// 用 GetStorage 持久化，冷启动先按本地缓存渲染再拉服务端刷新。
///
/// 关键规则：**删除会话 ≠ 删除消息**。删除只是把会话从列表里藏起来，
/// 一旦有新消息推送到达，[applyIncoming] 会把它重新放回列表顶部。
class ConversationStore extends ChangeNotifier {
  ConversationStore._();

  static final ConversationStore instance = ConversationStore._();

  static const _pinnedKey = 'eim_chat_pinned';
  static const _hiddenKey = 'eim_chat_hidden';
  static const _mutedKey = 'eim_chat_muted';
  static const _cacheKey = 'eim_chat_cache';

  final GetStorage _box = GetStorage();
  final ChatApi _api = ChatApi();
  final ContactsService _contacts = ContactsService();

  final Map<String, ConversationItem> _items = <String, ConversationItem>{};

  Set<String> _pinned = <String>{};
  Set<String> _hidden = <String>{};
  Set<String> _muted = <String>{};

  /// groupId → 群名。来源：refresh() 的「我的群」列表和聊天页打开时注册。
  /// 被删群会话靠新消息复活时，帧里只有数字 id，群名从这里兜底。
  final Map<int, String> _groupTitles = <int, String>{};

  bool _loading = false;
  String _error = '';
  DateTime? _lastRefresh;

  /// 高频路径（收消息）的写盘合并计时器。
  ///
  /// 之前每来一条消息都全量序列化整个会话缓存并落盘，消息密集时
  /// 主 isolate 上全是 JSON 编码。合并到一帧之外的一次写入即可。
  Timer? _persistDebounce;
  static const Duration _persistDelay = Duration(milliseconds: 300);

  /// 当前打开着的会话 key（`p:username` / `g:groupId`），由 ChatSession 维护。
  /// 用户正看着的会话不允许被服务端旧未读数刷出红点。
  String? activeKey;

  bool get loading => _loading;
  String get error => _error;

  /// 已排序的会话列表：置顶在前，其余按最后消息时间倒序。
  List<ConversationItem> get items {
    final list = _items.values.toList()..sort((a, b) => a.compareTo(b));
    return list;
  }

  /// 私聊 + 群聊未读合计，用于底部 tab 红点。
  int get totalUnread =>
      _items.values.fold(0, (sum, item) => sum + item.unread);

  bool isPinned(String key) => _pinned.contains(key);
  bool isMuted(String key) => _muted.contains(key);

  ConversationItem? byKey(String key) => _items[key];

  /// 冷启动：只读本地缓存，不发网络请求。
  void loadLocal() {
    _pinned = _readSet(_pinnedKey);
    _hidden = _readSet(_hiddenKey);
    _muted = _readSet(_mutedKey);
    final cached = _box.read<dynamic>(_cacheKey);
    if (cached is Map) {
      cached.forEach((key, value) {
        if (value is! Map) return;
        final item = _decache(key.toString(), value);
        if (item == null) return;
        // 用户删掉（藏起来）的会话不要因为本地缓存又冒出来：
        // 只有真正来了新消息，applyIncoming 才会把它解锁。
        if (_hidden.contains(key.toString())) return;
        item
          ..pinned = _pinned.contains(key)
          ..muted = _muted.contains(key);
        _items[key] = item;
      });
    }
    notifyListeners();
  }

  /// 拉服务端最新会话：好友列表 + 会话摘要 + 未读数 + 群聊摘要。
  ///
  /// 四个请求并发：任何一个失败都只影响自己那部分，不会让整页空掉。
  Future<void> refresh() async {
    if (_loading) return;
    final self = SessionService.instance.currentUsername;
    if (self == null || self.isEmpty) return;
    _loading = true;
    _error = '';
    notifyListeners();

    try {
      final results = await Future.wait<dynamic>([
        _loadFriends(),
        _api.conversationSummaries(),
        _api.unreadCounts(),
        _api.groupSummaries(),
      ]);
      final friends = results[0] as Map<String, ContactUser>;
      final summaries = results[1] as Map<String, PrivateSummary>;
      final unread = results[2] as Map<String, int>;
      final groups = results[3] as ({List<GroupChatSummary> items, int total});

      final next = <String, ConversationItem>{};

      // 私聊：只收录「有过消息」的好友。没聊过的人从通讯录发起，不占会话列表。
      for (final entry in summaries.entries) {
        final username = entry.key;
        final summary = entry.value;
        final friend = friends[username];
        final preview = summary.mine
            ? '我: ${_summaryPreview(summary)}'
            : _summaryPreview(summary);
        final item = ConversationItem(
          kind: ChatKind.private,
          title: friend != null ? friend.displayName : username,
          avatar: friend?.avatar ?? '',
          preview: preview,
          time: summary.time,
          unread: unread[username] ?? 0,
          online: friend?.online ?? false,
          username: username,
        );
        next[item.key] = item;
      }

      // 群里没说过话的不算「有会话」，但本地缓存过的一定要保留。
      for (final group in groups.items) {
        if (group.groupName.isNotEmpty) {
          _groupTitles[group.groupId] = group.groupName;
        }
        final item = ConversationItem(
          kind: ChatKind.group,
          title: group.groupName,
          avatar: group.avatar,
          preview: group.previewFor(self),
          time: group.lastMessageTime,
          groupId: group.groupId,
          memberCount: group.totalMembers,
        );
        if (group.lastMessage.isEmpty && !_items.containsKey(item.key)) {
          continue;
        }
        next[item.key] = item;
      }

      // 保留已经藏起来但有缓存预览的会话（本地删除的，靠新消息恢复）。
      for (final entry in _items.entries) {
        next.putIfAbsent(entry.key, () => entry.value);
      }

      // 用户已删除的会话不许因服务端摘要复活 —— 服务端不知道「本地删除」这回事，
      // 它的摘要永远包含所有聊过的私聊和所有加入的群。只有 applyIncoming
      // 收到真正的新消息时才会把 _hidden 里的键解锁放回列表。
      next.removeWhere((key, _) => _hidden.contains(key));

      // 恢复本地状态与未读数：服务端没返回未读（比如群聊）就用本地的。
      final merged = <String, ConversationItem>{};
      for (final entry in next.entries) {
        final old = _items[entry.key];
        final item = entry.value;
        item.pinned = _pinned.contains(entry.key);
        item.muted = _muted.contains(entry.key);
        if (entry.key == activeKey) {
          // 用户正看着这个会话：红点必须保持清零（服务器 markRead 可能还没生效）。
          item.unread = 0;
        } else if (item.unread == 0 && old != null) {
          item.unread = old.unread;
        }
        item.time ??= old?.time;
        if (item.preview.isEmpty) item.preview = old?.preview ?? '';
        merged[entry.key] = item;
      }

      _items
        ..clear()
        ..addAll(merged);
      _lastRefresh = DateTime.now();
      await _persistCache();
    } catch (e) {
      _error = '会话加载失败：$e';
    } finally {
      _loading = false;
      notifyListeners();
    }
  }

  /// 进聊天页时补一次联系人数字 id（历史接口只认 id）。
  Future<int?> ensureContactId(String username, int? current) async {
    if (current != null && current > 0) return current;
    final profile = await _api.profileOf(username);
    final id = profile?.id;
    if (id == null) return null;
    final item = _items['p:$username'];
    if (item != null) {
      item.contactId = id;
      if (profile != null) {
        if (profile.nickname.isNotEmpty) item.title = profile.nickname;
        if (profile.avatar.isNotEmpty) item.avatar = profile.avatar;
      }
      notifyListeners();
    }
    return id;
  }

  /// 收到一条私聊消息：更新预览、未读，并把被删掉的会话重新放回列表。
  void applyIncoming({
    required String username,
    required String nickname,
    required String avatar,
    required String preview,
    required DateTime time,
    required bool mine,
    bool isCurrentConversation = false,
  }) {
    final key = 'p:$username';
    // 被本地删除的会话：新消息一到就恢复显示（用户的明确要求）。
    _hidden.remove(key);
    final existing = _items[key];
    final item =
        existing ??
        ConversationItem(
          kind: ChatKind.private,
          title: nickname.isNotEmpty ? nickname : username,
          avatar: avatar,
          username: username,
        );
    item
      ..preview = mine ? '我: $preview' : preview
      ..time = time
      ..online = true;
    if (nickname.isNotEmpty) item.title = nickname;
    if (avatar.isNotEmpty) item.avatar = avatar;
    if (!mine && !isCurrentConversation) item.unread += 1;
    _items[key] = item;
    _schedulePersist();
    notifyListeners();
  }

  /// 聊天页打开群会话时注册群名，供被删会话复活时兜底标题。
  void rememberGroupTitle(int groupId, String title) {
    if (title.isEmpty) return;
    _groupTitles[groupId] = title;
  }

  /// 收到一条群消息：更新预览与时间，不增加未读（App 端群聊不做提醒）。
  /// [mine] 为 true 时预览带「我:」前缀（用户自己在群里发的消息也要进列表）。
  void applyGroupIncoming({
    required int groupId,
    required String groupName,
    required String preview,
    required DateTime time,
    bool mine = false,
  }) {
    final key = 'g:$groupId';
    _hidden.remove(key);
    final existing = _items[key];
    final resolvedTitle =
        groupName.isNotEmpty ? groupName : (_groupTitles[groupId] ?? '');
    final item =
        existing ??
        ConversationItem(
          kind: ChatKind.group,
          title: resolvedTitle,
          groupId: groupId,
        );
    item
      ..preview = mine ? '我: $preview' : preview
      ..time = time;
    if (resolvedTitle.isNotEmpty) item.title = resolvedTitle;
    _items[key] = item;
    _schedulePersist();
    notifyListeners();
  }

  /// 服务端推的在线状态变化。
  void setOnline(String username, bool online) {
    final item = _items['p:$username'];
    if (item == null || item.online == online) return;
    item.online = online;
    notifyListeners();
  }

  /// 补齐会话头像（新会话 / 横幅跳转场景，列表项和缓存里还没有头像）。
  void updateAvatar(String key, String avatar) {
    if (avatar.isEmpty) return;
    final item = _items[key];
    if (item == null || item.avatar == avatar) return;
    item.avatar = avatar;
    _schedulePersist();
    notifyListeners();
  }

  /// 打开会话：本地清零未读，并通知服务端。
  ///
  /// 打开瞬间 contactId 可能还没解析出来（冷启动），此时先补查一次
  /// 再调服务端 mark-all-as-read —— 否则服务端未读数不清零，
  /// 下一次 refresh 会把红点顶回来。
  Future<void> markRead(String key) async {
    final item = _items[key];
    if (item != null && item.unread != 0) {
      item.unread = 0;
      notifyListeners();
    }
    if (key.startsWith('p:')) {
      final username = key.substring(2);
      final contactId = item?.contactId;
      if (contactId != null && contactId > 0) {
        unawaited(_api.markRead(contactId));
      } else {
        unawaited(() async {
          final id = await ensureContactId(username, null);
          if (id != null) await _api.markRead(id);
        }());
      }
    }
    _schedulePersist();
  }

  /// 一键已读。
  Future<void> markAllRead() async {
    for (final item in _items.values) {
      item.unread = 0;
    }
    notifyListeners();
    await _api.markAllRead();
    _schedulePersist();
  }

  /// 置顶 / 取消置顶。
  Future<void> togglePin(String key) async {
    if (_pinned.contains(key)) {
      _pinned.remove(key);
    } else {
      _pinned.add(key);
    }
    final item = _items[key];
    if (item != null) item.pinned = _pinned.contains(key);
    notifyListeners();
    await _writeSet(_pinnedKey, _pinned);
  }

  /// 消息免打扰（本地）。
  Future<void> toggleMute(String key) async {
    if (_muted.contains(key)) {
      _muted.remove(key);
    } else {
      _muted.add(key);
    }
    final item = _items[key];
    if (item != null) item.muted = _muted.contains(key);
    notifyListeners();
    await _writeSet(_mutedKey, _muted);
  }

  /// 删除会话（只从列表移除，不删聊天记录）。
  Future<void> hide(String key) async {
    _hidden.add(key);
    _items.remove(key);
    notifyListeners();
    await _writeSet(_hiddenKey, _hidden);
    await _flushPersist();
  }

  /// 退出群聊后清掉对应会话。
  Future<void> removeGroup(int groupId) async {
    final key = 'g:$groupId';
    _items.remove(key);
    _hidden.remove(key);
    notifyListeners();
    await _flushPersist();
  }

  /// 换账号登录时清理全部本地会话状态。
  Future<void> clear() async {
    _persistDebounce?.cancel();
    _persistDebounce = null;
    _items.clear();
    _pinned = <String>{};
    _hidden = <String>{};
    _muted = <String>{};
    activeKey = null;
    notifyListeners();
    await _box.remove(_pinnedKey);
    await _box.remove(_hiddenKey);
    await _box.remove(_mutedKey);
    await _box.remove(_cacheKey);
  }

  // ── 内部 ──

  /// 拉全部好友（会话列表要按 username 换昵称头像，分页拉完为止）。
  Future<Map<String, ContactUser>> _loadFriends() async {
    final map = <String, ContactUser>{};
    for (var page = 1; page <= 5; page++) {
      final result = await _contacts.contactList(page: page, size: 100);
      if (!result.isOk || result.data == null) break;
      final data = result.data!;
      for (final user in data.items) {
        map[user.username] = user;
      }
      if (data.items.length < 100) break;
    }
    return map;
  }

  String _summaryPreview(PrivateSummary summary) {
    if (summary.msgType == kMsgVoice) return '[语音]';
    if (summary.msgType == kMsgImage) return '[图片]';
    if (summary.msgType == kMsgVideo) return '[视频]';
    return summary.lastMessage;
  }

  Set<String> _readSet(String key) {
    final raw = _box.read<dynamic>(key);
    if (raw is List) {
      return raw.map((item) => item.toString()).toSet();
    }
    return <String>{};
  }

  Future<void> _writeSet(String key, Set<String> value) =>
      _box.write(key, value.toList());

  Map<String, dynamic> _cacheValue(ConversationItem item) => {
    'kind': item.kind.name,
    'title': item.title,
    'avatar': item.avatar,
    'preview': item.preview,
    'time': item.time?.toIso8601String(),
    'unread': item.unread,
    'username': item.username,
    'groupId': item.groupId,
    'memberCount': item.memberCount,
  };

  ConversationItem? _decache(String key, Map<dynamic, dynamic> raw) {
    final isGroup = raw['kind'] == ChatKind.group.name;
    final username = (raw['username'] ?? '').toString();
    final groupId = raw['groupId'] is num ? (raw['groupId'] as num).toInt() : null;
    if (isGroup && groupId == null) return null;
    if (!isGroup && username.isEmpty) return null;
    return ConversationItem(
      kind: isGroup ? ChatKind.group : ChatKind.private,
      title: (raw['title'] ?? '').toString(),
      avatar: (raw['avatar'] ?? '').toString(),
      preview: (raw['preview'] ?? '').toString(),
      time: DateTime.tryParse((raw['time'] ?? '').toString()),
      unread: raw['unread'] is num ? (raw['unread'] as num).toInt() : 0,
      username: username,
      groupId: groupId,
      memberCount: raw['memberCount'] is num
          ? (raw['memberCount'] as num).toInt()
          : 0,
    );
  }

  Future<void> _persistCache() async {
    final map = <String, dynamic>{};
    for (final entry in _items.entries) {
      map[entry.key] = _cacheValue(entry.value);
    }
    await _box.write(_cacheKey, map);
  }

  /// 合并写盘：短时间内多次变更只落一次。
  void _schedulePersist() {
    _persistDebounce?.cancel();
    _persistDebounce = Timer(_persistDelay, () {
      _persistDebounce = null;
      unawaited(_persistCache());
    });
  }

  /// 立即落盘（删除会话、退出群等需要马上持久化的场景）。
  Future<void> _flushPersist() async {
    _persistDebounce?.cancel();
    _persistDebounce = null;
    await _persistCache();
  }

  /// 上次成功刷新的时间，供下拉刷新提示用。
  DateTime? get lastRefresh => _lastRefresh;
}
