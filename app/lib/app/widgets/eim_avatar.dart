import 'package:material_ui/material_ui.dart';

import '../config/api_config.dart';
import '../theme/app_theme.dart';

/// 拼出任意上传资源（头像 / 作品 / 群头像）的完整访问地址。
String resolveUploadUrl(String? path) {
  final raw = path?.trim() ?? '';
  if (raw.isEmpty) return '';
  if (raw.startsWith('http://') || raw.startsWith('https://')) return raw;
  final clean = raw.startsWith('/') ? raw.substring(1) : raw;
  if (clean.startsWith('uploads/')) {
    return '${ApiConfig.baseUrl}$clean';
  }
  return '${ApiConfig.baseUrl}uploads/$clean';
}

/// 拼出头像的完整访问地址。
///
/// 后端返回的是相对文件名（如 `d41d8cd9.jpg`），静态资源由网关 `/uploads/**` 暴露。
String resolveAvatarUrl(String? avatar) {
  final path = avatar?.trim() ?? '';
  if (path.isEmpty) return '';
  // 后端给没设置过头像的用户返回的是 default_avatar.png，但这个文件在
  // 当前部署里并不存在（/uploads 会返回 500）。当成"没有头像"处理，
  // 直接走本地首字头像，既好看也省掉一次必然失败的请求。
  if (path == 'default_avatar.png' || path == 'default_avatar.jpg') return '';
  return resolveUploadUrl(path);
}

/// 统一的头像组件：有图显示图，无图/加载失败显示首字，可选在线状态点。
///
/// 配色取自 QQ 风格的浅色系，按名称哈希稳定取色，保证同一个人颜色不变。
class EimAvatar extends StatelessWidget {
  const EimAvatar({
    super.key,
    required this.name,
    this.avatar,
    this.size = 44,
    this.online,
    this.isGroup = false,
    this.borderRadius,
    this.dimmed = false,
  });

  final String name;
  final String? avatar;
  final double size;

  /// null 表示不显示状态点。
  final bool? online;
  final bool isGroup;
  final BorderRadius? borderRadius;

  /// 黑名单等场景弱化显示。
  final bool dimmed;

  static const _palette = <Color>[
    Color(0xFF4C8DFF),
    Color(0xFF34C38F),
    Color(0xFFF6A609),
    Color(0xFF9B6BFF),
    Color(0xFFF2637B),
    Color(0xFF36B8C9),
    Color(0xFF7C8DB5),
    Color(0xFFE8833A),
  ];

  Color get _baseColor {
    if (name.isEmpty) return _palette.first;
    var hash = 0;
    for (final unit in name.codeUnits) {
      hash = (hash * 31 + unit) & 0x7fffffff;
    }
    return _palette[hash % _palette.length];
  }

  String get _letter {
    final trimmed = name.trim();
    if (trimmed.isEmpty) return isGroup ? '群' : '?';
    return trimmed.characters.first.toUpperCase();
  }

  @override
  Widget build(BuildContext context) {
    final url = resolveAvatarUrl(avatar);
    final radius =
        borderRadius ?? BorderRadius.circular(isGroup ? size * 0.28 : size / 2);

    Widget avatarBox = Container(
      width: size,
      height: size,
      decoration: BoxDecoration(
        color: _baseColor.withValues(alpha: dimmed ? 0.12 : 1),
        borderRadius: radius,
      ),
      clipBehavior: Clip.antiAlias,
      alignment: Alignment.center,
      child: Stack(
        alignment: Alignment.center,
        children: [
          if (url.isEmpty)
            Text(
              _letter,
              style: TextStyle(
                color: dimmed ? _baseColor : Colors.white,
                fontSize: size * 0.42,
                fontWeight: FontWeight.w600,
                height: 1.1,
              ),
            )
          else
            Image.network(
              url,
              width: size,
              height: size,
              fit: BoxFit.cover,
              // 头像都是小图，按 3 倍图解码，避免把原始大图整张读进内存。
              cacheWidth: (size * 3).round(),
              // 头像加载失败时回落到首字，避免出现破图。
              errorBuilder: (_, _, _) => Text(
                _letter,
                style: TextStyle(
                  color: dimmed ? _baseColor : Colors.white,
                  fontSize: size * 0.42,
                  fontWeight: FontWeight.w600,
                  height: 1.1,
                ),
              ),
              loadingBuilder: (context, child, progress) {
                if (progress == null) return child;
                return Text(
                  _letter,
                  style: TextStyle(
                    color: Colors.white,
                    fontSize: size * 0.42,
                    fontWeight: FontWeight.w600,
                    height: 1.1,
                  ),
                );
              },
            ),
        ],
      ),
    );

    if (online == null) return avatarBox;

    final dotSize = (size * 0.26).clamp(8.0, 13.0);
    avatarBox = Stack(
      clipBehavior: Clip.none,
      children: [
        avatarBox,
        Positioned(
          right: -1,
          bottom: -1,
          child: Container(
            width: dotSize,
            height: dotSize,
            decoration: BoxDecoration(
              color: online!
                  ? const Color(0xFF22C55E)
                  : const Color(0xFFC2CCDE),
              shape: BoxShape.circle,
              border: Border.all(color: Colors.white, width: 1.6),
            ),
          ),
        ),
      ],
    );
    return avatarBox;
  }
}

/// 未读 / 待处理数量角标（QQ 风格红点）。
class EimBadge extends StatelessWidget {
  const EimBadge({super.key, required this.count, this.max = 99});

  final int count;
  final int max;

  @override
  Widget build(BuildContext context) {
    if (count <= 0) return const SizedBox.shrink();
    final text = count > max ? '$max+' : '$count';
    return Container(
      constraints: const BoxConstraints(minWidth: 18),
      height: 18,
      padding: const EdgeInsets.symmetric(horizontal: 5),
      decoration: BoxDecoration(
        color: const Color(0xFFF5334B),
        borderRadius: BorderRadius.circular(9),
      ),
      alignment: Alignment.center,
      child: Text(
        text,
        style: const TextStyle(
          color: Colors.white,
          fontSize: 11,
          height: 1.1,
          fontWeight: FontWeight.w600,
        ),
      ),
    );
  }
}

/// 通讯录内的空态占位。
class EimEmptyState extends StatelessWidget {
  const EimEmptyState({
    super.key,
    required this.icon,
    required this.title,
    this.hint,
  });

  final IconData icon;
  final String title;
  final String? hint;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 40, vertical: 48),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(icon, size: 56, color: AppTheme.divider),
            const SizedBox(height: 14),
            Text(
              title,
              textAlign: TextAlign.center,
              style: const TextStyle(
                fontSize: 14.5,
                fontWeight: FontWeight.w500,
                color: AppTheme.textPrimary,
              ),
            ),
            if (hint != null) ...[
              const SizedBox(height: 6),
              Text(
                hint!,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 12.5,
                  height: 1.5,
                  color: AppTheme.textSecondary,
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
