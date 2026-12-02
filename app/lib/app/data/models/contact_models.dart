/// 通讯录相关数据模型。
///
/// 字段与后端 `ContactServiceImpl` / `GroupServiceImpl` 返回的 Map 一一对应，
/// 解析时统一做类型兜底（后端可能返回 int / String / null 混杂）。
library;

/// JSON 读取工具：统一处理 null、数字与字符串混杂。
int _asInt(Object? value, [int fallback = 0]) {
  if (value is int) return value;
  if (value is num) return value.toInt();
  if (value is String) return int.tryParse(value) ?? fallback;
  return fallback;
}

String _asString(Object? value) => value == null ? '' : value.toString();

bool _asBool(Object? value) {
  if (value is bool) return value;
  if (value is num) return value != 0;
  if (value is String) return value == 'true' || value == '1';
  return false;
}

/// 通用分页结果（对应后端 PageResult）。
class PagedResult<T> {
  const PagedResult({
    required this.items,
    required this.total,
    required this.page,
    required this.totalPages,
  });

  final List<T> items;
  final int total;
  final int page;
  final int totalPages;

  static const PagedResult<Never> empty = PagedResult<Never>(
    items: [],
    total: 0,
    page: 1,
    totalPages: 0,
  );

  bool get hasMore => page < totalPages;

  /// 兼容三种返回形态：标准分页对象、纯数组、null。
  static PagedResult<T> parse<T>(
    Object? raw,
    T Function(Map<String, dynamic>) parseItem, {
    int fallbackPage = 1,
  }) {
    if (raw is List) {
      final items = raw
          .whereType<Map>()
          .map((e) => parseItem(Map<String, dynamic>.from(e)))
          .toList();
      return PagedResult<T>(
        items: items,
        total: items.length,
        page: fallbackPage,
        totalPages: items.isEmpty ? 0 : 1,
      );
    }
    if (raw is Map) {
      final map = Map<String, dynamic>.from(raw);
      final records = map['records'];
      final items = records is List
          ? records
                .whereType<Map>()
                .map((e) => parseItem(Map<String, dynamic>.from(e)))
                .toList()
          : <T>[];
      final page = _asInt(map['page'], fallbackPage);
      final totalPages = _asInt(map['totalPages'], items.isEmpty ? 0 : 1);
      return PagedResult<T>(
        items: items,
        total: _asInt(map['total'], items.length),
        page: page < 1 ? fallbackPage : page,
        totalPages: totalPages,
      );
    }
    return PagedResult<T>(
      items: const [],
      total: 0,
      page: fallbackPage,
      totalPages: 0,
    );
  }
}

/// 用户摘要：好友列表、搜索结果、推荐用户、黑名单共用。
class ContactUser {
  const ContactUser({
    required this.username,
    required this.nickname,
    this.avatar = '',
    this.online = false,
    this.isFriend = false,
    this.isCurrentUser = false,
    this.requestPending = false,
    this.requestedMe = false,
  });

  final String username;
  final String nickname;

  /// 相对路径（后端返回 `xxx.jpg`），展示时拼 `/uploads/`。
  final String avatar;
  final bool online;

  /// 搜索结果里的关系标记，用于决定「添加 / 已是好友 / 已申请 / 待你确认」。
  final bool isFriend;
  final bool isCurrentUser;
  final bool requestPending;
  final bool requestedMe;

  String get displayName => nickname.isNotEmpty ? nickname : username;

  ContactUser copyWith({
    String? avatar,
    bool? online,
    bool? isFriend,
    bool? isCurrentUser,
    bool? requestPending,
    bool? requestedMe,
  }) {
    return ContactUser(
      username: username,
      nickname: nickname,
      avatar: avatar ?? this.avatar,
      online: online ?? this.online,
      isFriend: isFriend ?? this.isFriend,
      isCurrentUser: isCurrentUser ?? this.isCurrentUser,
      requestPending: requestPending ?? this.requestPending,
      requestedMe: requestedMe ?? this.requestedMe,
    );
  }

  factory ContactUser.fromJson(Map<String, dynamic> json) {
    return ContactUser(
      username: _asString(json['username']),
      nickname: _asString(json['nickname']),
      avatar: _asString(json['avatar']),
      online: _asBool(json['online']),
      isFriend: _asBool(json['isFriend']),
      isCurrentUser: _asBool(json['isCurrentUser']),
      requestPending: _asBool(json['requestPending']),
      requestedMe: _asBool(json['requestedMe']),
    );
  }
}

/// 好友请求（我收到的）。
class FriendRequestItem {
  const FriendRequestItem({
    required this.requestId,
    required this.fromUser,
    required this.fromNickname,
    required this.createdAt,
    this.avatar = '',
  });

  final int requestId;
  final String fromUser;
  final String fromNickname;
  final String createdAt;

  /// 发起方头像文件名；后端 `request-list` 新增字段，老版本可能为空。
  final String avatar;

  String get displayName => fromNickname.isNotEmpty ? fromNickname : fromUser;

  factory FriendRequestItem.fromJson(Map<String, dynamic> json) {
    return FriendRequestItem(
      requestId: _asInt(json['requestId']),
      fromUser: _asString(json['fromUser']),
      fromNickname: _asString(json['fromNickname']),
      createdAt: _asString(json['createdAt']),
      avatar: _asString(json['fromAvatar']),
    );
  }
}

/// 群聊摘要：我的群聊 / 我管理的群聊 / 群搜索共用。
class GroupSummary {
  const GroupSummary({
    required this.id,
    required this.name,
    this.owner = '',
    this.ownerNickname = '',
    this.totalMembers = 0,
    this.avatar = '',
    this.description = '',
    this.createdAt = '',
    this.isOwner = false,
    this.isFull = false,
  });

  final int id;
  final String name;
  final String owner;
  final String ownerNickname;
  final int totalMembers;
  final String avatar;
  final String description;
  final String createdAt;
  final bool isOwner;
  final bool isFull;

  String get ownerDisplayName =>
      ownerNickname.isNotEmpty ? ownerNickname : owner;

  factory GroupSummary.fromJson(Map<String, dynamic> json) {
    return GroupSummary(
      id: _asInt(json['id']),
      name: _asString(json['name']),
      owner: _asString(json['owner']),
      ownerNickname: _asString(json['ownerNickname']),
      totalMembers: _asInt(json['totalMembers']),
      avatar: _asString(json['avatar']),
      description: _asString(json['description']),
      createdAt: _asString(json['createdAt']),
      isOwner: _asBool(json['isOwner']),
      isFull: _asBool(json['isFull']),
    );
  }
}

/// 群成员。
class GroupMemberItem {
  const GroupMemberItem({
    required this.username,
    required this.nickname,
    this.avatar = '',
    this.isOwner = false,
    this.isSelf = false,
  });

  final String username;
  final String nickname;
  final String avatar;
  final bool isOwner;
  final bool isSelf;

  String get displayName => nickname.isNotEmpty ? nickname : username;

  GroupMemberItem copyWith({String? avatar}) {
    return GroupMemberItem(
      username: username,
      nickname: nickname,
      avatar: avatar ?? this.avatar,
      isOwner: isOwner,
      isSelf: isSelf,
    );
  }

  factory GroupMemberItem.fromJson(Map<String, dynamic> json) {
    return GroupMemberItem(
      username: _asString(json['username']),
      nickname: _asString(json['nickname']),
      avatar: _asString(json['avatar']),
      isOwner: _asBool(json['isOwner']),
      isSelf: _asBool(json['isSelf']),
    );
  }
}

/// 入群申请：我的申请（groupOwner/groupAvatar 有值）与待处理申请（applicant 有值）共用。
class GroupJoinRequestItem {
  const GroupJoinRequestItem({
    required this.id,
    required this.groupId,
    required this.groupName,
    this.groupOwner = '',
    this.groupOwnerNickname = '',
    this.groupAvatar = '',
    this.applicant = '',
    this.applicantNickname = '',
    this.createdAt = '',
  });

  final int id;
  final int groupId;
  final String groupName;
  final String groupOwner;
  final String groupOwnerNickname;
  final String groupAvatar;
  final String applicant;
  final String applicantNickname;
  final String createdAt;

  String get groupOwnerDisplayName =>
      groupOwnerNickname.isNotEmpty ? groupOwnerNickname : groupOwner;

  String get applicantDisplayName =>
      applicantNickname.isNotEmpty ? applicantNickname : applicant;

  factory GroupJoinRequestItem.fromJson(Map<String, dynamic> json) {
    return GroupJoinRequestItem(
      id: _asInt(json['id']),
      groupId: _asInt(json['groupId']),
      groupName: _asString(json['groupName']),
      groupOwner: _asString(json['groupOwner']),
      groupOwnerNickname: _asString(json['groupOwnerNickname']),
      groupAvatar: _asString(json['groupAvatar']),
      applicant: _asString(json['applicant']),
      applicantNickname: _asString(json['applicantNickname']),
      createdAt: _asString(json['createdAt']),
    );
  }
}

/// 群机器人「小悠」状态（对应后端 `GroupBotServiceImpl#status`）。
class GroupBotInfo {
  const GroupBotInfo({
    this.available = false,
    this.bound = false,
    this.enabled = false,
    this.roleEnabled = false,
    this.isOwner = false,
    this.memberCount = 0,
    this.minGroupMembers = 0,
    this.reason = '',
    this.message = '',
    this.roleName = '',
    this.cooldownSeconds = 0,
  });

  final bool available;
  final bool bound;
  final bool enabled;
  final bool roleEnabled;
  final bool isOwner;
  final int memberCount;
  final int minGroupMembers;
  final String reason;
  final String message;
  final String roleName;
  final int cooldownSeconds;

  /// 群主是否可以开启：角色启用且人数达标。
  bool get canEnable =>
      roleEnabled && memberCount >= minGroupMembers && isOwner;

  String get statusText {
    if (available) {
      return enabled ? '已开启，群成员可在群聊里召唤' : '可用';
    }
    return message.isEmpty ? '暂不可用' : message;
  }

  factory GroupBotInfo.fromJson(Map<String, dynamic> json) {
    return GroupBotInfo(
      available: _asBool(json['available']),
      bound: _asBool(json['bound']),
      enabled: _asBool(json['enabled']),
      roleEnabled: _asBool(json['roleEnabled']),
      isOwner: _asBool(json['isOwner']),
      memberCount: _asInt(json['memberCount']),
      minGroupMembers: _asInt(json['minGroupMembers']),
      reason: _asString(json['reason']),
      message: _asString(json['message']),
      roleName: _asString(json['roleName']),
      cooldownSeconds: _asInt(json['cooldownSeconds']),
    );
  }
}

/// 推荐用户分页结果：users + 下一次「换一批」用的 seed。
class RecommendPage {
  const RecommendPage({required this.users, this.seed});

  final List<ContactUser> users;
  final int? seed;
}

/// 用户资料（通讯录详情页展示用）。
class UserProfile {
  const UserProfile({
    required this.username,
    required this.nickname,
    this.avatar = '',
    this.bio = '',
    this.region = '',
    this.titleName = '',
    this.titleColor = '',
    this.gender = '',
    this.ipRegion = '',
    this.phone = '',
    this.email = '',
    this.level = 0,
    this.age = 0,
    this.joinDate = '',
    this.works = const [],
    this.isSelf = false,
    this.isFriend = false,
    this.hasRelationInfo = false,
  });

  final String username;
  final String nickname;
  final String avatar;
  final String bio;
  final String region;
  final String titleName;
  final String titleColor;
  final String gender;
  final String ipRegion;

  /// 手机号 / 邮箱（后端 profile 接口下发，可能为空串）。
  final String phone;
  final String email;
  final int level;
  final int age;

  /// 注册时间（原始 ISO 字符串）。
  final String joinDate;

  /// 作品路径列表（相对 `/uploads/`）。
  final List<String> works;

  /// 是否就是当前登录用户。
  final bool isSelf;

  /// 是否已经是好友。
  final bool isFriend;

  /// 后端是否返回了关系字段。
  ///
  /// 老版本后端只返回基础资料，此时前端退回"调用方传入的关系提示"来判断，
  /// 避免把陌生人当成好友展示删除好友/发消息按钮。
  final bool hasRelationInfo;

  String get displayName => nickname.isNotEmpty ? nickname : username;

  String get genderText {
    switch (gender.toUpperCase()) {
      case 'MALE':
        return '男';
      case 'FEMALE':
        return '女';
      default:
        return '保密';
    }
  }

  /// `加入于 2025年11月`
  String get joinFullText {
    final parsed = DateTime.tryParse(joinDate.trim());
    if (parsed == null) return '';
    return '加入于 ${parsed.year}年${parsed.month}月';
  }

  /// `2025-11-30`
  String get joinDayText {
    final parsed = DateTime.tryParse(joinDate.trim());
    if (parsed == null) return '';
    final month = parsed.month.toString().padLeft(2, '0');
    final day = parsed.day.toString().padLeft(2, '0');
    return '${parsed.year}-$month-$day';
  }

  UserProfile copyWith({
    bool? isSelf,
    bool? isFriend,
    bool? hasRelationInfo,
    List<String>? works,
  }) {
    return UserProfile(
      username: username,
      nickname: nickname,
      avatar: avatar,
      bio: bio,
      region: region,
      titleName: titleName,
      titleColor: titleColor,
      gender: gender,
      ipRegion: ipRegion,
      phone: phone,
      email: email,
      level: level,
      age: age,
      joinDate: joinDate,
      works: works ?? this.works,
      isSelf: isSelf ?? this.isSelf,
      isFriend: isFriend ?? this.isFriend,
      hasRelationInfo: hasRelationInfo ?? this.hasRelationInfo,
    );
  }

  factory UserProfile.fromJson(Map<String, dynamic> json) {
    final rawWorks = json['works'];
    final works = rawWorks is List
        ? rawWorks
              .whereType<Map>()
              .map((e) => _asString(e['path']))
              .where((path) => path.isNotEmpty)
              .toList()
        : <String>[];
    return UserProfile(
      username: _asString(json['username']),
      nickname: _asString(json['nickname']),
      avatar: _asString(json['avatar']),
      bio: _asString(json['bio']),
      region: _asString(json['region']),
      titleName: _asString(json['titleName']),
      titleColor: _asString(json['titleColor']),
      gender: _asString(json['gender']),
      ipRegion: _asString(json['ipRegion']),
      phone: _asString(json['phone']),
      email: _asString(json['email']),
      level: _asInt(json['level']),
      age: _asInt(json['age']),
      joinDate: _asDateString(json['joinDate']),
      works: works,
      isSelf: _asBool(json['isSelf']),
      isFriend: _asBool(json['isFriend']),
      hasRelationInfo:
          json.containsKey('isFriend') || json.containsKey('isSelf'),
    );
  }
}

/// 后端时间字段兼容：字符串原样返回，数组（Jackson 未注册 JSR310 模块）拼回 ISO。
String _asDateString(Object? value) {
  if (value == null) return '';
  if (value is String) return value.trim() == 'null' ? '' : value.trim();
  if (value is List && value.length >= 3) {
    final parts = value.map((e) => int.tryParse(e.toString()) ?? 0).toList();
    final date =
        '${parts[0].toString().padLeft(4, '0')}-'
        '${parts[1].toString().padLeft(2, '0')}-'
        '${parts[2].toString().padLeft(2, '0')}';
    if (parts.length >= 5) {
      return '${date}T${parts[3].toString().padLeft(2, '0')}:'
          '${parts[4].toString().padLeft(2, '0')}:00';
    }
    return date;
  }
  return value.toString().trim();
}
