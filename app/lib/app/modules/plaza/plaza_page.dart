import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/models/plaza_models.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/contacts_service.dart';
import '../../data/services/plaza_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'widgets/plaza_announcement_view.dart';
import 'widgets/plaza_compose_view.dart';
import 'widgets/plaza_detail_view.dart';
import 'widgets/plaza_post_card.dart';
import 'widgets/plaza_widgets.dart';

/// 广场一级页签。
enum _PlazaMode { square, announcement, friends, mine }

/// 页面内视图：列表 / 帖子详情 / 发帖编辑。
///
/// 三者都挂在同一个 `Scaffold` 下彼此切换，**不 push 任何新页面、
/// 不 showDialog / showModalBottomSheet** —— 移动端一旦新开路由层，
/// 返回手势会连底层页面一起缩放，手感很差。
enum _PlazaView { feed, detail, compose }

/// 广场：全站公开帖、平台公告、好友动态、我的帖子（含私密）。
///
/// 功能对齐 Web 端 `views/user/chat/Plaza.vue`：
/// 四个页签、关键词搜索、好友筛选、发帖（正文/图片/语音/可见范围）、
/// 编辑、删除、留言、大图预览，以及**帖子与留言的 IP 属地**。
class PlazaPage extends StatefulWidget {
  const PlazaPage({super.key, this.showBack = false});

  /// 作为二级页面打开时（如「更多」页入口）显示返回按钮；
  /// 之前作为底部页签时无返回。
  final bool showBack;

  @override
  State<PlazaPage> createState() => _PlazaPageState();
}

class _PlazaPageState extends State<PlazaPage> {
  static const int _pageSize = 10;
  static const int _commentPageSize = 10;

  final PlazaService _service = PlazaService();
  final ContactsService _contactsService = ContactsService();
  final ScrollController _scroll = ScrollController();
  final TextEditingController _search = TextEditingController();
  final TextEditingController _commentDraft = TextEditingController();

  _PlazaMode _mode = _PlazaMode.square;
  _PlazaView _view = _PlazaView.feed;

  // ── 帖子列表 ──
  List<PlazaPost> _posts = const [];
  int _page = 0;
  int _totalPages = 0;
  bool _loading = false;
  String? _error;

  // ── 好友筛选 ──
  List<ContactUser> _friends = const [];
  bool _friendsLoading = false;
  String? _selectedFriend;
  String _selectedFriendName = '';

  // ── 搜索 ──
  String _keyword = '';

  /// 好友筛选条的关键词（只过滤好友列表，不参与帖子请求）。
  String _friendFilter = '';
  Timer? _searchDebounce;

  // ── 详情 ──
  PlazaPost? _detailPost;
  List<PlazaComment> _comments = const [];
  int _commentPage = 0;
  int _commentTotalPages = 0;
  bool _commentLoading = false;
  bool _commentLoadingMore = false;
  bool _sendingComment = false;

  // ── 发帖 / 编辑 ──
  PlazaPost? _editing;
  bool _submitting = false;

  // ── 大图预览（页面内覆盖，不是新路由）──
  List<String> _lightboxImages = const [];
  int _lightboxIndex = 0;

  // ── 提示条 ──
  String? _toast;
  Timer? _toastTimer;

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_onScroll);
    _loadPosts(reset: true);
  }

  @override
  void dispose() {
    _scroll.removeListener(_onScroll);
    _scroll.dispose();
    _search.dispose();
    _commentDraft.dispose();
    _searchDebounce?.cancel();
    _toastTimer?.cancel();
    PlazaAudioHub.instance.stop();
    super.dispose();
  }

  String get _scope => switch (_mode) {
    _PlazaMode.mine => 'mine',
    _PlazaMode.friends => 'friends',
    _ => 'square',
  };

  // ── 数据加载 ────────────────────────────────────────────────────────

  Future<void> _loadPosts({required bool reset}) async {
    if (_loading && !reset) return;
    final nextPage = reset ? 1 : _page + 1;
    setState(() {
      _loading = true;
      if (reset) {
        _error = null;
        _posts = const [];
        _page = 0;
        _totalPages = 0;
      }
    });
    final result = await _service.posts(
      scope: _scope,
      targetUsername: _mode == _PlazaMode.friends ? _selectedFriend : null,
      // 好友页签的关键词用于过滤好友，不该拿去搜帖子
      keyword: _mode == _PlazaMode.friends ? '' : _keyword,
      page: nextPage,
      size: _pageSize,
    );
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (!result.isOk) {
        _error = result.message;
        return;
      }
      final data = result.data;
      final incoming = data?.items ?? const <PlazaPost>[];
      _posts = reset ? incoming : [..._posts, ...incoming];
      _page = data?.page ?? nextPage;
      _totalPages = data?.totalPages ?? 0;
    });
  }

  Future<void> _loadFriends() async {
    if (_friendsLoading) return;
    setState(() => _friendsLoading = true);
    final result = await _contactsService.contactList(page: 1, size: 100);
    if (!mounted) return;
    setState(() {
      _friendsLoading = false;
      if (result.isOk) _friends = result.data?.items ?? const [];
    });
  }

  void _onScroll() {
    if (!_scroll.hasClients || _loading) return;
    if (_view != _PlazaView.feed) return;
    if (_page >= _totalPages) return;
    if (_scroll.position.pixels >= _scroll.position.maxScrollExtent - 260) {
      _loadPosts(reset: false);
    }
  }

  // ── 页签 ────────────────────────────────────────────────────────────

  Future<void> _switchMode(_PlazaMode mode) async {
    if (_mode == mode && _view == _PlazaView.feed) return;
    setState(() {
      _mode = mode;
      _view = _PlazaView.feed;
      _selectedFriend = null;
      _selectedFriendName = '';
      _keyword = '';
      _friendFilter = '';
      _search.clear();
    });
    PlazaAudioHub.instance.stop();
    if (mode == _PlazaMode.announcement) return;
    if (mode == _PlazaMode.friends && _friends.isEmpty) {
      unawaited(_loadFriends());
    }
    await _loadPosts(reset: true);
    if (_scroll.hasClients) _scroll.jumpTo(0);
  }

  void _onSearchChanged(String value) {
    // 「好友」页签的搜索框过滤的是好友列表（与 Web 端侧栏一致），
    // 不参与帖子请求；其余页签才是帖子关键词。
    if (_mode == _PlazaMode.friends) {
      setState(() => _friendFilter = value.trim());
      return;
    }
    // 不在这里 setState：每敲一个字重建整个列表代价太大。
    // 清除按钮的显隐交给 suffixIcon 里的 ValueListenableBuilder 局部刷新。
    _searchDebounce?.cancel();
    _searchDebounce = Timer(const Duration(milliseconds: 320), () {
      _keyword = value.trim();
      _loadPosts(reset: true);
    });
  }

  // ── 详情 ────────────────────────────────────────────────────────────

  void _openDetail(PlazaPost post) {
    setState(() {
      _view = _PlazaView.detail;
      _detailPost = post;
      _comments = const [];
      _commentPage = 0;
      _commentTotalPages = 0;
      _commentDraft.clear();
    });
    _loadComments(reset: true);
  }

  void _closeDetail() {
    setState(() {
      _view = _PlazaView.feed;
      _detailPost = null;
      _comments = const [];
    });
    PlazaAudioHub.instance.stop();
  }

  Future<void> _loadComments({required bool reset}) async {
    final post = _detailPost;
    if (post == null) return;
    if (reset) {
      setState(() => _commentLoading = true);
    } else {
      setState(() => _commentLoadingMore = true);
    }
    final nextPage = reset ? 1 : _commentPage + 1;
    final result = await _service.comments(
      postId: post.id,
      page: nextPage,
      size: _commentPageSize,
    );
    if (!mounted) return;
    setState(() {
      _commentLoading = false;
      _commentLoadingMore = false;
      if (!result.isOk) {
        _showToast(result.message);
        return;
      }
      final data = result.data;
      final incoming = data?.items ?? const <PlazaComment>[];
      _comments = reset ? incoming : [..._comments, ...incoming];
      _commentPage = data?.page ?? nextPage;
      _commentTotalPages = data?.totalPages ?? 0;
    });
  }

  Future<void> _sendComment() async {
    final post = _detailPost;
    if (post == null || _sendingComment) return;
    final content = _commentDraft.text.trim();
    if (content.isEmpty) return;
    setState(() => _sendingComment = true);
    final result = await _service.addComment(postId: post.id, content: content);
    if (!mounted) return;
    if (!result.isOk) {
      setState(() => _sendingComment = false);
      _showToast(result.message);
      return;
    }
    final created = result.data;
    setState(() {
      _sendingComment = false;
      _commentDraft.clear();
      final updated = post.copyWith(commentCount: post.commentCount + 1);
      _detailPost = updated;
      _posts = _posts
          .map((item) => item.id == post.id ? updated : item)
          .toList(growable: false);
      // 当前已翻到最后一页才追加，否则会和后续分页数据重复。
      if (created != null && _commentPage >= _commentTotalPages) {
        _comments = [..._comments, created];
      }
    });
    _showToast('留言成功');
  }

  // ── 发帖 / 编辑 ────────────────────────────────────────────────────

  /// 从详情页进入编辑时，保存/取消后要回到详情，而不是直接落回列表。
  bool _composeFromDetail = false;

  void _openCompose({PlazaPost? editing}) {
    setState(() {
      _composeFromDetail = _view == _PlazaView.detail;
      _view = _PlazaView.compose;
      _editing = editing;
    });
  }

  /// 退出编辑器：回到来源视图。
  void _leaveCompose() {
    setState(() {
      _view = _composeFromDetail && _detailPost != null
          ? _PlazaView.detail
          : _PlazaView.feed;
      _editing = null;
      _composeFromDetail = false;
    });
  }

  void _closeCompose() => _leaveCompose();

  Future<void> _submitDraft(PlazaDraft draft) async {
    if (_submitting) return;
    setState(() => _submitting = true);
    final editing = _editing;

    if (editing != null) {
      final result = await _service.update(
        postId: editing.id,
        content: draft.content,
        visibility: draft.visibility,
      );
      if (!mounted) return;
      setState(() => _submitting = false);
      if (!result.isOk) {
        _showToast(result.message);
        return;
      }
      final updated = editing.copyWith(
        content: draft.content.isEmpty ? null : draft.content,
        visibility: draft.visibility,
        updatedAt: DateTime.now(),
      );
      setState(() {
        _posts = _posts
            .map((item) => item.id == editing.id ? updated : item)
            .toList(growable: false);
        if (_detailPost?.id == editing.id) _detailPost = updated;
      });
      _leaveCompose();
      _showToast('已保存');
      return;
    }

    final result = await _service.publish(
      content: draft.content,
      visibility: draft.visibility,
      imagePaths: draft.images,
      voicePath: draft.voice,
      voiceDuration: draft.voiceDuration,
    );
    if (!mounted) return;
    setState(() => _submitting = false);
    if (!result.isOk) {
      _showToast(result.message);
      return;
    }
    _leaveCompose();
    _showToast('发布成功');
    await _loadPosts(reset: true);
    if (_scroll.hasClients) _scroll.jumpTo(0);
  }

  Future<void> _deletePost(PlazaPost post) async {
    final result = await _service.delete(post.id);
    if (!mounted) return;
    if (!result.isOk) {
      _showToast(result.message);
      return;
    }
    setState(() {
      _posts = _posts.where((item) => item.id != post.id).toList();
      if (_detailPost?.id == post.id) {
        _view = _PlazaView.feed;
        _detailPost = null;
        _comments = const [];
      }
    });
    _showToast('已删除');
  }

  // ── 提示条 ──────────────────────────────────────────────────────────

  void _showToast(String message) {
    _toastTimer?.cancel();
    setState(() => _toast = message);
    _toastTimer = Timer(const Duration(milliseconds: 2600), () {
      if (mounted) setState(() => _toast = null);
    });
  }

  // ── 构建 ────────────────────────────────────────────────────────────

  @override
  Widget build(BuildContext context) {
    final overlaying = _view != _PlazaView.feed || _lightboxImages.isNotEmpty;
    // 详情 / 编辑 / 大图都是页面内视图，没有对应路由；
    // 系统返回键必须先把它们收回去，否则会直接退出 App。
    return PopScope(
      canPop: !overlaying,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        if (_lightboxImages.isNotEmpty) {
          _closeLightbox();
          return;
        }
        if (_view == _PlazaView.compose) {
          if (!_submitting) _closeCompose();
          return;
        }
        _closeDetail();
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        body: Stack(
          children: [
            // 本页没有 AppBar（自绘 header），状态栏高度得自己让出来，
            // 否则标题会顶到时钟下面。
            SafeArea(
              bottom: false,
              child: Column(
                children: [
                  if (_view == _PlazaView.feed) _header(),
                  Expanded(child: _content()),
                ],
              ),
            ),
            if (_toast != null)
              PlazaToast(text: _toast, bottom: overlaying ? 90 : 24),
            if (_lightboxImages.isNotEmpty) _lightbox(),
          ],
        ),
      ),
    );
  }

  Widget _header() {
    final title = switch (_mode) {
      _PlazaMode.announcement => '平台公告',
      _PlazaMode.mine => '我的帖子',
      _PlazaMode.friends =>
        _selectedFriendName.isEmpty ? '好友动态' : '$_selectedFriendName 的帖子',
      _PlazaMode.square => '广场',
    };
    final subtitle = switch (_mode) {
      _PlazaMode.announcement => '平台动态与通知，按发布时间倒序排列',
      _PlazaMode.mine => '公开、仅限好友、私密帖都在这里',
      _PlazaMode.friends =>
        _selectedFriendName.isEmpty ? '全部好友的公开与仅限好友帖子' : '仅展示该好友的公开与仅限好友帖子',
      _PlazaMode.square => '任何人都可以发帖，留言区交流',
    };

    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(16, 10, 14, 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              if (widget.showBack)
                GestureDetector(
                  onTap: () => Navigator.of(context).maybePop(),
                  behavior: HitTestBehavior.opaque,
                  child: const Padding(
                    padding: EdgeInsets.only(right: 8),
                    child: Icon(
                      Icons.arrow_back_ios_new,
                      size: 18,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                ),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: const TextStyle(
                        fontSize: 18,
                        fontWeight: FontWeight.w700,
                        color: AppTheme.textPrimary,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      subtitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11,
                        color: Color(0xFF9AA8BF),
                      ),
                    ),
                  ],
                ),
              ),
              if (_mode != _PlazaMode.announcement)
                SizedBox(
                  height: 34,
                  child: ElevatedButton.icon(
                    onPressed: () => _openCompose(),
                    icon: const Icon(Icons.edit_outlined, size: 15),
                    label: const Text('发帖'),
                    style: ElevatedButton.styleFrom(
                      backgroundColor: AppTheme.primary,
                      foregroundColor: Colors.white,
                      elevation: 0,
                      // 全局 elevatedButtonTheme 的 minimumSize 是
                      // Size(double.infinity, 46)（表单里要整行按钮）。
                      // 这颗按钮在 Row 里，宽度无约束，infinity 会把整行布局
                      // 搞崩、进而整页空白，所以必须显式给一个有限值。
                      minimumSize: const Size(0, 34),
                      fixedSize: const Size(88, 34),
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                      visualDensity: VisualDensity.compact,
                      padding: const EdgeInsets.symmetric(horizontal: 12),
                      textStyle: const TextStyle(
                        fontSize: 12.5,
                        fontWeight: FontWeight.w600,
                      ),
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(9),
                      ),
                    ),
                  ),
                ),
            ],
          ),
          const SizedBox(height: 10),
          _modeTabs(),
          if (_mode != _PlazaMode.announcement) ...[
            const SizedBox(height: 10),
            _searchField(),
          ],
        ],
      ),
    );
  }

  Widget _modeTabs() {
    return Row(
      children: [
        _modeChip(_PlazaMode.square, Icons.explore_outlined, '广场'),
        const SizedBox(width: 8),
        _modeChip(_PlazaMode.announcement, Icons.campaign_outlined, '公告'),
        const SizedBox(width: 8),
        _modeChip(_PlazaMode.friends, Icons.people_outline, '好友'),
        const SizedBox(width: 8),
        _modeChip(_PlazaMode.mine, Icons.person_outline, '我的'),
      ],
    );
  }

  Widget _modeChip(_PlazaMode mode, IconData icon, String label) {
    final active = _mode == mode;
    return Expanded(
      child: GestureDetector(
        onTap: () => _switchMode(mode),
        behavior: HitTestBehavior.opaque,
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 130),
          height: 34,
          decoration: BoxDecoration(
            color: active ? const Color(0xFFEFF4FF) : const Color(0xFFF6F8FB),
            borderRadius: BorderRadius.circular(9),
            border: Border.all(
              color: active ? const Color(0xFFD2E0FF) : const Color(0xFFEDF0F5),
            ),
          ),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(
                icon,
                size: 14,
                color: active ? AppTheme.primary : const Color(0xFF8C99B0),
              ),
              const SizedBox(width: 4),
              Text(
                label,
                style: TextStyle(
                  fontSize: 12.5,
                  fontWeight: active ? FontWeight.w600 : FontWeight.w500,
                  color: active ? AppTheme.primary : const Color(0xFF5B6478),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _searchField() {
    final hint = switch (_mode) {
      _PlazaMode.mine => '搜索我的帖子',
      _PlazaMode.friends => '搜索好友昵称或账户号',
      _ => '搜索广场帖子',
    };
    return SizedBox(
      height: 36,
      child: TextField(
        controller: _search,
        onChanged: _onSearchChanged,
        style: const TextStyle(fontSize: 13),
        decoration: InputDecoration(
          hintText: hint,
          hintStyle: const TextStyle(fontSize: 12.5, color: Color(0xFFA6B2C6)),
          prefixIcon: const Icon(
            Icons.search,
            size: 18,
            color: Color(0xFFA6B2C6),
          ),
          suffixIcon: ValueListenableBuilder<TextEditingValue>(
            valueListenable: _search,
            builder: (context, value, _) {
              if (value.text.isEmpty) return const SizedBox.shrink();
              return GestureDetector(
                onTap: () {
                  _search.clear();
                  _onSearchChanged('');
                },
                child: const Padding(
                  padding: EdgeInsets.all(10),
                  child: Icon(Icons.close, size: 15, color: Color(0xFFA6B2C6)),
                ),
              );
            },
          ),
          isDense: true,
          filled: true,
          fillColor: const Color(0xFFF6F8FB),
          contentPadding: const EdgeInsets.symmetric(vertical: 8),
          border: OutlineInputBorder(
            borderRadius: BorderRadius.circular(9),
            borderSide: const BorderSide(color: Color(0xFFEDF0F5)),
          ),
          enabledBorder: OutlineInputBorder(
            borderRadius: BorderRadius.circular(9),
            borderSide: const BorderSide(color: Color(0xFFEDF0F5)),
          ),
          focusedBorder: OutlineInputBorder(
            borderRadius: BorderRadius.circular(9),
            borderSide: const BorderSide(color: Color(0xFFEDF0F5)),
          ),
        ),
      ),
    );
  }

  Widget _content() {
    return switch (_view) {
      _PlazaView.detail => PlazaDetailView(
        post: _detailPost!,
        comments: _comments,
        loadingComments: _commentLoading,
        hasMoreComments: _commentPage < _commentTotalPages,
        loadingMore: _commentLoadingMore,
        draftController: _commentDraft,
        sending: _sendingComment,
        myName: AvatarStore.instance.displayName,
        myAvatar: AvatarStore.instance.avatar,
        onBack: _closeDetail,
        onSend: _sendComment,
        onLoadMore: () => _loadComments(reset: false),
        onEdit: () => _openCompose(editing: _detailPost),
        onDelete: () {
          final post = _detailPost;
          if (post != null) _deletePost(post);
        },
        onImageTap: (index) =>
            _openLightbox(_detailPost?.images ?? const [], index),
      ),
      _PlazaView.compose => PlazaComposeView(
        editing: _editing,
        submitting: _submitting,
        onCancel: _closeCompose,
        onSubmit: _submitDraft,
        onToast: _showToast,
      ),
      _PlazaView.feed =>
        _mode == _PlazaMode.announcement
            ? PlazaAnnouncementView(onToast: _showToast)
            : _feed(),
    };
  }

  Widget _feed() {
    if (_loading && _posts.isEmpty && _error == null) {
      return const Center(
        child: SizedBox(
          width: 22,
          height: 22,
          child: CircularProgressIndicator(strokeWidth: 2.2),
        ),
      );
    }

    final hasFriendBar = _mode == _PlazaMode.friends;
    final headerCount = (hasFriendBar ? 1 : 0) + (_error != null ? 1 : 0);
    final showEmpty = _posts.isEmpty && _error == null && !_loading;
    final footerCount = _posts.isNotEmpty ? 1 : 0;

    return RefreshIndicator(
      onRefresh: () => _loadPosts(reset: true),
      child: ListView.builder(
        controller: _scroll,
        // 空列表时也要能下拉刷新，否则空态下拉没有任何反馈。
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(14, 12, 14, 24),
        // 分页会不断追加帖子，必须懒加载：之前用 ListView(children: [...])
        // 会把所有卡片（含九宫格图片）一次性真实构建并常驻，越滑越卡。
        itemCount:
            headerCount + (showEmpty ? 1 : _posts.length) + footerCount,
        itemBuilder: (context, index) {
          var i = index;
          if (hasFriendBar) {
            if (i == 0) return _friendFilterBar();
            i--;
          }
          if (_error != null) {
            if (i == 0) {
              return PlazaErrorBox(
                message: _error!,
                onRetry: () => _loadPosts(reset: true),
              );
            }
            i--;
          }
          if (showEmpty) {
            if (i == 0) {
              return PlazaEmpty(
                icon: _keyword.isEmpty
                    ? Icons.forum_outlined
                    : Icons.search_off_rounded,
                title: _emptyTitle,
                subtitle: _emptySubtitle,
                actionLabel: '去发第一条',
                onAction: () => _openCompose(),
              );
            }
            i--;
          }
          if (i < _posts.length) {
            final post = _posts[i];
            return PlazaPostCard(
              key: ValueKey(post.id),
              post: post,
              onOpen: () => _openDetail(post),
              onToggleExpand: () => setState(() {
                post.expanded = !post.expanded;
              }),
              onEdit: () => _openCompose(editing: post),
              onDelete: () => _deletePost(post),
              onImageTap: (index) => _openLightbox(post.images, index),
            );
          }
          return Padding(
            padding: const EdgeInsets.only(top: 6),
            child: Center(
              child: _loading
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : Text(
                      _page >= _totalPages ? '没有更多了' : '上滑加载更多',
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: Color(0xFFB4BFD2),
                      ),
                    ),
            ),
          );
        },
      ),
    );
  }

  String get _emptyTitle {
    if (_mode == _PlazaMode.mine) return '你还没有发过帖子';
    if (_mode == _PlazaMode.friends) {
      return _selectedFriend != null ? 'TA 还没有可展示的帖子' : '好友们还没发过帖子';
    }
    return _keyword.isEmpty ? '广场还很安静' : '没有找到相关帖子';
  }

  String get _emptySubtitle {
    if (_mode == _PlazaMode.mine) return '发布后可以选择公开、仅限好友或私密';
    if (_mode == _PlazaMode.friends) {
      return _selectedFriend != null ? '换一位好友看看，或自己去发一条' : '上面可以按好友筛选，也可以直接发一条';
    }
    return _keyword.isEmpty ? '来发第一条帖子，让广场热闹起来' : '换个关键词试试';
  }

  /// 好友筛选条：默认「全部好友动态」，点某位好友即缩小范围。
  Widget _friendFilterBar() {
    final query = _friendFilter.toLowerCase();
    final visible = query.isEmpty
        ? _friends
        : _friends
              .where(
                (f) =>
                    f.displayName.toLowerCase().contains(query) ||
                    f.username.toLowerCase().contains(query),
              )
              .toList(growable: false);

    return SizedBox(
      height: 74,
      child: visible.isEmpty && !_friendsLoading && _friends.isNotEmpty
          ? const Center(
              child: Text(
                '没有匹配的好友',
                style: TextStyle(fontSize: 12, color: Color(0xFFA6B2C6)),
              ),
            )
          : ListView(
              scrollDirection: Axis.horizontal,
              children: [
                _friendChip(
                  avatarName: '',
                  label: '全部',
                  subtitle: '好友动态',
                  selected: _selectedFriend == null,
                  isAll: true,
                  onTap: () {
                    setState(() {
                      _selectedFriend = null;
                      _selectedFriendName = '';
                    });
                    _loadPosts(reset: true);
                  },
                ),
                if (_friendsLoading)
                  const Padding(
                    padding: EdgeInsets.symmetric(horizontal: 16),
                    child: Center(
                      child: SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      ),
                    ),
                  )
                else
                  for (final friend in visible)
                    _friendChip(
                      avatarName: friend.displayName,
                      avatar: friend.avatar,
                      online: friend.online,
                      label: friend.displayName,
                      subtitle: '@${friend.username}',
                      selected: _selectedFriend == friend.username,
                      onTap: () {
                        setState(() {
                          _selectedFriend = friend.username;
                          _selectedFriendName = friend.displayName;
                        });
                        _loadPosts(reset: true);
                      },
                    ),
              ],
            ),
    );
  }

  Widget _friendChip({
    required String avatarName,
    String? avatar,
    bool? online,
    required String label,
    required String subtitle,
    required bool selected,
    required VoidCallback onTap,
    bool isAll = false,
  }) {
    return GestureDetector(
      onTap: onTap,
      behavior: HitTestBehavior.opaque,
      child: Container(
        width: 66,
        margin: const EdgeInsets.only(right: 8),
        child: Column(
          children: [
            Container(
              width: 46,
              height: 46,
              decoration: BoxDecoration(
                color: selected ? const Color(0xFFEFF4FF) : Colors.white,
                shape: BoxShape.circle,
                border: Border.all(
                  color: selected ? AppTheme.primary : const Color(0xFFEDF0F5),
                  width: selected ? 1.6 : 1,
                ),
              ),
              alignment: Alignment.center,
              child: isAll
                  ? Icon(
                      Icons.groups_rounded,
                      size: 21,
                      color: selected
                          ? AppTheme.primary
                          : const Color(0xFF8C99B0),
                    )
                  : EimAvatar(
                      name: avatarName,
                      avatar: avatar,
                      size: 40,
                      online: online,
                    ),
            ),
            const SizedBox(height: 4),
            Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(
                fontSize: 11,
                fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
                color: selected ? AppTheme.primary : const Color(0xFF5B6478),
              ),
            ),
          ],
        ),
      ),
    );
  }

  // ── 大图预览（页面内覆盖层）────────────────────────────────────────

  void _openLightbox(List<String> images, int index) {
    if (images.isEmpty) return;
    setState(() {
      _lightboxImages = images;
      _lightboxIndex = index.clamp(0, images.length - 1);
    });
  }

  void _closeLightbox() => setState(() => _lightboxImages = const []);

  Widget _lightbox() {
    final url = resolveUploadUrl(_lightboxImages[_lightboxIndex]);
    return Positioned.fill(
      child: GestureDetector(
        onTap: _closeLightbox,
        child: Container(
          color: const Color(0xF2000000),
          child: Stack(
            children: [
              Positioned.fill(
                child: InteractiveViewer(
                  minScale: 0.8,
                  maxScale: 4,
                  child: Center(
                    child: Image.network(
                      url,
                      fit: BoxFit.contain,
                      errorBuilder: (_, _, _) => const Text(
                        '图片加载失败',
                        style: TextStyle(color: Colors.white70, fontSize: 13),
                      ),
                    ),
                  ),
                ),
              ),
              Positioned(
                top: 40,
                right: 16,
                child: GestureDetector(
                  onTap: _closeLightbox,
                  child: Container(
                    width: 34,
                    height: 34,
                    decoration: const BoxDecoration(
                      color: Color(0x66000000),
                      shape: BoxShape.circle,
                    ),
                    child: const Icon(
                      Icons.close,
                      size: 19,
                      color: Colors.white,
                    ),
                  ),
                ),
              ),
              if (_lightboxImages.length > 1)
                Positioned(
                  bottom: 44,
                  left: 0,
                  right: 0,
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      _lightboxNav(Icons.chevron_left, () {
                        setState(() {
                          _lightboxIndex =
                              (_lightboxIndex - 1 + _lightboxImages.length) %
                              _lightboxImages.length;
                        });
                      }),
                      Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 14),
                        child: Text(
                          '${_lightboxIndex + 1} / ${_lightboxImages.length}',
                          style: const TextStyle(
                            color: Colors.white,
                            fontSize: 12.5,
                          ),
                        ),
                      ),
                      _lightboxNav(Icons.chevron_right, () {
                        setState(() {
                          _lightboxIndex =
                              (_lightboxIndex + 1) % _lightboxImages.length;
                        });
                      }),
                    ],
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _lightboxNav(IconData icon, VoidCallback onTap) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        width: 34,
        height: 34,
        decoration: const BoxDecoration(
          color: Color(0x66000000),
          shape: BoxShape.circle,
        ),
        child: Icon(icon, size: 20, color: Colors.white),
      ),
    );
  }
}
