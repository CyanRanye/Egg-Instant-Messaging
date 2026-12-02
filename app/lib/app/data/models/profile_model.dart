/// 当前登录用户的个人资料（对应后端 `UserProfileServiceImpl#baseProfile`）。
class MyProfile {
  const MyProfile({
    this.username = '',
    this.nickname = '',
    this.avatar = '',
    this.bio = '',
    this.region = '',
    this.gender = '',
    this.phone = '',
    this.email = '',
    this.titleName = '',
    this.titleColor = '',
    this.ipRegion = '',
    this.age = 0,
    this.level = 0,
    this.joinDate = '',
    this.works = const [],
  });

  final String username;
  final String nickname;

  /// 后端存的是文件名（如 `uuid_xxx.png`），展示时拼 `/uploads/` 前缀。
  final String avatar;
  final String bio;
  final String region;

  /// MALE / FEMALE / SECRET
  final String gender;
  final String phone;
  final String email;
  final String titleName;
  final String titleColor;
  final String ipRegion;

  /// 0 表示未填写。
  final int age;
  final int level;

  /// 原始注册时间（ISO 字符串，可能为空）。
  final String joinDate;

  /// 作品列表。
  final List<ProfileWork> works;

  String get displayName => nickname.isNotEmpty ? nickname : username;

  int get worksCount => works.length;

  String get genderText {
    switch (gender) {
      case 'MALE':
        return '男';
      case 'FEMALE':
        return '女';
      default:
        return '保密';
    }
  }

  /// 等级进度：与 Web 端一致，每级 10%，满级 100%。
  double get levelProgress => (level.clamp(0, 10)) / 10;

  /// `2025-11` 形式，用于概览统计。
  String get joinYearMonth {
    final parsed = parseProfileDate(joinDate);
    if (parsed == null) return '';
    return '${parsed.year}-${_two(parsed.month)}';
  }

  /// `加入于 2025年11月`。
  String get joinFullText {
    final parsed = parseProfileDate(joinDate);
    if (parsed == null) return '';
    return '加入于 ${parsed.year}年${parsed.month}月';
  }

  factory MyProfile.fromJson(Map<String, dynamic> json) {
    return MyProfile(
      username: _asString(json['username']),
      nickname: _asString(json['nickname']),
      avatar: _asString(json['avatar']),
      bio: _asString(json['bio']),
      region: _asString(json['region']),
      gender: _asString(json['gender']),
      phone: _asString(json['phone']),
      email: _asString(json['email']),
      titleName: _asString(json['titleName']),
      titleColor: _asString(json['titleColor']),
      ipRegion: _asString(json['ipRegion']),
      age: _asInt(json['age']),
      level: _asInt(json['level']),
      joinDate: _asDateString(json['joinDate']),
      works: ProfileWork.listFromJson(json['works']),
    );
  }

  MyProfile copyWith({
    String? nickname,
    String? avatar,
    String? bio,
    String? region,
    String? gender,
    String? phone,
    String? email,
    int? age,
    String? joinDate,
    List<ProfileWork>? works,
  }) {
    return MyProfile(
      username: username,
      nickname: nickname ?? this.nickname,
      avatar: avatar ?? this.avatar,
      bio: bio ?? this.bio,
      region: region ?? this.region,
      gender: gender ?? this.gender,
      phone: phone ?? this.phone,
      email: email ?? this.email,
      titleName: titleName,
      titleColor: titleColor,
      ipRegion: ipRegion,
      age: age ?? this.age,
      level: level,
      joinDate: joinDate ?? this.joinDate,
      works: works ?? this.works,
    );
  }
}

/// 个人作品（图片 / 视频），对应后端 `user.works` 里的一个数组元素。
class ProfileWork {
  const ProfileWork({
    required this.id,
    required this.path,
    this.description = '',
    this.uploadTime = '',
  });

  final String id;

  /// 后端存储的文件名，展示时拼 `/uploads/`。
  final String path;
  final String description;
  final String uploadTime;

  factory ProfileWork.fromJson(Map<String, dynamic> json) {
    return ProfileWork(
      id: _asString(json['id']),
      path: _asString(json['path']),
      description: _asString(json['description']),
      uploadTime: _asString(json['uploadTime']),
    );
  }

  static List<ProfileWork> listFromJson(Object? raw) {
    if (raw is! List) return const [];
    return raw
        .whereType<Map>()
        .map((e) => ProfileWork.fromJson(Map<String, dynamic>.from(e)))
        .where((work) => work.path.isNotEmpty)
        .toList();
  }
}

/// 后端时间字段兼容处理：
/// - 标准 ISO 字符串（`2025-11-30T12:00:00`）原样返回；
/// - Jackson 未注册 JavaTimeModule 时 LocalDateTime 会序列化成数组
///   `[2025,11,30,12,0,0]`，这里拼回 ISO 字符串，避免前端拿到一个 `[` 就崩。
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

/// 解析后端时间字符串，失败返回 null。
DateTime? parseProfileDate(String raw) {
  final text = raw.trim();
  if (text.isEmpty) return null;
  return DateTime.tryParse(text);
}

String _two(int value) => value.toString().padLeft(2, '0');

String _asString(Object? value) {
  if (value == null) return '';
  final text = value.toString().trim();
  return text == 'null' ? '' : text;
}

int _asInt(Object? value) {
  if (value is int) return value;
  if (value is num) return value.toInt();
  if (value == null) return 0;
  return int.tryParse(value.toString()) ?? 0;
}
