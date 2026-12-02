import 'package:material_ui/material_ui.dart';

import '../../../theme/app_theme.dart';
import '../../../widgets/eim_avatar.dart';
import '../profile_meta.dart';

/// 资料页视觉常量：统一圆角 / 间距，保持与 Web 端一致的克制感。
class ProfileMetrics {
  ProfileMetrics._();

  static const double pagePadding = 14;
  static const double cardRadius = 16;
  static const Color line = Color(0xFFE9EDF3);
  static const Color muted = Color(0xFF9AA8BF);
}

/// 白色卡片容器。
class ProfileCard extends StatelessWidget {
  const ProfileCard({
    super.key,
    required this.child,
    this.padding = EdgeInsets.zero,
    this.margin = EdgeInsets.zero,
    this.clip = true,
  });

  final Widget child;
  final EdgeInsets padding;
  final EdgeInsets margin;
  final bool clip;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: margin,
      padding: padding,
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(ProfileMetrics.cardRadius),
        border: Border.all(color: ProfileMetrics.line),
      ),
      clipBehavior: clip ? Clip.antiAlias : Clip.none,
      child: child,
    );
  }
}

/// 小标签：性别 / 年龄 / 地区 / 头衔 / IP 属地 / 封禁。
class ProfileTag extends StatelessWidget {
  const ProfileTag({
    super.key,
    required this.text,
    this.icon,
    this.color = const Color(0xFF5B6270),
    this.background = const Color(0xFFF4F6FA),
    this.border = ProfileMetrics.line,
    this.onTap,
  });

  final String text;
  final IconData? icon;
  final Color color;
  final Color background;
  final Color border;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final content = Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3.5),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(999),
        border: Border.all(color: border),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (icon != null) ...[
            Icon(icon, size: 11, color: color),
            const SizedBox(width: 4),
          ],
          Text(
            text,
            style: TextStyle(
              fontSize: 11.5,
              height: 1.25,
              color: color,
              fontWeight: FontWeight.w500,
            ),
          ),
        ],
      ),
    );
    if (onTap == null) return content;
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: content,
    );
  }
}

/// 身份区：封面 + 头像（含等级角标）+ 昵称 + 账户号 + 标签。
class ProfileHero extends StatelessWidget {
  const ProfileHero({
    super.key,
    required this.name,
    required this.username,
    required this.avatar,
    this.gender = '',
    this.age = 0,
    this.level = 0,
    this.region = '',
    this.titleName = '',
    this.titleColor = '',
    this.ipRegion = '',
    this.banned = false,
    this.onAvatarTap,
    this.uploadingAvatar = false,
    this.onTitleTap,
  });

  final String name;
  final String username;
  final String avatar;
  final String gender;
  final int age;
  final int level;
  final String region;
  final String titleName;
  final String titleColor;
  final String ipRegion;
  final bool banned;
  final VoidCallback? onAvatarTap;
  final bool uploadingAvatar;
  final VoidCallback? onTitleTap;

  bool get _isMale => gender.toUpperCase() == 'MALE';
  bool get _isFemale => gender.toUpperCase() == 'FEMALE';

  @override
  Widget build(BuildContext context) {
    final title = titleName.isNotEmpty
        ? titleName
        : (level > 0 ? levelTitleOf(level).name : '');
    final titleAccent = parseProfileColor(
      titleColor,
      fallback: levelTitleOf(level).color,
    );

    return ProfileCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _cover(),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Transform.translate(
                  offset: const Offset(0, -26),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.end,
                    children: [
                      _avatar(),
                      const SizedBox(width: 14),
                      Expanded(
                        child: Padding(
                          padding: const EdgeInsets.only(bottom: 4),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Text(
                                name,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  fontSize: 19,
                                  fontWeight: FontWeight.w700,
                                  color: AppTheme.textPrimary,
                                  letterSpacing: 0.2,
                                ),
                              ),
                              const SizedBox(height: 3),
                              Row(
                                children: [
                                  const Icon(
                                    Icons.alternate_email,
                                    size: 11,
                                    color: Color(0xFF9AA8BF),
                                  ),
                                  const SizedBox(width: 3),
                                  Flexible(
                                    child: Text(
                                      username.isEmpty ? '--' : username,
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      style: const TextStyle(
                                        fontSize: 11.5,
                                        color: Color(0xFF9AA8BF),
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                            ],
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
                // 头像上移后这里要补回被吃掉的 26px 视觉间距
                Transform.translate(
                  offset: const Offset(0, -12),
                  child: Wrap(
                    spacing: 6,
                    runSpacing: 6,
                    children: [
                      if (_isMale)
                        const ProfileTag(
                          text: '男',
                          icon: Icons.male,
                          color: Color(0xFF1D4ED8),
                          background: Color(0xFFEAF1FF),
                          border: Color(0xFFD3E2FF),
                        )
                      else if (_isFemale)
                        const ProfileTag(
                          text: '女',
                          icon: Icons.female,
                          color: Color(0xFFBE185D),
                          background: Color(0xFFFDF0F6),
                          border: Color(0xFFF8D8E6),
                        )
                      else
                        const ProfileTag(
                          text: '保密',
                          icon: Icons.lock_outline,
                          color: Color(0xFF6B7A99),
                        ),
                      if (age > 0)
                        ProfileTag(text: '$age岁', icon: Icons.cake_outlined),
                      if (region.isNotEmpty)
                        ProfileTag(text: region, icon: Icons.place_outlined),
                      if (title.isNotEmpty)
                        ProfileTag(
                          text: title,
                          icon: Icons.workspace_premium_outlined,
                          color: titleAccent,
                          background: titleAccent.withValues(alpha: 0.08),
                          border: titleAccent.withValues(alpha: 0.22),
                          onTap: onTitleTap,
                        ),
                      if (ipRegion.isNotEmpty)
                        ProfileTag(text: 'IP属地 $ipRegion', icon: Icons.public),
                      if (banned)
                        const ProfileTag(
                          text: '已封禁',
                          icon: Icons.block,
                          color: Color(0xFFB91C1C),
                          background: Color(0xFFFEF2F2),
                          border: Color(0xFFFCA5A5),
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _cover() {
    return SizedBox(
      height: 96,
      width: double.infinity,
      child: Stack(
        clipBehavior: Clip.hardEdge,
        children: [
          const DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: [
                  Color(0xFFDCE9FF),
                  Color(0xFFF2F7FF),
                  Color(0xFFE8F1FF),
                ],
              ),
            ),
            child: SizedBox.expand(),
          ),
          Positioned(
            top: -110,
            left: -40,
            child: _glow(220, const Color(0x332F6BFF)),
          ),
          Positioned(
            bottom: -120,
            right: -30,
            child: _glow(200, const Color(0x222F6BFF)),
          ),
        ],
      ),
    );
  }

  Widget _glow(double size, Color color) {
    return IgnorePointer(
      child: Container(
        width: size,
        height: size,
        decoration: BoxDecoration(
          shape: BoxShape.circle,
          gradient: RadialGradient(colors: [color, color.withValues(alpha: 0)]),
        ),
      ),
    );
  }

  Widget _avatar() {
    return GestureDetector(
      onTap: onAvatarTap,
      behavior: HitTestBehavior.opaque,
      child: Stack(
        clipBehavior: Clip.none,
        children: [
          Container(
            padding: const EdgeInsets.all(3),
            decoration: const BoxDecoration(
              color: Colors.white,
              shape: BoxShape.circle,
              boxShadow: [
                BoxShadow(
                  color: Color(0x1F2F6BFF),
                  blurRadius: 16,
                  offset: Offset(0, 6),
                ),
              ],
            ),
            child: EimAvatar(name: name, avatar: avatar, size: 78),
          ),
          if (uploadingAvatar)
            Positioned.fill(
              child: Container(
                decoration: const BoxDecoration(
                  color: Color(0x55000000),
                  shape: BoxShape.circle,
                ),
                child: const Center(
                  child: SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(
                      strokeWidth: 2,
                      color: Colors.white,
                    ),
                  ),
                ),
              ),
            ),
          if (onAvatarTap != null)
            Positioned(
              right: 0,
              bottom: 0,
              child: Container(
                width: 24,
                height: 24,
                decoration: BoxDecoration(
                  color: Colors.white,
                  shape: BoxShape.circle,
                  border: Border.all(color: ProfileMetrics.line),
                ),
                child: const Icon(
                  Icons.photo_camera_outlined,
                  size: 13,
                  color: AppTheme.primary,
                ),
              ),
            ),
          if (level > 0)
            Positioned(
              left: 0,
              bottom: 0,
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
                decoration: BoxDecoration(
                  gradient: const LinearGradient(
                    colors: [Color(0xFF5B8CFF), AppTheme.primary],
                  ),
                  borderRadius: BorderRadius.circular(999),
                  border: Border.all(color: Colors.white, width: 1.5),
                ),
                child: Text(
                  'LV$level',
                  style: const TextStyle(
                    fontSize: 9.5,
                    height: 1.2,
                    fontWeight: FontWeight.w700,
                    color: Colors.white,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// 等级进度条：每级 10%。
class ProfileLevelBar extends StatelessWidget {
  const ProfileLevelBar({super.key, required this.level, this.titleName = ''});

  final int level;
  final String titleName;

  @override
  Widget build(BuildContext context) {
    final progress = (level.clamp(0, 10)) / 10;
    return Row(
      children: [
        Expanded(
          child: ClipRRect(
            borderRadius: BorderRadius.circular(999),
            child: SizedBox(
              height: 6,
              child: Stack(
                children: [
                  const ColoredBox(
                    color: Color(0xFFEAF0FB),
                    child: SizedBox.expand(),
                  ),
                  FractionallySizedBox(
                    widthFactor: progress,
                    child: const DecoratedBox(
                      decoration: BoxDecoration(
                        gradient: LinearGradient(
                          colors: [Color(0xFF93C5FD), AppTheme.primary],
                        ),
                      ),
                      child: SizedBox.expand(),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
        const SizedBox(width: 10),
        Text(
          'LV$level${titleName.isEmpty ? '' : ' · $titleName'}',
          style: const TextStyle(
            fontSize: 11.5,
            fontWeight: FontWeight.w600,
            color: AppTheme.primary,
          ),
        ),
      ],
    );
  }
}

/// 概览统计：作品 / 等级 / 加入时间。
class ProfileStats extends StatelessWidget {
  const ProfileStats({
    super.key,
    required this.worksCount,
    required this.level,
    required this.joinText,
  });

  final int worksCount;
  final int level;
  final String joinText;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Expanded(child: _stat('$worksCount', '作品')),
        _sep(),
        Expanded(child: _stat('LV$level', '等级')),
        _sep(),
        Expanded(child: _stat(joinText.isEmpty ? '--' : joinText, '加入时间')),
      ],
    );
  }

  Widget _sep() =>
      Container(width: 0.5, height: 26, color: ProfileMetrics.line);

  Widget _stat(String value, String label) {
    return Column(
      children: [
        Text(
          value,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(
            fontSize: 16,
            fontWeight: FontWeight.w700,
            color: Color(0xFF1E3A8A),
          ),
        ),
        const SizedBox(height: 2),
        Text(
          label,
          style: const TextStyle(fontSize: 11.5, color: Color(0xFF9AA8BF)),
        ),
      ],
    );
  }
}

/// 资料条目：图标 + 文本。
class ProfileInfoTile extends StatelessWidget {
  const ProfileInfoTile({
    super.key,
    required this.icon,
    required this.text,
    this.label,
  });

  final IconData icon;
  final String text;
  final String? label;

  @override
  Widget build(BuildContext context) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.only(top: 1),
          child: Icon(icon, size: 14, color: const Color(0xFF9AA8BF)),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (label != null && label!.isNotEmpty) ...[
                Text(
                  label!,
                  style: const TextStyle(
                    fontSize: 11,
                    color: Color(0xFFA6B2C6),
                  ),
                ),
                const SizedBox(height: 2),
              ],
              Text(
                text,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  fontSize: 12.5,
                  height: 1.45,
                  color: Color(0xFF4A5A78),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

/// 空态提示（作品为空等）。
class ProfileEmptyHint extends StatelessWidget {
  const ProfileEmptyHint({super.key, required this.text, this.icon});

  final String text;
  final IconData? icon;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(vertical: 24),
      decoration: BoxDecoration(
        color: const Color(0xFFFAFBFD),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFE5EBF5)),
      ),
      child: Column(
        children: [
          if (icon != null) ...[
            Icon(icon, size: 24, color: const Color(0xFFCFDAEA)),
            const SizedBox(height: 8),
          ],
          Text(
            text,
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 12, color: Color(0xFFA6B2C6)),
          ),
        ],
      ),
    );
  }
}

/// 作品墙：三列方形网格，自己的作品可删除。
class ProfileWorksGrid extends StatelessWidget {
  const ProfileWorksGrid({
    super.key,
    required this.works,
    this.onDelete,
    this.onOpen,
  });

  /// 作品文件路径（相对 `/uploads/`）。
  final List<String> works;
  final ValueChanged<int>? onDelete;
  final ValueChanged<int>? onOpen;

  @override
  Widget build(BuildContext context) {
    return GridView.builder(
      shrinkWrap: true,
      physics: const NeverScrollableScrollPhysics(),
      padding: EdgeInsets.zero,
      gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
        crossAxisCount: 3,
        crossAxisSpacing: 8,
        mainAxisSpacing: 8,
      ),
      itemCount: works.length,
      itemBuilder: (context, index) {
        final path = works[index];
        return GestureDetector(
          onTap: onOpen == null ? null : () => onOpen!(index),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(10),
            child: Stack(
              fit: StackFit.expand,
              children: [
                ColoredBox(
                  color: const Color(0xFFF2F4F8),
                  child: Image.network(
                    resolveUploadUrl(path),
                    fit: BoxFit.cover,
                    cacheWidth: 360,
                    errorBuilder: (_, _, _) => const Center(
                      child: Icon(
                        Icons.broken_image_outlined,
                        size: 20,
                        color: Color(0xFFC2CCDE),
                      ),
                    ),
                    loadingBuilder: (context, child, progress) =>
                        progress == null ? child : const SizedBox.shrink(),
                  ),
                ),
                if (onDelete != null)
                  Positioned(
                    top: 4,
                    right: 4,
                    child: GestureDetector(
                      onTap: () => onDelete!(index),
                      child: Container(
                        width: 22,
                        height: 22,
                        decoration: BoxDecoration(
                          color: const Color(0x8C0F172A),
                          borderRadius: BorderRadius.circular(7),
                        ),
                        child: const Icon(
                          Icons.close,
                          size: 13,
                          color: Colors.white,
                        ),
                      ),
                    ),
                  ),
              ],
            ),
          ),
        );
      },
    );
  }
}

/// 分段小标题。
class ProfileSectionTitle extends StatelessWidget {
  const ProfileSectionTitle({
    super.key,
    required this.title,
    this.icon,
    this.trailing,
  });

  final String title;
  final IconData? icon;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        if (icon != null) ...[
          Icon(icon, size: 15, color: const Color(0xFF7E9BD6)),
          const SizedBox(width: 6),
        ],
        Text(
          title,
          style: const TextStyle(
            fontSize: 13.5,
            fontWeight: FontWeight.w600,
            color: Color(0xFF1F2430),
          ),
        ),
        const Spacer(),
        ?trailing,
      ],
    );
  }
}
