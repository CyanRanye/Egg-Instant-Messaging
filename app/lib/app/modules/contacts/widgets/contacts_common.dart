import 'package:material_ui/material_ui.dart';

import '../../../theme/app_theme.dart';
import '../../../widgets/eim_avatar.dart';

/// 通讯录通用视觉常量：列表高度统一，方便做字母索引导航。
class ContactsMetrics {
  ContactsMetrics._();

  static const double entryRowHeight = 56;
  static const double sectionHeaderHeight = 30;
  static const double contactRowHeight = 64;
  static const double groupRowHeight = 72;
  static const double searchBarHeight = 56;
}

/// 功能入口行：新朋友、黑名单、我管理的群聊等。
class ContactsEntryTile extends StatelessWidget {
  const ContactsEntryTile({
    super.key,
    required this.icon,
    required this.title,
    this.subtitle,
    this.badge = 0,
    this.iconColor = AppTheme.primary,
    this.onTap,
    this.showChevron = true,
  });

  final IconData icon;
  final String title;
  final String? subtitle;
  final int badge;
  final Color iconColor;
  final VoidCallback? onTap;
  final bool showChevron;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onTap,
        child: SizedBox(
          height: ContactsMetrics.entryRowHeight,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Row(
              children: [
                // 与好友行的头像统一：圆形实色底 + 白色图标，尺寸也对齐到 42，
                // 这样"新的朋友 / 黑名单 / 群主"这些入口在列表里不会显得又小又灰。
                Container(
                  width: 42,
                  height: 42,
                  decoration: BoxDecoration(
                    color: iconColor,
                    shape: BoxShape.circle,
                  ),
                  child: Icon(icon, size: 21, color: Colors.white),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        title,
                        style: const TextStyle(
                          fontSize: 15,
                          color: AppTheme.textPrimary,
                          fontWeight: FontWeight.w500,
                        ),
                      ),
                      if (subtitle != null)
                        Padding(
                          padding: const EdgeInsets.only(top: 2),
                          child: Text(
                            subtitle!,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 11.5,
                              color: AppTheme.textSecondary,
                            ),
                          ),
                        ),
                    ],
                  ),
                ),
                if (badge > 0) ...[
                  EimBadge(count: badge),
                  const SizedBox(width: 6),
                ],
                if (showChevron)
                  const Icon(
                    Icons.chevron_right,
                    size: 20,
                    color: Color(0xFFC2CCDE),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// 分组标题（A / B / C ... 或「我的群聊」）。
class ContactsSectionHeader extends StatelessWidget {
  const ContactsSectionHeader({
    super.key,
    required this.title,
    this.trailing,
    this.count,
  });

  final String title;
  final Widget? trailing;
  final int? count;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: ContactsMetrics.sectionHeaderHeight,
      color: AppTheme.background,
      padding: const EdgeInsets.symmetric(horizontal: 16),
      alignment: Alignment.centerLeft,
      child: Row(
        children: [
          Text(
            title,
            style: const TextStyle(
              fontSize: 11.5,
              fontWeight: FontWeight.w600,
              color: AppTheme.textSecondary,
              letterSpacing: 0.4,
            ),
          ),
          if (count != null) ...[
            const SizedBox(width: 6),
            Text(
              '$count',
              style: const TextStyle(fontSize: 11, color: Color(0xFF9AA8BF)),
            ),
          ],
          const Spacer(),
          ?trailing,
        ],
      ),
    );
  }
}

/// 通讯录里的搜索框（无边框浅底，QQ 风格）。
class ContactsSearchField extends StatelessWidget {
  const ContactsSearchField({
    super.key,
    required this.controller,
    this.hintText = '搜索',
    this.onChanged,
    this.onSubmitted,
    this.onClear,
    this.autofocus = false,
  });

  final TextEditingController controller;
  final String hintText;
  final ValueChanged<String>? onChanged;
  final ValueChanged<String>? onSubmitted;
  final VoidCallback? onClear;
  final bool autofocus;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 40,
      padding: const EdgeInsets.symmetric(horizontal: 12),
      decoration: BoxDecoration(
        color: const Color(0xFFF4F6FA),
        borderRadius: BorderRadius.circular(11),
        border: Border.all(color: AppTheme.divider),
      ),
      child: Row(
        children: [
          const Icon(Icons.search, size: 17, color: Color(0xFF9AA8BF)),
          const SizedBox(width: 6),
          Expanded(
            child: TextField(
              controller: controller,
              autofocus: autofocus,
              textInputAction: TextInputAction.search,
              style: const TextStyle(
                fontSize: 13.5,
                color: AppTheme.textPrimary,
              ),
              decoration: InputDecoration(
                isDense: true,
                filled: false,
                border: InputBorder.none,
                enabledBorder: InputBorder.none,
                focusedBorder: InputBorder.none,
                contentPadding: EdgeInsets.zero,
                hintText: hintText,
                hintStyle: const TextStyle(
                  fontSize: 13.5,
                  color: Color(0xFF9AA8BF),
                ),
              ),
              onChanged: onChanged,
              onSubmitted: onSubmitted,
            ),
          ),
          ValueListenableBuilder<TextEditingValue>(
            valueListenable: controller,
            builder: (context, value, _) {
              if (value.text.isEmpty) return const SizedBox.shrink();
              return GestureDetector(
                onTap: () {
                  controller.clear();
                  onClear?.call();
                  onChanged?.call('');
                },
                child: const Padding(
                  padding: EdgeInsets.only(left: 6),
                  child: Icon(Icons.cancel, size: 15, color: Color(0xFFC2CCDE)),
                ),
              );
            },
          ),
        ],
      ),
    );
  }
}

/// 小标签（群主、已申请等）。
class ContactsTag extends StatelessWidget {
  const ContactsTag(this.text, {super.key, this.color = AppTheme.primary});

  final String text;
  final Color color;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 5, vertical: 1.5),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.10),
        borderRadius: BorderRadius.circular(4),
      ),
      child: Text(
        text,
        style: TextStyle(
          fontSize: 10,
          height: 1.2,
          color: color,
          fontWeight: FontWeight.w600,
        ),
      ),
    );
  }
}

/// 统一的主按钮（白底描边 / 蓝底）。
class ContactsButton extends StatelessWidget {
  const ContactsButton({
    super.key,
    required this.label,
    this.onPressed,
    this.primary = false,
    this.danger = false,
    this.icon,
    this.expanded = false,
    this.height = 32,
    this.width,
  });

  final String label;
  final VoidCallback? onPressed;
  final bool primary;
  final bool danger;
  final IconData? icon;
  final bool expanded;
  final double height;
  final double? width;

  @override
  Widget build(BuildContext context) {
    final accent = danger ? const Color(0xFFE5484D) : AppTheme.primary;
    final bg = primary ? accent : Colors.white;
    final fg = primary ? Colors.white : accent;
    final child = Row(
      mainAxisSize: expanded ? MainAxisSize.max : MainAxisSize.min,
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        if (icon != null) ...[
          Icon(icon, size: 14, color: fg),
          const SizedBox(width: 4),
        ],
        Text(
          label,
          style: TextStyle(
            fontSize: 12.5,
            color: fg,
            fontWeight: FontWeight.w500,
          ),
        ),
      ],
    );

    return SizedBox(
      width: width,
      height: height,
      child: Material(
        color: bg,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(8),
          side: BorderSide(
            color: primary ? accent : accent.withValues(alpha: 0.35),
          ),
        ),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onPressed,
          child: Padding(
            padding: EdgeInsets.symmetric(horizontal: expanded ? 12 : 12),
            child: child,
          ),
        ),
      ),
    );
  }
}

/// 群聊列表项：群头像 + 群名 + 人数/群主 + 可选操作区。
class ContactsGroupTile extends StatelessWidget {
  const ContactsGroupTile({
    super.key,
    required this.name,
    this.avatar,
    this.memberCount,
    this.ownerName,
    this.description,
    this.isOwner = false,
    this.subtitle,
    this.trailing,
    this.onTap,
    this.showDivider = true,
  });

  final String name;
  final String? avatar;
  final int? memberCount;
  final String? ownerName;
  final String? description;
  final bool isOwner;
  final String? subtitle;
  final Widget? trailing;
  final VoidCallback? onTap;
  final bool showDivider;

  @override
  Widget build(BuildContext context) {
    final parts = <String>[];
    if (memberCount != null) parts.add('$memberCount 人');
    if (ownerName != null && ownerName!.isNotEmpty) parts.add('群主 $ownerName');
    final meta = subtitle ?? parts.join(' · ');

    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onTap,
        child: Container(
          padding: const EdgeInsets.fromLTRB(16, 11, 16, 11),
          decoration: BoxDecoration(
            border: showDivider
                ? const Border(
                    bottom: BorderSide(color: AppTheme.divider, width: 0.5),
                  )
                : null,
          ),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.center,
            children: [
              EimAvatar(name: name, avatar: avatar, size: 44, isGroup: true),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Flexible(
                          child: Text(
                            name,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 14.5,
                              fontWeight: FontWeight.w500,
                              color: AppTheme.textPrimary,
                            ),
                          ),
                        ),
                        if (isOwner) ...[
                          const SizedBox(width: 6),
                          const ContactsTag('群主', color: Color(0xFFF6A609)),
                        ],
                      ],
                    ),
                    if (meta.isNotEmpty) ...[
                      const SizedBox(height: 3),
                      Text(
                        meta,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 11.5,
                          color: Color(0xFF9AA8BF),
                        ),
                      ),
                    ],
                    if (description != null && description!.isNotEmpty) ...[
                      const SizedBox(height: 2),
                      Text(
                        description!,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 11.5,
                          color: Color(0xFFB4BFD2),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              if (trailing != null) ...[const SizedBox(width: 8), trailing!],
            ],
          ),
        ),
      ),
    );
  }
}

/// 通用确认弹窗。
Future<bool> showContactsConfirm(
  BuildContext context, {
  required String title,
  required String content,
  String confirmText = '确定',
  String cancelText = '取消',
  bool danger = false,
}) async {
  final result = await showDialog<bool>(
    context: context,
    builder: (ctx) => AlertDialog(
      backgroundColor: Colors.white,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: const BorderSide(color: AppTheme.divider),
      ),
      title: Text(
        title,
        style: const TextStyle(
          fontSize: 16,
          fontWeight: FontWeight.w600,
          color: AppTheme.textPrimary,
        ),
      ),
      content: Text(
        content,
        style: const TextStyle(
          fontSize: 13.5,
          height: 1.6,
          color: AppTheme.textSecondary,
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(ctx).pop(false),
          child: Text(
            cancelText,
            style: const TextStyle(color: AppTheme.textSecondary),
          ),
        ),
        TextButton(
          onPressed: () => Navigator.of(ctx).pop(true),
          child: Text(
            confirmText,
            style: TextStyle(
              color: danger ? const Color(0xFFE5484D) : AppTheme.primary,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ],
    ),
  );
  return result ?? false;
}

/// 轻提示。
void showContactsToast(BuildContext context, String message) {
  final messenger = ScaffoldMessenger.maybeOf(context);
  if (messenger == null) return;
  messenger
    ..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(
        content: Text(message, style: const TextStyle(fontSize: 13)),
        behavior: SnackBarBehavior.floating,
        margin: const EdgeInsets.fromLTRB(16, 0, 16, 16),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
        duration: const Duration(seconds: 2),
      ),
    );
}

/// 底部操作菜单，返回被选中的索引（取消返回 null）。
Future<int?> showContactsActionSheet(
  BuildContext context,
  List<String> actions, {
  List<bool>? dangerFlags,
}) {
  return showModalBottomSheet<int>(
    context: context,
    backgroundColor: Colors.transparent,
    builder: (ctx) => SafeArea(
      top: false,
      child: Container(
        margin: const EdgeInsets.all(10),
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(14),
        ),
        clipBehavior: Clip.antiAlias,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (var i = 0; i < actions.length; i++)
              Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  InkWell(
                    onTap: () => Navigator.of(ctx).pop(i),
                    child: SizedBox(
                      height: 50,
                      child: Center(
                        child: Text(
                          actions[i],
                          style: TextStyle(
                            fontSize: 14.5,
                            color:
                                (dangerFlags != null &&
                                    i < dangerFlags.length &&
                                    dangerFlags[i])
                                ? const Color(0xFFE5484D)
                                : AppTheme.textPrimary,
                          ),
                        ),
                      ),
                    ),
                  ),
                  if (i != actions.length - 1)
                    const Divider(height: 1, color: AppTheme.divider),
                ],
              ),
            Container(height: 6, color: const Color(0xFFF5F7FB)),
            InkWell(
              onTap: () => Navigator.of(ctx).pop(),
              child: const SizedBox(
                height: 48,
                child: Center(
                  child: Text(
                    '取消',
                    style: TextStyle(
                      fontSize: 14.5,
                      color: AppTheme.textSecondary,
                    ),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    ),
  );
}

/// 后端时间字符串格式化：兼容 ISO 与空格分隔，失败时返回空串。
String formatContactsTime(String raw) {
  if (raw.trim().isEmpty) return '';
  final normalized = raw.contains('T') ? raw : raw.replaceFirst(' ', 'T');
  final parsed = DateTime.tryParse(normalized);
  if (parsed == null) return raw;
  final now = DateTime.now();
  final diff = now.difference(parsed);
  if (diff.inMinutes < 1) return '刚刚';
  if (diff.inMinutes < 60) return '${diff.inMinutes} 分钟前';
  if (diff.inHours < 24) return '${diff.inHours} 小时前';
  if (diff.inDays < 7) return '${diff.inDays} 天前';
  return '${parsed.year}-${_two(parsed.month)}-${_two(parsed.day)}';
}

String formatContactsDate(String raw) {
  if (raw.trim().isEmpty) return '';
  final normalized = raw.contains('T') ? raw : raw.replaceFirst(' ', 'T');
  final parsed = DateTime.tryParse(normalized);
  if (parsed == null) return raw;
  return '${parsed.year}-${_two(parsed.month)}-${_two(parsed.day)}';
}

String _two(int value) => value.toString().padLeft(2, '0');

/// 通讯录列表里统一的错误提示条。
class ContactsErrorBox extends StatelessWidget {
  const ContactsErrorBox({
    super.key,
    required this.message,
    required this.onRetry,
  });

  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: const EdgeInsets.fromLTRB(16, 12, 16, 0),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      decoration: BoxDecoration(
        color: const Color(0xFFFFF4F4),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: const Color(0xFFFBD9DA)),
      ),
      child: Row(
        children: [
          const Icon(Icons.error_outline, size: 16, color: Color(0xFFE5484D)),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              message,
              style: const TextStyle(fontSize: 12.5, color: Color(0xFFB4232A)),
            ),
          ),
          TextButton(
            onPressed: onRetry,
            style: TextButton.styleFrom(
              minimumSize: const Size(0, 28),
              padding: const EdgeInsets.symmetric(horizontal: 8),
              tapTargetSize: MaterialTapTargetSize.shrinkWrap,
            ),
            child: const Text(
              '重试',
              style: TextStyle(fontSize: 12.5, color: AppTheme.primary),
            ),
          ),
        ],
      ),
    );
  }
}
