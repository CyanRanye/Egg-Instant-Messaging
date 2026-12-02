/// 聊天数据模型：私聊 / 群聊消息、会话条目、群聊摘要。
///
/// 字段与后端 `PrivateMessageQueryServiceImpl#convertToMap`、
/// `GroupChatServiceImpl#convertToMap` 一一对应，展示口径与 Web 端
/// `views/user/chat/PrivateChat.vue`、`GroupChat.vue` 保持一致。
library;

/// 消息类型（后端 `msgType`）。
const int kMsgText = 1;
const int kMsgImage = 2;
const int kMsgVoice = 3;
const int kMsgVideo = 4;

/// 发送者类型：普通用户 / 群机器人「小悠」。
const int kSenderUser = 0;
const int kSenderBot = 2;

/// 语音上限，与后端 `PrivateMessage.VOICE_MAX_SECONDS` 对齐。
const int kMaxVoiceSeconds = 60;

/// 单条文本消息上限（Web 端聊天框 2000 字）。
const int kMaxChatTextLength = 2000;

/// 会话类型。
enum ChatKind { private, group }

/// 一条消息的发送状态。只有本人发出的消息才有意义。
enum ChatSendState {
  /// 已上屏、等回执
  sending,

  /// 服务端已落库（拿到真实 id）
  sent,

  /// 发送失败，可点重试
  failed,
}

/// 一条聊天消息（私聊与群聊共用）。
///
/// 私聊用 `sender` + `receiver` 定位会话，群聊用 `groupId`；
/// 媒体统一放在 [mediaPath]（私聊叫 `tp`，群聊叫 `imagePath`），
/// 前端按 [msgType] 决定渲染成图片 / 语音 / 视频。
class ChatMessage {
  ChatMessage({
    required this.id,
    required this.sender,
    required this.content,
    required this.sentTime,
    this.clientId,
    this.senderNickname = '',
    this.mediaPath = '',
    this.msgType = kMsgText,
    this.voiceDuration = 0,
    this.ipRegion = '',
    this.senderType = kSenderUser,
    this.groupId,
    this.receiver = '',
    this.mine = false,
    this.recalled = false,
    this.sendState = ChatSendState.sent,
    this.failReason = '',
  });

  /// 服务端 Snowflake id（字符串，避免 JS 精度问题）；本地乐观消息是毫秒时间戳。
  String id;

  /// 本地临时 id，用于把服务端回执/错误帧对回本地消息。
  final String? clientId;

  /// 发送者账户号。
  final String sender;

  /// 发送者昵称（展示优先用它）。
  final String senderNickname;

  /// 接收者账户号，仅私聊有值。
  final String receiver;

  final String content;

  /// 发送时间（本地时区）。
  final DateTime sentTime;

  /// 媒体相对路径（如 `chat-image/xxx.jpg`），文本消息为空。
  final String mediaPath;

  final int msgType;
  final int voiceDuration;

  /// 发送者 IP 属地，群聊里机器人消息为空。
  String ipRegion;

  /// 0-普通用户 2-群机器人。
  final int senderType;

  /// 群 id，仅群聊有值。
  final int? groupId;

  /// 是否本人发出。
  final bool mine;

  bool recalled;

  ChatSendState sendState;

  String failReason;

  /// 追加到列表尾部时是否需要补一条日期分割线（由页面维护，模型不参与）。
  bool get isMedia => msgType != kMsgText && mediaPath.isNotEmpty;

  String get displaySender =>
      senderNickname.isNotEmpty ? senderNickname : sender;

  /// 一个稳定的 key：服务端 id 优先，本地消息用 clientId。
  String get rowKey => id.isNotEmpty ? id : (clientId ?? '');

  /// 能否撤回：必须是本人发出、未撤回、且已经拿到服务端 id（19 位雪花号）。
  ///
  /// 本地临时 id 是 13 位毫秒时间戳，拿它去撤回服务端删不到真实消息。
  bool canRecallAt(DateTime now) {
    if (!mine || recalled) return false;
    if (sendState != ChatSendState.sent) return false;
    if (id.length < 16) return false;
    return now.difference(sentTime) <= const Duration(minutes: 2);
  }

  /// 会话列表里的一行预览文案。
  String get previewText {
    if (recalled) return mine ? '你撤回了一条消息' : '$displaySender 撤回了一条消息';
    switch (msgType) {
      case kMsgVoice:
        return '[语音]';
      case kMsgImage:
        return '[图片]';
      case kMsgVideo:
        return '[视频]';
      default:
        return content;
    }
  }

  /// 由历史 / 推送帧构造。`tp` 与 `imagePath` 两种字段名都要兼容。
  factory ChatMessage.fromJson(
    Map<String, dynamic> json, {
    required String selfUsername,
    int? fallbackGroupId,
  }) {
    final sender = _asString(json['sender']);
    final tp = _asString(json['tp']);
    final imagePath = _asString(json['imagePath']);
    final media = tp.isNotEmpty ? tp : imagePath;
    final rawId = json['id'];
    final id = rawId == null
        ? ''
        : (rawId is num ? rawId.toInt().toString() : rawId.toString());
    final sent = parseChatDate(json['sentTime'] ?? json['time']);
    final type = _asInt(json['msgType'], fallback: 0);
    return ChatMessage(
      id: id,
      clientId: json['clientId']?.toString(),
      sender: sender,
      senderNickname: _asString(json['senderNickname']),
      receiver: _asString(json['receiver']),
      content: _asString(json['content']),
      mediaPath: media,
      // 存量行可能没有 msgType：按后缀兜底，否则图片会渲染成空文本气泡。
      msgType: type != 0 ? type : _inferMsgType(media),
      voiceDuration: _asInt(json['voiceDuration']),
      sentTime: sent ?? DateTime.now(),
      ipRegion: _asString(json['ipRegion']),
      senderType: _asInt(json['senderType']),
      groupId: _asIntOrNull(json['groupId']) ?? fallbackGroupId,
      mine: sender.isNotEmpty && sender == selfUsername,
    );
  }

  ChatMessage copyWith({String? id, bool? recalled, ChatSendState? sendState}) {
    return ChatMessage(
      id: id ?? this.id,
      clientId: clientId,
      sender: sender,
      senderNickname: senderNickname,
      receiver: receiver,
      content: content,
      mediaPath: mediaPath,
      msgType: msgType,
      voiceDuration: voiceDuration,
      sentTime: sentTime,
      ipRegion: ipRegion,
      senderType: senderType,
      groupId: groupId,
      mine: mine,
      recalled: recalled ?? this.recalled,
      sendState: sendState ?? this.sendState,
      failReason: failReason,
    );
  }
}

/// 会话列表里的一条（私聊 / 群聊统一）。
class ConversationItem {
  ConversationItem({
    required this.kind,
    required this.title,
    this.avatar = '',
    this.preview = '',
    this.time,
    this.unread = 0,
    this.online = false,
    this.groupId,
    this.username = '',
    this.memberCount = 0,
    this.contactId,
    this.pinned = false,
    this.muted = false,
  });

  final ChatKind kind;

  /// 展示名：私聊是对方昵称，群聊是群名。
  String title;

  /// 头像相对路径；群聊未设置时为群名首字。
  String avatar;

  /// 最后一条消息预览（已带「我: 」前缀与媒体占位）。
  String preview;

  DateTime? time;

  int unread;

  bool online;

  /// 群 id，仅群聊有值。
  final int? groupId;

  /// 对方账户号，仅私聊有值。
  final String username;

  /// 对方数字 id，拉历史消息要用。可能为 null（还没查到）。
  int? contactId;

  final int memberCount;

  /// 本地状态：置顶。
  bool pinned;

  /// 本地状态：消息免打扰。
  bool muted;

  /// 稳定唯一键：私聊 `p:username`，群聊 `g:groupId`。
  String get key => kind == ChatKind.private ? 'p:$username' : 'g:$groupId';

  bool get isGroup => kind == ChatKind.group;

  /// 排序权重：置顶永远在上，同组内按最后消息时间倒序。
  int compareTo(ConversationItem other) {
    if (pinned != other.pinned) return pinned ? -1 : 1;
    final a = time?.millisecondsSinceEpoch ?? 0;
    final b = other.time?.millisecondsSinceEpoch ?? 0;
    return b.compareTo(a);
  }

  ConversationItem copyWith({
    String? title,
    String? avatar,
    String? preview,
    DateTime? time,
    int? unread,
    bool? online,
    int? contactId,
    int? memberCount,
    bool? pinned,
    bool? muted,
  }) {
    return ConversationItem(
      kind: kind,
      title: title ?? this.title,
      avatar: avatar ?? this.avatar,
      preview: preview ?? this.preview,
      time: time ?? this.time,
      unread: unread ?? this.unread,
      online: online ?? this.online,
      groupId: groupId,
      username: username,
      contactId: contactId ?? this.contactId,
      memberCount: memberCount ?? this.memberCount,
      pinned: pinned ?? this.pinned,
      muted: muted ?? this.muted,
    );
  }
}

/// 群聊摘要（`/api/group-chat/summary` 的一行）。
class GroupChatSummary {
  const GroupChatSummary({
    required this.groupId,
    required this.groupName,
    this.avatar = '',
    this.description = '',
    this.totalMembers = 0,
    this.lastMessage = '',
    this.lastMsgType = kMsgText,
    this.lastMessageTime,
    this.lastSender = '',
    this.lastSenderNickname = '',
    this.lastSenderType = kSenderUser,
  });

  final int groupId;
  final String groupName;
  final String avatar;
  final String description;
  final int totalMembers;
  final String lastMessage;
  final int lastMsgType;
  final DateTime? lastMessageTime;
  final String lastSender;
  final String lastSenderNickname;
  final int lastSenderType;

  /// 群列表第二行的预览：机器人 / 他人 / 自己三种口吻。
  String previewFor(String selfUsername) {
    final text = lastMessage.isEmpty ? '暂无消息' : lastMessage;
    if (lastSenderType == kSenderBot) return '$lastSenderNickname：$text';
    if (lastSender.isEmpty) return text;
    if (lastSender == selfUsername) return '我: $text';
    return '${lastSenderNickname.isNotEmpty ? lastSenderNickname : lastSender}：$text';
  }

  factory GroupChatSummary.fromJson(Map<String, dynamic> json) {
    return GroupChatSummary(
      groupId: _asInt(json['groupId'] ?? json['id']),
      groupName: _asString(json['groupName'] ?? json['name']),
      avatar: _asString(json['avatar']),
      description: _asString(json['description']),
      totalMembers: _asInt(json['totalMembers']),
      lastMessage: _asString(json['lastMessage']),
      lastMsgType: _asInt(json['lastMsgType'], fallback: kMsgText),
      lastMessageTime: parseChatDate(json['lastMessageTime']),
      lastSender: _asString(json['lastSender']),
      lastSenderNickname: _asString(json['lastSenderNickname']),
      lastSenderType: _asInt(json['lastSenderType']),
    );
  }
}

/// 私聊会话摘要（`/api/v1/private-messages/conversation-summaries` 的一项）。
class PrivateSummary {
  const PrivateSummary({
    required this.lastMessage,
    required this.time,
    required this.mine,
    required this.msgType,
  });

  final String lastMessage;
  final DateTime? time;
  final bool mine;
  final int msgType;

  factory PrivateSummary.fromJson(Map<String, dynamic> json) {
    return PrivateSummary(
      lastMessage: _asString(json['content']),
      time: parseChatDate(json['time']),
      mine: json['mine'] == true,
      msgType: _asInt(json['msgType'], fallback: kMsgText),
    );
  }
}

/// 媒体后缀兜底：后端存量行没有 msgType 时靠它区分语音 / 视频 / 图片。
int _inferMsgType(String path) {
  if (path.isEmpty) return kMsgText;
  final lower = path.toLowerCase().split('?').first;
  if (lower.endsWith('.mp3')) return kMsgVoice;
  if (lower.endsWith('.mp4')) return kMsgVideo;
  return kMsgImage;
}

String _asString(Object? value) {
  if (value == null) return '';
  final text = value.toString();
  return text == 'null' ? '' : text;
}

int _asInt(Object? value, {int fallback = 0}) {
  if (value is num) return value.toInt();
  if (value is String) return int.tryParse(value) ?? fallback;
  return fallback;
}

int? _asIntOrNull(Object? value) {
  if (value == null) return null;
  if (value is num) return value.toInt();
  if (value is String) return int.tryParse(value);
  return null;
}

/// 后端未注册 JSR310 模块时 `LocalDateTime` 会序列化成 `[2026,12,1,17,20,0]`，
/// 正常情况下是 ISO 字符串。两种都要能解析，否则时间会整列变空。
DateTime? parseChatDate(Object? value) {
  if (value == null) return null;
  if (value is String) {
    final text = value.trim();
    if (text.isEmpty || text == 'null') return null;
    return DateTime.tryParse(text) ??
        DateTime.tryParse(text.replaceFirst(' ', 'T'));
  }
  if (value is List && value.length >= 3) {
    int at(int index, int fallback) {
      if (index >= value.length) return fallback;
      final raw = value[index];
      if (raw is num) return raw.toInt();
      return int.tryParse('$raw') ?? fallback;
    }

    return DateTime(
      at(0, 1970),
      at(1, 1),
      at(2, 1),
      at(3, 0),
      at(4, 0),
      at(5, 0),
    );
  }
  return null;
}

/// 会话列表的时间：今天显示时:分，昨天显示「昨天」，更早显示月/日。
String formatConversationTime(DateTime? time) {
  if (time == null) return '';
  final now = DateTime.now();
  final today = DateTime(now.year, now.month, now.day);
  final target = DateTime(time.year, time.month, time.day);
  final diff = today.difference(target).inDays;
  if (diff == 0) {
    return '${time.hour.toString().padLeft(2, '0')}:'
        '${time.minute.toString().padLeft(2, '0')}';
  }
  if (diff == 1) return '昨天';
  if (diff < 7) return '$diff天前';
  if (time.year == now.year) return '${time.month}/${time.day}';
  return '${time.year}/${time.month}/${time.day}';
}

/// 气泡里的时间：只显示时:分（日期由分割线承担）。
String formatBubbleTime(DateTime time) {
  return '${time.hour.toString().padLeft(2, '0')}:'
      '${time.minute.toString().padLeft(2, '0')}';
}

/// 日期分割线文案：今天 / 昨天 / 星期几 / 年月日。
String formatDateDivider(DateTime time) {
  final now = DateTime.now();
  final today = DateTime(now.year, now.month, now.day);
  final target = DateTime(time.year, time.month, time.day);
  final diff = today.difference(target).inDays;
  if (diff == 0) return '今天';
  if (diff == 1) return '昨天';
  if (diff == 2) return '前天';
  if (diff < 7) {
    const weekdays = ['一', '二', '三', '四', '五', '六', '日'];
    return '星期${weekdays[time.weekday - 1]}';
  }
  if (time.year == now.year) return '${time.month}月${time.day}日';
  return '${time.year}年${time.month}月${time.day}日';
}

bool isSameDay(DateTime a, DateTime b) =>
    a.year == b.year && a.month == b.month && a.day == b.day;
