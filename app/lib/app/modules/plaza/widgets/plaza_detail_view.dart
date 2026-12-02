import 'package:material_ui/material_ui.dart';

import '../../../data/models/plaza_models.dart';
import '../../../theme/app_theme.dart';
import '../../../widgets/eim_avatar.dart';
import 'plaza_widgets.dart';

/// 帖子详情（含全部留言）。
///
/// 与 Web 端一致：**留言只能在这里发**，列表页只显示条数。
/// 这是同一页面内的一级视图，不是新路由 —— 返回时只切换内容，不做转场缩放。
class PlazaDetailView extends StatelessWidget {
  const PlazaDetailView({
    super.key,
    required this.post,
    required this.comments,
    required this.loadingComments,
    required this.hasMoreComments,
    required this.loadingMore,
    required this.draftController,
    required this.sending,
    required this.myName,
    required this.myAvatar,
    required this.onBack,
    required this.onSend,
    required this.onLoadMore,
    required this.onEdit,
    required this.onDelete,
    required this.onImageTap,
  });

  final PlazaPost post;
  final List<PlazaComment> comments;
  final bool loadingComments;
  final bool hasMoreComments;
  final bool loadingMore;
  final TextEditingController draftController;
  final bool sending;
  final String myName;
  final String myAvatar;
  final VoidCallback onBack;
  final VoidCallback onSend;
  final VoidCallback onLoadMore;
  final VoidCallback onEdit;
  final VoidCallback onDelete;
  final void Function(int index) onImageTap;

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        _header(),
        Expanded(
          child: ListView(
            padding: const EdgeInsets.fromLTRB(14, 12, 14, 16),
            children: [
              _postBody(),
              const SizedBox(height: 14),
              _commentHead(),
              const SizedBox(height: 4),
              if (loadingComments && comments.isEmpty)
                const Padding(
                  padding: EdgeInsets.symmetric(vertical: 22),
                  child: Center(
                    child: SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    ),
                  ),
                )
              else if (comments.isEmpty)
                const Padding(
                  padding: EdgeInsets.symmetric(vertical: 24),
                  child: Center(
                    child: Text(
                      '还没有留言，来说两句吧',
                      style: TextStyle(
                        fontSize: 12.5,
                        color: Color(0xFFA6B2C6),
                      ),
                    ),
                  ),
                )
              else
                for (final comment in comments) _commentTile(comment),
              if (hasMoreComments)
                Padding(
                  padding: const EdgeInsets.only(top: 10),
                  child: Center(
                    child: TextButton(
                      onPressed: loadingMore ? null : onLoadMore,
                      child: Text(loadingMore ? '加载中…' : '查看更多留言'),
                    ),
                  ),
                ),
            ],
          ),
        ),
        _composer(context),
      ],
    );
  }

  Widget _header() {
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(6, 4, 10, 4),
      child: Row(
        children: [
          IconButton(
            onPressed: onBack,
            icon: const Icon(Icons.arrow_back_ios_new, size: 17),
            color: AppTheme.textPrimary,
            tooltip: '返回',
          ),
          const Text(
            '帖子详情',
            style: TextStyle(
              fontSize: 15,
              fontWeight: FontWeight.w600,
              color: AppTheme.textPrimary,
            ),
          ),
          const Spacer(),
          if (post.mine) ...[
            IconButton(
              onPressed: onEdit,
              icon: const Icon(Icons.edit_outlined, size: 18),
              color: const Color(0xFF8C99B0),
              tooltip: '编辑',
            ),
            IconButton(
              onPressed: onDelete,
              icon: const Icon(Icons.delete_outline, size: 18),
              color: const Color(0xFFD93F3F),
              tooltip: '删除',
            ),
          ],
        ],
      ),
    );
  }

  Widget _postBody() {
    return PlazaCard(
      padding: const EdgeInsets.fromLTRB(14, 14, 14, 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              EimAvatar(name: post.displayName, avatar: post.avatar, size: 42),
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
                              fontSize: 14,
                              fontWeight: FontWeight.w600,
                              color: AppTheme.textPrimary,
                            ),
                          ),
                        ),
                        if (post.mine) ...[
                          const SizedBox(width: 6),
                          PlazaTag(post.visibilityLabel),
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
                            style: TextStyle(
                              fontSize: 10,
                              color: Color(0xFFB4BFD2),
                            ),
                          ),
                        ],
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ),
          if (post.content?.isNotEmpty == true) ...[
            const SizedBox(height: 12),
            Text(
              post.content!,
              style: const TextStyle(
                fontSize: 14,
                height: 1.68,
                color: Color(0xFF2B3240),
              ),
            ),
          ],
          if (post.hasImages) ...[
            const SizedBox(height: 12),
            PlazaImageGrid(paths: post.images, onTap: onImageTap),
          ],
          if (post.hasVoice) ...[
            const SizedBox(height: 12),
            Align(
              alignment: Alignment.centerLeft,
              child: PlazaVoiceBar(
                voicePath: post.voice!,
                durationSeconds: post.voiceDuration,
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _commentHead() {
    return Row(
      children: [
        const Text(
          '全部留言',
          style: TextStyle(
            fontSize: 13,
            fontWeight: FontWeight.w600,
            color: AppTheme.textPrimary,
          ),
        ),
        const SizedBox(width: 6),
        PlazaTag(
          '${comments.length < post.commentCount ? post.commentCount : comments.length}',
          color: const Color(0xFF6B7A99),
          background: const Color(0xFFF2F4F7),
        ),
      ],
    );
  }

  Widget _commentTile(PlazaComment comment) {
    return Padding(
      padding: const EdgeInsets.only(top: 12),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          EimAvatar(
            name: comment.displayName,
            avatar: comment.avatar,
            size: 32,
          ),
          const SizedBox(width: 9),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Flexible(
                      child: Text(
                        comment.displayName,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 12.5,
                          fontWeight: FontWeight.w600,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                    ),
                    const SizedBox(width: 6),
                    const Icon(
                      Icons.location_on_outlined,
                      size: 10,
                      color: Color(0xFFB4BFD2),
                    ),
                    const SizedBox(width: 1),
                    // 留言同样带 IP 属地（后端落库时就写入了，不依赖前端拼接）。
                    Flexible(
                      child: Text(
                        comment.ipRegionText,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 10,
                          color: Color(0xFFB4BFD2),
                        ),
                      ),
                    ),
                    const Spacer(),
                    Text(
                      comment.timeText,
                      style: const TextStyle(
                        fontSize: 10,
                        color: Color(0xFFB4BFD2),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 3),
                Text(
                  comment.content,
                  style: const TextStyle(
                    fontSize: 13,
                    height: 1.55,
                    color: Color(0xFF3A4356),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _composer(BuildContext context) {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFEDF0F5))),
      ),
      child: SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(12, 8, 12, 8),
          child: Row(
            children: [
              EimAvatar(name: myName, avatar: myAvatar, size: 30),
              const SizedBox(width: 8),
              Expanded(
                child: TextField(
                  controller: draftController,
                  maxLength: 1000,
                  textInputAction: TextInputAction.send,
                  onSubmitted: (_) => sending ? null : onSend(),
                  style: const TextStyle(fontSize: 13),
                  decoration: InputDecoration(
                    hintText: '友善留言…',
                    counterText: '',
                    isDense: true,
                    contentPadding: const EdgeInsets.symmetric(
                      horizontal: 12,
                      vertical: 10,
                    ),
                    filled: true,
                    fillColor: const Color(0xFFF4F6FA),
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(18),
                      borderSide: BorderSide.none,
                    ),
                    enabledBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(18),
                      borderSide: BorderSide.none,
                    ),
                    focusedBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(18),
                      borderSide: BorderSide.none,
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 8),
              SizedBox(
                height: 36,
                child: ElevatedButton(
                  onPressed: sending ? null : onSend,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: AppTheme.primary,
                    foregroundColor: Colors.white,
                    elevation: 0,
                    // 全局按钮主题的 minimumSize 是 Size(infinity, 46)，
                    // 这颗按钮是 Row 的非 flex 子节点（宽度无约束），
                    // 继承 infinity 会直接把整行布局搞崩，必须显式收紧。
                    minimumSize: const Size(0, 36),
                    fixedSize: const Size(64, 36),
                    tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    visualDensity: VisualDensity.compact,
                    padding: const EdgeInsets.symmetric(horizontal: 14),
                    textStyle: const TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                    ),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(10),
                    ),
                  ),
                  child: sending
                      ? const SizedBox(
                          width: 14,
                          height: 14,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Text('发送'),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
