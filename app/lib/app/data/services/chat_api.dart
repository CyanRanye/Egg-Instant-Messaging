import 'dart:async';
import 'dart:convert';
import 'dart:io';

import '../models/api_result.dart';
import '../models/chat_models.dart';
import '../models/contact_models.dart';
import '../../widgets/eim_avatar.dart';
import 'api_client.dart';

/// 聊天相关 HTTP 接口。
///
/// 路径与 Web 端 `api/user/chat/PrivateChat.js`、`GroupChat.js` 对齐：
/// 网关统一前缀 `/api`，所以这里写全量路径，避免和广场等模块的写法分叉。
class ChatApi {
  ChatApi({ApiClient? client}) : _client = client ?? ApiClient();

  final ApiClient _client;

  static const _privatePrefix = '/api/v1/private-messages';
  static const _groupPrefix = '/api/group-chat';

  // ── 私聊 ──

  /// 当前登录用户的数字 id（拉历史、标记已读要用）。
  Future<int?> myUserId() async {
    final result = await _client.get<Map<String, dynamic>>('/api/profile');
    if (!result.isOk) return null;
    return _intOf(result.data?['id']);
  }

  /// 按账户号取对方资料，顺带拿到数字 id 与最新昵称头像。
  Future<({int? id, String nickname, String avatar})?> profileOf(
    String username,
  ) async {
    final result = await _client.get<Map<String, dynamic>>(
      '/api/profile/by-username',
      query: {'username': username},
    );
    if (!result.isOk || result.data == null) return null;
    final data = result.data!;
    return (
      id: _intOf(data['id']),
      nickname: (data['nickname'] ?? '').toString(),
      avatar: (data['avatar'] ?? '').toString(),
    );
  }

  /// 查询某用户的实时在线状态（后端 `GET /api/users/{username}/isOnline`）。
  ///
  /// 聊天页头部状态只靠 status_update 推送的话，刚进入永远是「离线」，
  /// 所以打开会话时主动查一次。
  Future<bool> isOnline(String username) async {
    if (username.isEmpty) return false;
    final result = await _client.get<Map<String, dynamic>>(
      '/api/users/$username/isOnline',
    );
    if (!result.isOk || result.data == null) return false;
    return result.data?['isOnline'] == true;
  }

  /// 会话摘要：每个联系人最后一条消息。
  Future<Map<String, PrivateSummary>> conversationSummaries() async {
    final result = await _client.get<Map<String, dynamic>>(
      '$_privatePrefix/conversation-summaries',
    );
    final data = result.data;
    if (!result.isOk || data == null) return const {};
    final map = <String, PrivateSummary>{};
    data.forEach((key, value) {
      if (value is Map) {
        map[key] = PrivateSummary.fromJson(
          value.map((k, v) => MapEntry(k.toString(), v)),
        );
      }
    });
    return map;
  }

  /// 各联系人未读数。
  Future<Map<String, int>> unreadCounts() async {
    final result = await _client.get<Map<String, dynamic>>(
      '$_privatePrefix/unread-counts',
    );
    final data = result.data;
    if (!result.isOk || data == null) return const {};
    final map = <String, int>{};
    data.forEach((key, value) {
      final count = _intOf(value);
      if (count != null && count > 0) map[key] = count;
    });
    return map;
  }

  /// 首屏聊天记录（最新一页，后端按时间倒序返回）。
  Future<({List<ChatMessage> messages, bool hasMore})> history({
    required String selfUsername,
    required int contactId,
    int page = 0,
    int size = 20,
  }) async {
    final result = await _client.get<Map<String, dynamic>>(
      '$_privatePrefix/history',
      query: {'contactId': contactId, 'page': page, 'size': size},
    );
    final data = result.data;
    if (!result.isOk || data == null) {
      return (messages: <ChatMessage>[], hasMore: false);
    }
    final list = (data['content'] as List? ?? const [])
        .whereType<Map>()
        .map(
          (item) => ChatMessage.fromJson(
            item.map((k, v) => MapEntry(k.toString(), v)),
            selfUsername: selfUsername,
          ),
        )
        .toList();
    final hasNext = data['hasNext'] == true || list.length >= size;
    return (messages: list, hasMore: hasNext);
  }

  /// 上翻：早于 `beforeTime` 的一页。
  Future<({List<ChatMessage> messages, bool hasMore})> olderHistory({
    required String selfUsername,
    required int contactId,
    required DateTime beforeTime,
    required String lastDisplayedId,
    int size = 20,
  }) async {
    final result = await _client.get<Map<String, dynamic>>(
      '$_privatePrefix/history/older',
      query: {
        'contactId': contactId,
        'beforeTime': _toLocalIso(beforeTime),
        if (lastDisplayedId.isNotEmpty) 'lastDisplayedId': lastDisplayedId,
        'size': size,
      },
    );
    final data = result.data;
    if (!result.isOk || data == null) {
      return (messages: <ChatMessage>[], hasMore: false);
    }
    final list = (data['content'] as List? ?? const [])
        .whereType<Map>()
        .map(
          (item) => ChatMessage.fromJson(
            item.map((k, v) => MapEntry(k.toString(), v)),
            selfUsername: selfUsername,
          ),
        )
        .toList();
    return (messages: list, hasMore: data['hasMore'] == true || list.length >= size);
  }

  /// 标记与某联系人的消息全部已读。
  Future<void> markRead(int contactId) async {
    await _client.post<dynamic>(
      '$_privatePrefix/mark-all-as-read',
      query: {'contactId': contactId},
    );
  }

  /// 一键已读（所有会话）。
  Future<void> markAllRead() async {
    await _client.post<dynamic>('$_privatePrefix/mark-all-read');
  }

  // ── 群聊 ──

  /// 我加入的群聊摘要（分页）。
  Future<({List<GroupChatSummary> items, int total})> groupSummaries({
    int page = 1,
    int size = 30,
    String keyword = '',
  }) async {
    final result = await _client.get<Map<String, dynamic>>(
      '$_groupPrefix/summary',
      query: {
        'page': page,
        'size': size,
        if (keyword.isNotEmpty) 'keyword': keyword,
      },
    );
    final data = result.data;
    if (!result.isOk || data == null) {
      return (items: <GroupChatSummary>[], total: 0);
    }
    final list = (data['records'] as List? ?? const [])
        .whereType<Map>()
        .map(
          (item) => GroupChatSummary.fromJson(
            item.map((k, v) => MapEntry(k.toString(), v)),
          ),
        )
        .toList();
    return (items: list, total: _intOf(data['total']) ?? list.length);
  }

  /// 群历史（最新一页）。
  Future<({List<ChatMessage> messages, bool hasMore})> groupHistory({
    required String selfUsername,
    required int groupId,
    int page = 0,
    int size = 20,
  }) async {
    final result = await _client.get<Map<String, dynamic>>(
      '$_groupPrefix/history/$groupId',
      query: {'page': page, 'size': size},
    );
    final data = result.data;
    if (!result.isOk || data == null) {
      return (messages: <ChatMessage>[], hasMore: false);
    }
    final list = (data['content'] as List? ?? const [])
        .whereType<Map>()
        .map(
          (item) => ChatMessage.fromJson(
            item.map((k, v) => MapEntry(k.toString(), v)),
            selfUsername: selfUsername,
            fallbackGroupId: groupId,
          ),
        )
        .toList();
    final hasNext = data['hasNext'] == true || list.length >= size;
    return (messages: list, hasMore: hasNext);
  }

  /// 群历史上翻。
  Future<({List<ChatMessage> messages, bool hasMore})> olderGroupHistory({
    required String selfUsername,
    required int groupId,
    required DateTime beforeTime,
    required String lastDisplayedId,
    int size = 20,
  }) async {
    final result = await _client.get<Map<String, dynamic>>(
      '$_groupPrefix/history/$groupId/older',
      query: {
        'beforeTime': _toLocalIso(beforeTime),
        if (lastDisplayedId.isNotEmpty) 'lastDisplayedId': lastDisplayedId,
        'size': size,
      },
    );
    final data = result.data;
    if (!result.isOk || data == null) {
      return (messages: <ChatMessage>[], hasMore: false);
    }
    final list = (data['content'] as List? ?? const [])
        .whereType<Map>()
        .map(
          (item) => ChatMessage.fromJson(
            item.map((k, v) => MapEntry(k.toString(), v)),
            selfUsername: selfUsername,
            fallbackGroupId: groupId,
          ),
        )
        .toList();
    return (messages: list, hasMore: data['hasMore'] == true || list.length >= size);
  }

  // ── 媒体上传 ──

  Future<ChatUploadResult> uploadImage(String filePath) => _client.uploadChatMedia(
    '/api/v1/files/upload-chat-image',
    filePath: filePath,
    contentType: _mimeOf(filePath, image: true),
  );

  Future<ChatUploadResult> uploadVoice(String filePath) => _client.uploadChatMedia(
    '/api/v1/files/upload-chat-voice',
    filePath: filePath,
    contentType: _mimeOf(filePath, voice: true),
  );

  Future<ChatUploadResult> uploadVideo(String filePath) => _client.uploadChatMedia(
    '/api/v1/files/upload-chat-video',
    filePath: filePath,
    contentType: 'video/mp4',
  );

  /// 把服务器上的语音下载成临时本地文件，供 audioplayers 用 DeviceFileSource 播放。
  ///
  /// 不能用 UrlSource 直接播：Android 的系统播放器走 MediaHTTPConnection，
  /// 不信任自签证书（SSLHandshakeException）。带简单磁盘缓存，
  /// 同一条语音重复点播不再重复下载。
  /// 通用聊天媒体下载：先查磁盘缓存，没有再用 Dio 拉（带自签证书信任）。
  /// 语音/视频共用，文件名按 mediaPath 的最后一段区分。
  Future<File?> downloadMedia(String mediaPath, {String cacheDir = 'eim_media_cache'}) async {
    final url = resolveUploadUrl(mediaPath);
    if (url.isEmpty) return null;
    final name = mediaPath.split('/').last;
    if (name.isEmpty) return null;
    final cached = File('${Directory.systemTemp.path}/$cacheDir/$name');
    if (cached.existsSync() && cached.lengthSync() > 0) return cached;
    final bytes = await _client.downloadBytes(url);
    if (bytes == null || bytes.isEmpty) return null;
    try {
      await cached.parent.create(recursive: true);
      await cached.writeAsBytes(bytes, flush: true);
      return cached;
    } catch (_) {
      return null;
    }
  }

  Future<File?> downloadVoice(String mediaPath) =>
      downloadMedia(mediaPath, cacheDir: 'eim_voice_cache');

  // ── AI 助手 ──

  /// 取某类型下启用的角色（1=私聊小助手 2=群聊助手）。
  Future<List<({String code, String name})>> assistRoles(int roleType) async {
    final result = await _client.get<List<dynamic>>(
      '/api/ai/assist/roles',
      query: {'roleType': roleType},
    );
    if (!result.isOk) return const [];
    return (result.data ?? const [])
        .whereType<Map>()
        .map(
          (item) => (
            code: (item['roleCode'] ?? '').toString(),
            name: (item['roleName'] ?? '').toString(),
          ),
        )
        .where((item) => item.code.isNotEmpty)
        .toList();
  }

  /// 流式生成建议，逐块回调文本增量；返回是否正常结束。
  Stream<AiAssistEvent> assistStream(Map<String, dynamic> payload) async* {
    await for (final raw in _client.ssePost('/api/ai/assist/stream', payload)) {
      Map<String, dynamic> event;
      try {
        final decoded = jsonDecode(raw);
        if (decoded is! Map) continue;
        event = decoded.map((k, v) => MapEntry(k.toString(), v));
      } catch (_) {
        continue;
      }
      switch (event['t']) {
        case 'd':
          yield AiAssistEvent.delta((event['c'] ?? '').toString());
        case 'e':
          yield AiAssistEvent.error(
            (event['c'] ?? '生成失败').toString(),
          );
        case 'end':
          yield const AiAssistEvent.done();
      }
    }
  }

  String _mimeOf(String path, {bool image = false, bool voice = false}) {
    final ext = path.toLowerCase().split('.').last;
    if (image) {
      switch (ext) {
        case 'png':
          return 'image/png';
        case 'gif':
          return 'image/gif';
        case 'webp':
          return 'image/webp';
        case 'heic':
          return 'image/heic';
        default:
          return 'image/jpeg';
      }
    }
    if (voice) {
      // m4a 是 App 端录音的真实容器，后端按扩展名+嗅探校验，类型要对应。
      return ext == 'm4a' ? 'audio/mp4' : 'audio/mpeg';
    }
    return 'application/octet-stream';
  }
}

/// AI 助手的一个流事件。
class AiAssistEvent {
  const AiAssistEvent._(this.text, this.error, this.done);

  const AiAssistEvent.delta(String text) : this._(text, '', false);
  const AiAssistEvent.error(String error) : this._('', error, false);
  const AiAssistEvent.done() : this._('', '', true);

  final String text;
  final String error;
  final bool done;
}

/// `LocalDateTime` 参数要按 `2026-12-01T23:25:22` 传，带时区后缀后端解析不了。
String _toLocalIso(DateTime time) {
  String two(int value) => value.toString().padLeft(2, '0');
  return '${time.year}-${two(time.month)}-${two(time.day)}'
      'T${two(time.hour)}:${two(time.minute)}:${two(time.second)}';
}

int? _intOf(Object? value) {
  if (value is num) return value.toInt();
  if (value is String) return int.tryParse(value);
  return null;
}

/// 便于外部判断分页是否还有更多（调用方只用元组里的 bool）。
typedef ChatPage = ({List<ChatMessage> messages, bool hasMore});

/// 联系人列表分页（复用通讯录服务，这里只是给调用方一个统一入口签名）。
typedef ContactPage = ({List<ContactUser> items, bool hasMore});

/// 供测试与调用方复用的空结果。
const ChatPage emptyChatPage = (messages: <ChatMessage>[], hasMore: false);

/// `ApiResult` 在本文件内部使用，外部若需要错误文案可用它判断。
typedef ChatApiResult = ApiResult<dynamic>;
