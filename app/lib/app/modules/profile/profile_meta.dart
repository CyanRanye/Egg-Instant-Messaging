import 'package:material_ui/material_ui.dart';

/// 省份列表（与 Web 端 Profile.vue 的 regions 完全一致）。
const List<String> kProfileRegions = <String>[
  '北京市',
  '天津市',
  '河北省',
  '山西省',
  '内蒙古自治区',
  '辽宁省',
  '吉林省',
  '黑龙江省',
  '上海市',
  '江苏省',
  '浙江省',
  '安徽省',
  '福建省',
  '江西省',
  '山东省',
  '河南省',
  '湖北省',
  '湖南省',
  '广东省',
  '广西壮族自治区',
  '海南省',
  '重庆市',
  '四川省',
  '贵州省',
  '云南省',
  '西藏自治区',
  '陕西省',
  '甘肃省',
  '青海省',
  '宁夏回族自治区',
  '新疆维吾尔自治区',
  '台湾省',
  '香港特别行政区',
  '澳门特别行政区',
  '海外',
];

/// 等级头衔（与 Web 端 LEVEL_TITLES 一致）。
class LevelTitle {
  const LevelTitle(this.level, this.name, this.color);

  final int level;
  final String name;
  final Color color;
}

const List<LevelTitle> kLevelTitles = <LevelTitle>[
  LevelTitle(1, '初来乍到', Color(0xFF43A047)),
  LevelTitle(2, '小有名气', Color(0xFF7CB342)),
  LevelTitle(3, '渐入佳境', Color(0xFFC0CA33)),
  LevelTitle(4, '常驻居民', Color(0xFFFDD835)),
  LevelTitle(5, '资深住户', Color(0xFFFFB300)),
  LevelTitle(6, '老友记', Color(0xFFFB8C00)),
  LevelTitle(7, '时光见证者', Color(0xFFF4511E)),
  LevelTitle(8, '元老级', Color(0xFFE53935)),
  LevelTitle(9, '核心骨干', Color(0xFFC62828)),
  LevelTitle(10, '永恒灯塔', Color(0xFFB71C1C)),
];

/// 未知等级时的兜底头衔。
LevelTitle levelTitleOf(int level) {
  for (final item in kLevelTitles) {
    if (item.level == level) return item;
  }
  return level <= 0 ? kLevelTitles.first : kLevelTitles.last;
}

/// 解析后端返回的 `#RRGGBB` 颜色，失败回落到品牌蓝。
Color parseProfileColor(
  String raw, {
  Color fallback = const Color(0xFF2F6BFF),
}) {
  final value = raw.trim().replaceFirst('#', '');
  if (value.length == 6) {
    final parsed = int.tryParse(value, radix: 16);
    if (parsed != null) return Color(0xFF000000 | parsed);
  }
  return fallback;
}

/// 与 Web 端 isPotentialXSS 对齐的轻量校验：资料字段不接受可执行标记。
bool containsUnsafeMarkup(String? input) {
  final text = input ?? '';
  if (text.trim().isEmpty) return false;
  const patterns = <String>[
    '<script',
    'javascript:',
    'onerror=',
    'onload=',
    'eval(',
    'document.',
    'window.',
    'alert(',
    'prompt(',
    'confirm(',
    '<iframe',
    '<object',
    '<embed',
    'vbscript:',
  ];
  final lower = text.toLowerCase();
  return patterns.any(lower.contains);
}

/// 邮箱格式（与后端 `isValidEmail` 对齐）。
final RegExp kEmailPattern = RegExp(r'^[\w-.]+@([\w-]+\.)+[\w-]{2,4}$');

/// 手机号格式（与后端一致：11 位大陆手机号）。
final RegExp kPhonePattern = RegExp(r'^1[3-9]\d{9}$');

/// 密码强度规则（与 Web 端 passwordChecks 一致）。
class PasswordChecks {
  const PasswordChecks({
    required this.lengthOk,
    required this.uppercase,
    required this.lowercase,
    required this.number,
    required this.match,
  });

  final bool lengthOk;
  final bool uppercase;
  final bool lowercase;
  final bool number;
  final bool match;

  bool get allOk => lengthOk && uppercase && lowercase && number && match;

  factory PasswordChecks.of(String password, String confirm) {
    return PasswordChecks(
      lengthOk: password.length >= 8,
      uppercase: RegExp(r'[A-Z]').hasMatch(password),
      lowercase: RegExp(r'[a-z]').hasMatch(password),
      number: RegExp(r'\d').hasMatch(password),
      match: password.isNotEmpty && password == confirm,
    );
  }

  /// 密码强度文案：弱 / 中等 / 强。
  static String strengthLabel(String password) {
    if (password.isEmpty) return '';
    var score = 0;
    if (password.length >= 8) score++;
    if (password.length >= 12) score++;
    if (RegExp(r'[A-Z]').hasMatch(password)) score++;
    if (RegExp(r'[a-z]').hasMatch(password)) score++;
    if (RegExp(r'\d').hasMatch(password)) score++;
    if (RegExp(r'[^a-zA-Z0-9]').hasMatch(password)) score++;
    if (score <= 2) return '密码强度：弱';
    if (score <= 4) return '密码强度：中等';
    return '密码强度：强';
  }

  static Color strengthColor(String password) {
    if (password.isEmpty) return const Color(0xFF9AA8BF);
    var score = 0;
    if (password.length >= 8) score++;
    if (password.length >= 12) score++;
    if (RegExp(r'[A-Z]').hasMatch(password)) score++;
    if (RegExp(r'[a-z]').hasMatch(password)) score++;
    if (RegExp(r'\d').hasMatch(password)) score++;
    if (RegExp(r'[^a-zA-Z0-9]').hasMatch(password)) score++;
    if (score <= 2) return const Color(0xFFE5484D);
    if (score <= 4) return const Color(0xFFF6A609);
    return const Color(0xFF15A34A);
  }
}
