/// 扩列相关数据模型。
///
/// 与后端 `ExpandChatHandler` 下发的 `PARTNER_INFO` 帧字段保持一致。
library;

String _asString(Object? value) => value == null ? '' : value.toString();

/// 匹配到的对方用户（后端直接下发真实昵称与头像）。
class ExpandPartner {
  const ExpandPartner({
    required this.username,
    required this.nickname,
    this.avatar = '',
    this.region = '',
  });

  final String username;
  final String nickname;

  /// 头像文件名（不含 `/uploads/` 前缀）。
  final String avatar;

  /// 对方 IP 属地（省级）。
  final String region;

  String get displayName => nickname.isNotEmpty ? nickname : username;

  factory ExpandPartner.fromJson(Map<String, dynamic> json) {
    return ExpandPartner(
      username: _asString(json['username']),
      nickname: _asString(json['nickname']),
      avatar: _asString(json['avatar']),
      region: _asString(json['region']),
    );
  }
}

/// 一条扩列聊天消息。
class ExpandChatMessage {
  const ExpandChatMessage({
    required this.text,
    required this.mine,
    this.system = false,
  });

  final String text;

  /// true 表示自己发送，false 表示对方发送或系统提示。
  final bool mine;

  /// 系统提示（匹配成功 / 聊天结束）居中展示。
  final bool system;
}

/// 本地临时历史记录：只在当前页面生命周期内有效，离开页面即清空。
class ExpandHistoryEntry {
  const ExpandHistoryEntry({required this.partner, required this.matchedAt});

  final ExpandPartner partner;
  final DateTime matchedAt;

  String get username => partner.username;
  String get displayName => partner.displayName;
  String get region => partner.region;
  String get avatar => partner.avatar;
}
