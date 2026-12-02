import 'package:material_ui/material_ui.dart';

import '../../../data/models/plaza_models.dart';
import '../../../theme/app_theme.dart';
import '../../../widgets/eim_avatar.dart';
import 'plaza_widgets.dart';

/// 广场帖子卡片。
///
/// 结构对齐 Web 端 `Plaza.vue` 的 `article.post-card`：
/// 作者行（头像 / 昵称 / @账户号 / 可见范围）→ 时间与 IP 属地 →
/// 正文（超长折叠）→ 图片九宫格 → 语音条 → 底部留言数与「查看详情」。
class PlazaPostCard extends StatefulWidget {
  const PlazaPostCard({
    super.key,
    required this.post,
    required this.onOpen,
    required this.onToggleExpand,
    required this.onEdit,
    required this.onDelete,
    required this.onImageTap,
  });

  final PlazaPost post;
  final VoidCallback onOpen;
  final VoidCallback onToggleExpand;
  final VoidCallback onEdit;
  final VoidCallback onDelete;
  final void Function(int index) onImageTap;

  @override
  State<PlazaPostCard> createState() => _PlazaPostCardState();
}

class _PlazaPostCardState extends State<PlazaPostCard> {
  /// 删除需要二次确认，但**不能弹对话框**（会多一层路由）。
  /// 做法是让删除按钮就地变成「确认删除」，4 秒后自动复原。
  bool _confirmingDelete = false;

  Future<void> _onDeleteTap() async {
    if (!_confirmingDelete) {
      setState(() => _confirmingDelete = true);
      await Future<void>.delayed(const Duration(seconds: 4));
      if (mounted && _confirmingDelete) {
        setState(() => _confirmingDelete = false);
      }
      return;
    }
    setState(() => _confirmingDelete = false);
    widget.onDelete();
  }

  @override
  Widget build(BuildContext context) {
    final post = widget.post;
    return PlazaCard(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.fromLTRB(14, 13, 14, 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _head(post),
          if (post.content?.isNotEmpty == true) ...[
            const SizedBox(height: 10),
            _content(post),
          ],
          if (post.hasImages) ...[
            const SizedBox(height: 10),
            PlazaImageGrid(paths: post.images, onTap: widget.onImageTap),
          ],
          if (post.hasVoice) ...[
            const SizedBox(height: 10),
            Align(
              alignment: Alignment.centerLeft,
              child: PlazaVoiceBar(
                voicePath: post.voice!,
                durationSeconds: post.voiceDuration,
              ),
            ),
          ],
          const SizedBox(height: 8),
          const Divider(height: 1, color: Color(0xFFF1F3F7)),
          _foot(post),
        ],
      ),
    );
  }

  // ── 作者行 ──────────────────────────────────────────────────────────

  Widget _head(PlazaPost post) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        EimAvatar(name: post.displayName, avatar: post.avatar, size: 40),
        const SizedBox(width: 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Flexible(
                    child: Text(
                      post.displayName,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 13.5,
                        fontWeight: FontWeight.w600,
                        color: AppTheme.textPrimary,
                      ),
                    ),
                  ),
                  if (post.mine) ...[
                    const SizedBox(width: 6),
                    PlazaTag(
                      post.visibilityLabel,
                      color: _visibilityColor(post.visibility),
                    ),
                  ],
                ],
              ),
              const SizedBox(height: 3),
              Row(
                children: [
                  Flexible(
                    child: Text(
                      '@${post.username}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11,
                        color: Color(0xFFA6B2C6),
                      ),
                    ),
                  ),
                  const SizedBox(width: 6),
                  const Text(
                    '·',
                    style: TextStyle(fontSize: 11, color: Color(0xFFC2CCDE)),
                  ),
                  const SizedBox(width: 6),
                  Text(
                    post.timeText,
                    style: const TextStyle(
                      fontSize: 11,
                      color: Color(0xFF9AA8BF),
                    ),
                  ),
                  const SizedBox(width: 6),
                  const Icon(
                    Icons.location_on_outlined,
                    size: 11,
                    color: Color(0xFFA6B2C6),
                  ),
                  const SizedBox(width: 2),
                  // IP 属地：后端按客户端上报的公网出口 IP 解析，取不到时显示「未知属地」。
                  Flexible(
                    child: Text(
                      post.ipRegionText,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11,
                        color: Color(0xFF9AA8BF),
                      ),
                    ),
                  ),
                  if (post.updatedAt != null) ...[
                    const SizedBox(width: 6),
                    const Text(
                      '已编辑',
                      style: TextStyle(fontSize: 10, color: Color(0xFFB4BFD2)),
                    ),
                  ],
                ],
              ),
            ],
          ),
        ),
        if (post.mine) _ops(),
      ],
    );
  }

  Widget _ops() {
    if (_confirmingDelete) {
      return TextButton(
        onPressed: _onDeleteTap,
        style: TextButton.styleFrom(
          minimumSize: const Size(0, 28),
          padding: const EdgeInsets.symmetric(horizontal: 8),
          foregroundColor: const Color(0xFFD93F3F),
          textStyle: const TextStyle(
            fontSize: 11.5,
            fontWeight: FontWeight.w600,
          ),
        ),
        child: const Text('确认删除'),
      );
    }
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        _iconButton(Icons.edit_outlined, '编辑', widget.onEdit),
        _iconButton(Icons.delete_outline, '删除', _onDeleteTap, danger: true),
      ],
    );
  }

  Widget _iconButton(
    IconData icon,
    String tooltip,
    VoidCallback onTap, {
    bool danger = false,
  }) {
    return Tooltip(
      message: tooltip,
      child: GestureDetector(
        onTap: onTap,
        behavior: HitTestBehavior.opaque,
        child: Padding(
          padding: const EdgeInsets.only(left: 10, top: 2, bottom: 2),
          child: Icon(
            icon,
            size: 17,
            color: danger ? const Color(0xFFD93F3F) : const Color(0xFF8C99B0),
          ),
        ),
      ),
    );
  }

  // ── 正文 ────────────────────────────────────────────────────────────

  Widget _content(PlazaPost post) {
    final text = post.content!;
    final long = post.isLong;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          text,
          maxLines: long && !post.expanded ? 4 : null,
          overflow: long && !post.expanded
              ? TextOverflow.ellipsis
              : TextOverflow.visible,
          style: const TextStyle(
            fontSize: 13.8,
            height: 1.62,
            color: Color(0xFF2B3240),
          ),
        ),
        if (long)
          GestureDetector(
            onTap: widget.onToggleExpand,
            behavior: HitTestBehavior.opaque,
            child: Padding(
              padding: const EdgeInsets.only(top: 5),
              child: Text(
                post.expanded ? '收起' : '展开全文',
                style: const TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w500,
                  color: AppTheme.primary,
                ),
              ),
            ),
          ),
      ],
    );
  }

  // ── 底部 ────────────────────────────────────────────────────────────

  Widget _foot(PlazaPost post) {
    return GestureDetector(
      onTap: widget.onOpen,
      behavior: HitTestBehavior.opaque,
      child: Padding(
        padding: const EdgeInsets.only(top: 9),
        child: Row(
          children: [
            const Icon(
              Icons.chat_bubble_outline,
              size: 13,
              color: Color(0xFF9AA8BF),
            ),
            const SizedBox(width: 4),
            Text(
              post.commentCount > 0 ? '${post.commentCount} 条留言' : '暂无留言',
              style: const TextStyle(fontSize: 11.5, color: Color(0xFF9AA8BF)),
            ),
            const Spacer(),
            const Text(
              '查看详情',
              style: TextStyle(
                fontSize: 11.5,
                fontWeight: FontWeight.w500,
                color: AppTheme.primary,
              ),
            ),
            const Icon(Icons.chevron_right, size: 15, color: AppTheme.primary),
          ],
        ),
      ),
    );
  }

  static Color _visibilityColor(int visibility) => switch (visibility) {
    kVisibilityPrivate => const Color(0xFFB26A00),
    kVisibilityFriends => const Color(0xFF2F6BFF),
    _ => const Color(0xFF3F8F5B),
  };
}
