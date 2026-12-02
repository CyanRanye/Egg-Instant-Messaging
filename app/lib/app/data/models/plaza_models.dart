/// 广场数据模型：帖子、留言、平台公告。
///
/// 字段与后端 `PlazaServiceImpl#toPostVo` / `#toCommentVo` 一一对应，
/// 与 Web 端 `views/user/chat/Plaza.vue` 使用的结构保持一致。
library;

/// 可见范围：公开。
const int kVisibilityPublic = 1;

/// 可见范围：仅限好友。
const int kVisibilityFriends = 2;

/// 可见范围：私密（仅自己）。
const int kVisibilityPrivate = 3;

/// 帖子。
class PlazaPost {
  PlazaPost({
    required this.id,
    required this.username,
    required this.nickname,
    required this.avatar,
    required this.content,
    required this.images,
    required this.voice,
    required this.voiceDuration,
    required this.visibility,
    required this.ipRegion,
    required this.commentCount,
    required this.createdAt,
    required this.updatedAt,
    required this.mine,
    this.expanded = false,
  });

  final int id;
  final String username;
  final String nickname;
  final String avatar;

  /// 正文，纯媒体帖为 null。
  final String? content;

  /// 图片对象 key 列表（如 `post/uuid_a.jpg`），最多 9 张。
  final List<String> images;

  /// 语音对象 key，仅 1 条，与图片互斥。
  final String? voice;

  /// 语音时长（秒）。
  final int voiceDuration;

  /// 1-公开 2-仅限好友 3-私密。
  final int visibility;

  /// 发布时的 IP 属地（如「广东深圳」）。
  final String? ipRegion;

  final int commentCount;
  final DateTime? createdAt;
  final DateTime? updatedAt;

  /// 是否本人发布（后端按 viewer 计算）。
  final bool mine;

  /// 长文是否已展开（仅 UI 状态，不参与序列化）。
  bool expanded;

  String get displayName => nickname.isNotEmpty ? nickname : username;

  /// 属地为空时与 Web 端一致地显示「未知属地」。
  String get ipRegionText {
    final region = ipRegion?.trim() ?? '';
    return region.isEmpty ? '未知属地' : region;
  }

  String get visibilityLabel => switch (visibility) {
    kVisibilityPrivate => '私密',
    kVisibilityFriends => '仅限好友',
    _ => '公开',
  };

  String get timeText => formatPlazaTime(createdAt);

  /// 正文超过 140 字或 4 行就折叠（与 Web 端 `isLong` 完全一致）。
  bool get isLong => isLongContent(content);

  bool get hasImages => images.isNotEmpty;

  bool get hasVoice => (voice?.trim().isNotEmpty ?? false);

  PlazaPost copyWith({
    String? content,
    int? visibility,
    DateTime? updatedAt,
    int? commentCount,
    bool? expanded,
  }) {
    return PlazaPost(
      id: id,
      username: username,
      nickname: nickname,
      avatar: avatar,
      content: content ?? this.content,
      images: images,
      voice: voice,
      voiceDuration: voiceDuration,
      visibility: visibility ?? this.visibility,
      ipRegion: ipRegion,
      commentCount: commentCount ?? this.commentCount,
      createdAt: createdAt,
      updatedAt: updatedAt ?? this.updatedAt,
      mine: mine,
      expanded: expanded ?? this.expanded,
    );
  }

  factory PlazaPost.fromJson(Map<String, dynamic> json) {
    final rawImages = json['images'];
    return PlazaPost(
      id: _asInt(json['id']),
      username: _asString(json['username']),
      nickname: _asString(json['nickname']),
      avatar: _asString(json['avatar']),
      content: _asNullableString(json['content']),
      images: rawImages is List
          ? rawImages
                .map((e) => e?.toString().trim() ?? '')
                .where((e) => e.isNotEmpty)
                .toList()
          : const [],
      voice: _asNullableString(json['voice']),
      voiceDuration: _asInt(json['voiceDuration']),
      visibility: _asInt(json['visibility'], fallback: kVisibilityPublic),
      ipRegion: _asNullableString(json['ipRegion']),
      commentCount: _asInt(json['commentCount']),
      createdAt: parsePlazaDate(json['createdAt']),
      updatedAt: parsePlazaDate(json['updatedAt']),
      mine: json['mine'] == true,
    );
  }
}

/// 帖子留言。
class PlazaComment {
  const PlazaComment({
    required this.id,
    required this.postId,
    required this.username,
    required this.nickname,
    required this.avatar,
    required this.content,
    required this.ipRegion,
    required this.createdAt,
  });

  final int id;
  final int postId;
  final String username;
  final String nickname;
  final String avatar;
  final String content;
  final String? ipRegion;
  final DateTime? createdAt;

  String get displayName => nickname.isNotEmpty ? nickname : username;

  String get ipRegionText {
    final region = ipRegion?.trim() ?? '';
    return region.isEmpty ? '未知属地' : region;
  }

  String get timeText => formatPlazaTime(createdAt);

  factory PlazaComment.fromJson(Map<String, dynamic> json) {
    return PlazaComment(
      id: _asInt(json['id']),
      postId: _asInt(json['postId']),
      username: _asString(json['username']),
      nickname: _asString(json['nickname']),
      avatar: _asString(json['avatar']),
      content: _asString(json['content']),
      ipRegion: _asNullableString(json['ipRegion']),
      createdAt: parsePlazaDate(json['createdAt']),
    );
  }
}

/// 平台公告。
class PlazaAnnouncement {
  const PlazaAnnouncement({
    required this.id,
    required this.tag,
    required this.title,
    required this.content,
    required this.publisher,
    required this.publishTime,
    required this.updatedAt,
  });

  final int id;
  final String tag;
  final String title;
  final String content;
  final String publisher;
  final DateTime? publishTime;
  final DateTime? updatedAt;

  /// 公告的折叠阈值比帖子大（160 字 / 5 行），与 Web 端保持一致。
  bool get isLong =>
      content.isNotEmpty &&
      (content.length > 160 || content.split('\n').length > 5);

  /// 公告时间用绝对时间（`2026/12/01 17:20:00`），不是相对时间。
  String get timeText => formatPlazaAbsolute(publishTime);

  factory PlazaAnnouncement.fromJson(Map<String, dynamic> json) {
    return PlazaAnnouncement(
      id: _asInt(json['id']),
      tag: _asString(json['tag']),
      title: _asString(json['title']),
      content: _asString(json['content']),
      publisher: _asString(json['publisher']),
      publishTime: parsePlazaDate(json['publishTime']),
      updatedAt: parsePlazaDate(json['updatedAt']),
    );
  }
}

// ── 解析工具 ──────────────────────────────────────────────────────────

String _asString(Object? value) {
  if (value == null) return '';
  final text = value.toString().trim();
  return text == 'null' ? '' : text;
}

String? _asNullableString(Object? value) {
  final text = _asString(value);
  return text.isEmpty ? null : text;
}

int _asInt(Object? value, {int fallback = 0}) {
  if (value is num) return value.toInt();
  if (value is String) return int.tryParse(value) ?? fallback;
  return fallback;
}

/// 后端未注册 JSR310 模块时 `LocalDateTime` 会序列化成 `[2026,12,1,17,20,0]`，
/// 正常情况下是 ISO 字符串。两种都要能解析，否则时间会整列变空。
DateTime? parsePlazaDate(Object? value) {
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

/// 长文判定：>140 字或 >4 行。
bool isLongContent(String? text) {
  if (text == null || text.isEmpty) return false;
  return text.length > 140 || text.split('\n').length > 4;
}

/// 相对时间：刚刚 / N 分钟前 / N 小时前 / N 天前 / 月-日 / 年-月-日。
/// 与 Web 端 `formatTime` 的档位完全一致。
String formatPlazaTime(DateTime? time) {
  if (time == null) return '';
  final local = time.toLocal();
  final diff = DateTime.now().difference(local);
  if (diff.isNegative) return '刚刚';
  if (diff.inSeconds < 60) return '刚刚';
  if (diff.inMinutes < 60) return '${diff.inMinutes} 分钟前';
  if (diff.inHours < 24) return '${diff.inHours} 小时前';
  if (diff.inDays < 7) return '${diff.inDays} 天前';
  String two(int n) => n.toString().padLeft(2, '0');
  if (local.year == DateTime.now().year) {
    return '${two(local.month)}-${two(local.day)}';
  }
  return '${local.year}-${two(local.month)}-${two(local.day)}';
}

/// 绝对时间：`2026/12/01 17:20:00`（公告用）。
String formatPlazaAbsolute(DateTime? time) {
  if (time == null) return '';
  final local = time.toLocal();
  String two(int n) => n.toString().padLeft(2, '0');
  return '${local.year}/${two(local.month)}/${two(local.day)} '
      '${two(local.hour)}:${two(local.minute)}:${two(local.second)}';
}
